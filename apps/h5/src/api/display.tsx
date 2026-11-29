import { createContext, useContext, useMemo, useState, type ReactNode } from 'react'

export interface DisplayValue {
  lang: string
  tz: string
  setLang: (lang: string) => void
  setTz: (tz: string) => void
  applyOrderTz: (tz?: string) => void
}

// 展示语言持久化：切换后刷新/下次访问保持（localStorage 不可用时静默降级中文）。
const LANG_STORAGE_KEY = 'display.lang'

function readStoredLang(): string {
  try {
    return localStorage.getItem(LANG_STORAGE_KEY) ?? 'zh-CN'
  } catch {
    return 'zh-CN'
  }
}

let lang = readStoredLang()
let tz = 'Asia/Shanghai'
let tzExplicit = false

export function getDisplay(): { lang: string; tz: string } {
  return { lang, tz }
}

export function setDisplayLang(next: string): void {
  lang = next
  try { localStorage.setItem(LANG_STORAGE_KEY, next) } catch {
    // 隐私模式等存储不可用场景：仅内存生效，不影响交易流程。
  }
}

export function setDisplayTz(next: string): void {
  tz = next
}

const DisplayContext = createContext<DisplayValue | null>(null)

export function DisplayProvider({ children }: { children: ReactNode }) {
  const [currentLang, setLangState] = useState(lang)
  const [currentTz, setTzState] = useState(tz)

  const value = useMemo<DisplayValue>(() => ({
    lang: currentLang,
    tz: currentTz,
    setLang: (next) => { setDisplayLang(next); setLangState(next) },
    setTz: (next) => { tzExplicit = true; setDisplayTz(next); setTzState(next) },
    applyOrderTz: (next) => {
      if (!next || tzExplicit) return
      setDisplayTz(next)
      setTzState(next)
    },
  }), [currentLang, currentTz])

  return <DisplayContext.Provider value={value}>{children}</DisplayContext.Provider>
}

export function useDisplay(): DisplayValue {
  const value = useContext(DisplayContext)
  if (!value) throw new Error('useDisplay requires DisplayProvider')
  return value
}
