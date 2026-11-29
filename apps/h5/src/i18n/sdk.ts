// 本地离线翻译 SDK：中文单源 + 运行时按 key 翻译 + 后端下发文本的展示层归一。
//
// 三条翻译链路：
// 1. 词条级（主链）：T / CriticalText 持有 i18n key，按 lang 查语言包（en-US.ts），同步直出译文，无 FOUC；
// 2. 文本级（兜底）：非 T 的动态中文文本（data-translate 节点）按原文交由宿主 SDK 翻译；
// 3. 短语级（数据归一）：后端下发的透传文本（供应侧繁体原文）——可枚举短语查 phrases 词典（en），
//    中文场景由 zhDataNormalizer 做字级繁转简。原文数据不变，只归一展示层。
//
// SDK 由宿主在启动时注入（setTranslationSdk）；未注入或无译文时降级中文/原文（方案 §9）。
export interface TranslationSdk {
  readonly version: string
  /** 词条级：按 i18n key 查语言包；返回 null/undefined 表示该语言无译文（调用方降级中文）。 */
  translateKey?(key: string, lang: string): string | null | undefined
  /** 文本级：翻译任意中文原文；返回 null/undefined 表示无译文（保持原文）。 */
  translateText?(text: string, lang: string): string | null | undefined
  /** 短语级：后端下发透传文本的展示层归一。zh→zhDataNormalizer；其他语言→短语词典（null 降级原文）。 */
  translatePhrase?(text: string, lang: string): string | null | undefined
  /** @deprecated 旧文本级接口（返回原文而非 null），保留兼容既有宿主注入；等价 translateText 的兜底语义。 */
  translate?(text: string, lang?: string): string
}

let sdk: TranslationSdk | null = null

export function setTranslationSdk(next: TranslationSdk | null): void {
  sdk = next
}

export function getTranslationSdk(): TranslationSdk | null {
  return sdk
}

/**
 * 内置语言包 SDK：
 * - packs：词条语言包（'en-US': en），key 级主链数据源；
 * - phrases：透传短语词典（phrases.ts），非 zh 用户的可枚举下发文本翻译；
 * - patterns：半结构化模式句（数值/时间捕获类），词典未命中时的第二级；
 * - zhDataNormalizer：zh 用户的透传文本归一器（字级繁转简，t2s.ts 懒加载，未就绪返回原文）。
 *
 * 缺语言包/缺词条返回 null 降级中文；语言包覆盖度由构建期类型与运行时测试双重保证。
 */
export function createLocalTranslationSdk(
  packs: Record<string, Record<string, string>>,
  version = 'local-1.0.0',
  phrases?: Record<string, Record<string, string>>,
  zhDataNormalizer?: (text: string) => string,
  patterns?: { re: RegExp; build: (...groups: string[]) => string }[],
): TranslationSdk {
  // 非 zh 语言的两级查找：整句词典 → 模式句捕获 → null（降级原文，不伪造翻译）。
  // 模式命中的产物再做一次词典整词替换（depth=1 防递归）：模式值常含枚举词（全日24小時 → 24 hours）。
  const lookupPhrase = (text: string, lang: string, depth = 0): string | null => {
    const value = phrases?.[text]?.[lang]
    if (typeof value === 'string' && value !== '') return value
    if (patterns) {
      for (const { re, build } of patterns) {
        const match = re.exec(text)
        if (match) {
          let built = build(...match.slice(1))
          // 模式产物中的已知短语整词替换（单层，不做完整查找——未命中不覆盖已有结果）
          if (depth === 0 && phrases) {
            for (const [phrase, pack] of Object.entries(phrases)) {
              const translated = pack[lang]
              if (typeof translated === 'string' && translated !== '' && built.includes(phrase)) {
                built = built.replaceAll(phrase, translated)
              }
            }
          }
          return built
        }
      }
    }
    return null
  }
  return {
    version,
    translateKey(key, lang) {
      const pack = packs[lang]
      if (!pack) return null
      const value = pack[key]
      return typeof value === 'string' && value !== '' ? value : null
    },
    // 内置语言包按 key 组织，文本级反查不可靠（已插值文本无法安全还原模板），保持 null 走中文降级。
    translateText() {
      return null
    },
    translatePhrase(text, lang) {
      if (lang.toLowerCase().startsWith('zh')) {
        // 确定性归一：转换器未就绪时 zhDataNormalizer 返回原文，就绪后由 t2s 订阅触发重渲。
        return zhDataNormalizer ? zhDataNormalizer(text) : null
      }
      return lookupPhrase(text, lang)
    },
  }
}
