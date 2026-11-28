// 视觉回归用最长语言：不进入生产内容源，仅用于布局压力测试。
export const PSEUDO_LANGS = ['de-DE', 'ru-RU'] as const

export function pseudoTranslate(text: string, lang: string): string {
  if (lang === 'de-DE') return `⟪${text} — ${text}⟫`
  if (lang === 'ru-RU') return `Ж ${text} Ж ${text} Ж`
  return text
}
