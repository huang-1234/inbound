import {
  createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState,
  type ReactNode, type RefObject,
} from 'react'
import { createPortal } from 'react-dom'
import { getPretranslatedKey } from './cache'
import { PSEUDO_LANGS, pseudoTranslate } from './pseudoLocale'
import { getTranslationSdk } from './sdk'
import { ensureT2S, subscribeT2S } from './t2s'
import { interpolate, zhText, type InterpolationParams, type TranslationKey } from './zh-CN'
import { track } from '../telemetry/events'

interface TranslationContextValue {
  lang: string
  rootRef: RefObject<HTMLDivElement>
  translateNode: (node: Element, force?: boolean) => boolean
  /** 后端下发透传文本的展示层归一：zh→字级繁转简（懒加载）；其他语言→短语词典；未命中保持原文。 */
  normalizeDataText: (text: string) => string
}

const TranslationContext = createContext<TranslationContextValue | null>(null)

export function useTranslation(): TranslationContextValue {
  const value = useContext(TranslationContext)
  if (!value) throw new Error('Translation components require TranslationProvider')
  return value
}

function eligible(node: Element): boolean {
  return node.hasAttribute('data-translate')
    && !node.closest('[translate="no"], .notranslate')
}

function isZh(lang: string): boolean {
  return lang.toLowerCase().startsWith('zh')
}

/**
 * 词条级译文：T / CriticalText 的同步渲染链。
 * zh 与伪翻译直接变换；其余语言查 SDK 语言包（key 级），未命中返回 null 由调用方降级中文。
 */
function translatedText(key: TranslationKey, params: InterpolationParams | undefined, lang: string, source: string): string | null {
  if (isZh(lang)) return source
  if (PSEUDO_LANGS.includes(lang as typeof PSEUDO_LANGS[number])) return pseudoTranslate(source, lang)
  const sdk = getTranslationSdk()
  if (!sdk?.translateKey) return null
  const hit = sdk.translateKey(key, lang)
  if (!hit) return null
  return interpolate(hit, params)
}

function translateNodeWith(lang: string, sdk: NonNullable<ReturnType<typeof getTranslationSdk>>, node: Element, source: string): string | null {
  // key 级优先（T 组件节点带 data-i18n-key），语言包未覆盖时走文本级兜底。
  const key = node.getAttribute('data-i18n-key')
  if (key) {
    const hit = sdk.translateKey?.(key, lang)
    if (hit) {
      let params: InterpolationParams | undefined
      const rawParams = node.getAttribute('data-i18n-params')
      if (rawParams) {
        try { params = JSON.parse(rawParams) as InterpolationParams } catch { params = undefined }
      }
      return interpolate(hit, params)
    }
  }
  if (PSEUDO_LANGS.includes(lang as typeof PSEUDO_LANGS[number])) return pseudoTranslate(source, lang)
  // 文本级兜底：新接口 translateText 优先，旧接口 translate（返回原文语义）次之。
  const viaNew = sdk.translateText?.(source, lang)
  if (viaNew != null) return viaNew
  const viaLegacy = sdk.translate?.(source, lang)
  if (viaLegacy != null && viaLegacy !== source) return viaLegacy
  return null
}

