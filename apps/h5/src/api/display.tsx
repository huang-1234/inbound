import { createContext, useContext, useMemo, useState, type ReactNode } from 'react'

export interface DisplayValue {
  lang: string
  tz: string
  setLang: (lang: string) => void
  setTz: (tz: string) => void
  applyOrderTz: (tz?: string) => void
}

let lang = 'zh-CN'
let tz = 'Asia/Shanghai'
let tzExplicit = false

export function getDisplay(): { lang: string; tz: string } {
  return { lang, tz }
}

export function setDisplayLang(next: string): void {
  lang = next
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
