import { COPY_VERSION, interpolate, type InterpolationParams, type TranslationKey, zhText } from './zh-CN'

const STORAGE_KEY = 'i18n.pretranslated'
const VERSION_KEY = 'i18n.copyVersion'

function hash(text: string): string {
  let h = 0x811c9dc5
  for (let i = 0; i < text.length; i += 1) {
    h ^= text.charCodeAt(i)
    h = Math.imul(h, 0x01000193)
  }
  return (h >>> 0).toString(36)
}

// key = hash(文案 + lang + 文案表版本)；文案表版本变更自动失效。
export function pretranslationKey(text: string, lang: string): string {
  return hash(`${text}\u0000${lang}\u0000${COPY_VERSION}`)
}

function readStore(): Record<string, string> {
  try {
    if (localStorage.getItem(VERSION_KEY) !== COPY_VERSION) {
      localStorage.removeItem(STORAGE_KEY)
      localStorage.setItem(VERSION_KEY, COPY_VERSION)
    }
    const raw = localStorage.getItem(STORAGE_KEY)
    return raw ? JSON.parse(raw) as Record<string, string> : {}
  } catch {
    return {}
  }
}

export function primePretranslated(map: Record<string, string>): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({ ...readStore(), ...map }))
  } catch {
    // 存储不可用时直接走运行时翻译，不影响交易流程。
  }
}

export function getPretranslated(text: string, lang: string): string | undefined {
  const key = pretranslationKey(text, lang)
  const runtime = window.__PRETRANSLATED__?.[lang]?.[key]
  if (runtime) return runtime
  return readStore()[key]
}

// 词条级预翻译：hash(i18n key + lang + 版本)。构建期注入格式与文本级一致（window[lang][hash]）。
export function pretranslationKeyById(key: string, lang: string): string {
  return hash(`${key}\u0000${lang}\u0000${COPY_VERSION}`)
}

export function getPretranslatedKey(key: string, lang: string): string | undefined {
  const runtime = window.__PRETRANSLATED__?.[lang]?.[pretranslationKeyById(key, lang)]
  if (runtime) return runtime
  return undefined
}

// 关键 CTA 在翻译完成前直接用预翻译结果渲染，避免「先中文后替换」。
export function criticalText(key: TranslationKey, lang: string, params?: InterpolationParams): string {
  const source = zhText(key, params)
  const hit = getPretranslated(source, lang)
  return hit ? interpolate(hit, params) : source
}
