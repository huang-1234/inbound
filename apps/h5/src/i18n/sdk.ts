// 本地离线翻译 SDK 的注入点。SDK 由宿主在启动时注入；未注入时按方案 §9 降级展示中文原文。
export interface TranslationSdk {
  readonly version: string
  translate(text: string, lang: string): string
}

let sdk: TranslationSdk | null = null

export function setTranslationSdk(next: TranslationSdk | null): void {
  sdk = next
}

export function getTranslationSdk(): TranslationSdk | null {
  return sdk
}
