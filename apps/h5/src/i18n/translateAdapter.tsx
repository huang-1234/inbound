import {
  createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState,
  type ReactNode, type RefObject,
} from 'react'
import { createPortal } from 'react-dom'
import { getPretranslated } from './cache'
import { PSEUDO_LANGS, pseudoTranslate } from './pseudoLocale'
import { getTranslationSdk } from './sdk'
import { zhText, type InterpolationParams, type TranslationKey } from './zh-CN'
import { track } from '../telemetry/events'

interface TranslationContextValue {
  lang: string
  rootRef: RefObject<HTMLDivElement>
  translateNode: (node: Element, force?: boolean) => boolean
}

const TranslationContext = createContext<TranslationContextValue | null>(null)

function useTranslation(): TranslationContextValue {
  const value = useContext(TranslationContext)
  if (!value) throw new Error('Translation components require TranslationProvider')
  return value
}

function eligible(node: Element): boolean {
  return node.hasAttribute('data-translate')
    && !node.closest('[translate="no"], .notranslate')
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
    try {
      const sdk = getTranslationSdk()
      result = PSEUDO_LANGS.includes(lang as typeof PSEUDO_LANGS[number])
        ? pseudoTranslate(source, lang)
        : sdk?.translate(source, lang) ?? source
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

  return (
    <TranslationContext.Provider value={{ lang, rootRef, translateNode }}>
      <div ref={rootRef} className="translation-root">{children}</div>
    </TranslationContext.Provider>
  )
}

// 每条可翻译文案独立叶子节点：节点内不含子元素与条件分支。
export function T({ id, params, className }: { id: TranslationKey; params?: InterpolationParams; className?: string }) {
  const { translateNode } = useTranslation()
  const ref = useRef<HTMLSpanElement>(null)
  const text = zhText(id, params)
  useLayoutEffect(() => {
    if (ref.current) translateNode(ref.current, true)
  }, [text, translateNode])
  return (
    <span ref={ref} data-translate data-i18n-key={id} data-zh={text} className={className}>{text}</span>
  )
}

// 关键 CTA：翻译完成前直接渲染构建期预翻译结果，不参与运行时翻译。
export function CriticalText({ id, params }: { id: TranslationKey; params?: InterpolationParams }) {
  const { lang } = useTranslation()
  const source = zhText(id, params)
  const hit = getPretranslated(source, lang)
  if (hit) return <span translate="no" className="notranslate">{hit}</span>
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