export function TranslationProvider({ lang, children }: { lang: string; children: ReactNode }) {
  const rootRef = useRef<HTMLDivElement>(null)
  const modified = useRef<Set<Element>>(new Set())

  // SDK 改过的节点集合：observer 回调跳过，避免「SDK 改 DOM → 再翻译」死循环。
  const translateNode = useCallback((node: Element, force = false): boolean => {
    if (!eligible(node) || (!force && modified.current.has(node))) return false
    const source = node.getAttribute('data-zh') ?? node.textContent ?? ''
    if (!source) return false
    let result: string
    const sdk = getTranslationSdk()
    try {
      result = sdk ? translateNodeWith(lang, sdk, node, source) ?? source : source
    } catch {
      track('translate_error', { lang, sdkVersion: getTranslationSdk()?.version ?? 'none' })
      return false
    }
    if (result === source) return false
    node.textContent = result
    modified.current.add(node)
    return true
  }, [lang])

  useLayoutEffect(() => {
    const root = rootRef.current
    if (!root) return
    const started = performance.now()
    modified.current.clear()
    let untranslated = 0
    for (const node of Array.from(root.querySelectorAll('[data-translate]'))) {
      if (!translateNode(node, true) && eligible(node)) untranslated += 1
    }
    const duration = Math.round(performance.now() - started)
    track('translation_applied_duration', { durationMs: duration, lang })
    track('fouc_ms', { durationMs: 0, lang })
    track('untranslated_node_count', { count: untranslated, lang })
  }, [lang, translateNode])

  useEffect(() => {
    const root = rootRef.current
    if (!root) return
    let timer: number | undefined
    const observer = new MutationObserver((records) => {
      const nodes: Element[] = []
      for (const record of records) {
        if (record.type === 'characterData' && record.target.parentElement instanceof Element) {
          nodes.push(record.target.parentElement)
        }
        for (const added of record.addedNodes) {
          if (!(added instanceof Element)) continue
          if (eligible(added)) nodes.push(added)
          for (const child of Array.from(added.querySelectorAll('[data-translate]'))) {
            if (eligible(child)) nodes.push(child)
          }
        }
      }
      const dirty = nodes.filter((node) => !modified.current.has(node))
      if (!dirty.length) return
      if (timer !== undefined) window.clearTimeout(timer)
      timer = window.setTimeout(() => {
        for (const node of dirty) translateNode(node)
      }, 50)
    })
    observer.observe(root, { childList: true, subtree: true, characterData: true })
    return () => {
      observer.disconnect()
      if (timer !== undefined) window.clearTimeout(timer)
    }
  }, [lang, translateNode])

  // 后端下发透传文本归一：zh 用户触发字级繁转简懒加载，就绪/失败通知全树重渲。
  // normalizeDataText 同步读当前状态：未就绪返回原文，就绪后重渲显示简体。
  const [, setT2SVersion] = useState(0)
  useEffect(() => {
    if (!lang.toLowerCase().startsWith('zh')) return
    void ensureT2S().catch(() => { /* 失败保持繁体原文，静默降级 */ })
    return subscribeT2S(() => setT2SVersion((v) => v + 1))
  }, [lang])

  const normalizeDataText = useCallback((text: string): string => {
    const sdk = getTranslationSdk()
    if (!sdk?.translatePhrase) return text
    const result = sdk.translatePhrase(text, lang)
    return result ?? text
  }, [lang])

  return (
    <TranslationContext.Provider value={{ lang, rootRef, translateNode, normalizeDataText }}>
      <div ref={rootRef} className="translation-root">{children}</div>
    </TranslationContext.Provider>
  )
}

// 每条可翻译文案独立叶子节点：节点内不含子元素与条件分支。
// lang 有语言包时同步直出译文（key 级，零 FOUC）；未命中时渲染中文原文，
// 节点保留 data-translate/data-i18n-key 交给 DOM 替换链兜底（如宿主文本级 SDK）。
export function T({ id, params, className }: { id: TranslationKey; params?: InterpolationParams; className?: string }) {
  const { lang, translateNode } = useTranslation()
  const ref = useRef<HTMLSpanElement>(null)
  const source = zhText(id, params)
  const translated = translatedText(id, params, lang, source)
  const text = translated ?? source
  useLayoutEffect(() => {
    if (ref.current && translated == null) translateNode(ref.current, true)
  }, [text, translated, translateNode])
  return (
    <span
      ref={ref}
      data-translate
      data-i18n-key={id}
      data-i18n-params={params ? JSON.stringify(params) : undefined}
      data-zh={source}
      translate={translated == null ? undefined : 'no'}
      className={className}
    >
      {text}
    </span>
  )
}

// 关键 CTA：同步直出最终文案（key 级语言包 → 预翻译缓存 → 中文），任何语言下都不参与运行时替换。
export function CriticalText({ id, params }: { id: TranslationKey; params?: InterpolationParams }) {
  const { lang } = useTranslation()
  const source = zhText(id, params)
  const translated = translatedText(id, params, lang, source)
  if (translated != null && translated !== source) {
    return <span translate="no" className="notranslate" data-i18n-key={id}>{translated}</span>
  }
  const cached = getPretranslatedKey(id, lang)
  if (cached) return <span translate="no" className="notranslate" data-i18n-key={id}>{interpolate(cached, params)}</span>
  return <T id={id} params={params} />
}

// Portal 挂在 provider root 内，确保动态弹窗仍被 MutationObserver 覆盖。
export function Overlay({ children }: { children: ReactNode }) {
  const { rootRef } = useTranslation()
  const [container, setContainer] = useState<HTMLDivElement | null>(null)
  useEffect(() => {
    const element = document.createElement('div')
    element.className = 'overlay-portal'
    rootRef.current?.appendChild(element)
    setContainer(element)
    return () => element.remove()
  }, [rootRef])
  return container ? createPortal(children, container) : null
}

export function useDisplayLang(): string {
  return useTranslation().lang
}
