/**
 * 展示层繁→简归一（中文用户的透传内容阅读优化）。
 *
 * 技术选型：opencc-js 的字级标准映射（TSCharacters，OpenCC 数据，gzip ≈20KB），
 * 动态 import 懒加载——zh 用户进入页面后异步加载，不进首屏 chunk（FE-L1-25）；
 * 就绪前透传内容保持繁体原文，就绪后通知订阅者重渲。
 * 刻意不用词级字典（STPhrases，gzip ≈400KB）：酒店场景字级转换质量足够，
 * 已知歧义词由 PHRASE_OVERRIDES 前置修正（数据不变量仍是繁体原文）。
 *
 * 失败语义：动态 import 失败（弱网/分包异常）静默保持繁体原文，不阻塞交易。
 */

/**
 * 字级转换歧义词例外（在字级转换前整词替换）。
 * 只列「字级转换会出错且酒店场景可能出现」的词；发现新例随报随加。
 */
const PHRASE_OVERRIDES: [RegExp, string][] = [
  [/頭髮/g, '头发'],
  [/乾隆/g, '乾隆'], // 「乾」字级转「干」，但「乾隆」人名不可转
]

type ConvertFn = (s: string) => string

let converter: ConvertFn | null = null
let state: 'idle' | 'loading' | 'ready' | 'failed' = 'idle'
let readyPromise: Promise<void> | null = null
const listeners = new Set<() => void>()

function notify(): void {
  for (const listener of listeners) listener()
}

/** 预处理：词级例外修正。 */
function applyOverrides(text: string): string {
  let result = text
  for (const [pattern, replacement] of PHRASE_OVERRIDES) {
    result = result.replace(pattern, replacement)
  }
  return result
}

/** 启动懒加载（幂等）；返回的 Promise 在「就绪或失败」后 settle——失败静默（state=failed），不抛给调用方。 */
export function ensureT2S(): Promise<void> {
  readyPromise ??= (async () => {
    // 动态 import：core + 字级字典各成独立 chunk，首屏不下载
    try {
      const [core, dict] = await Promise.all([
        import('opencc-js/core'),
        import('opencc-js/dict/TSCharacters'),
      ])
      converter = core.ConverterFactory([dict.default as string]) as ConvertFn
      state = 'ready'
    } catch {
      state = 'failed'
    } finally {
      notify()
    }
  })()
  return readyPromise
}

/** 同步转换：转换器就绪返回简体；未就绪/失败/纯简体输入返回原文。 */
export function t2s(text: string): string {
  if (!converter) return text
  return converter(applyOverrides(text))
}

/** 订阅就绪/失败事件（Provider 用它触发全树重渲）。返回取消订阅函数。 */
export function subscribeT2S(listener: () => void): () => void {
  listeners.add(listener)
  return () => { listeners.delete(listener) }
}

export function getT2SState(): 'idle' | 'loading' | 'ready' | 'failed' {
  return state
}
