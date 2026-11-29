/// <reference types="vite/client" />

declare module '*.module.css' {
  const classes: Record<string, string>
  export default classes
}

interface Window {
  __PRETRANSLATED__?: Record<string, Record<string, string>>
}

// opencc-js 子路径导出无内置类型：core 为 JSdoc 标注的 .js，dict 为字符串字面量默认导出
declare module 'opencc-js/core' {
  export function ConverterFactory(...dictGroups: unknown[]): (s: string) => string
}

declare module 'opencc-js/dict/TSCharacters' {
  /** 「繁体 简体」对以 | 分隔的字典字符串（OpenCC STCharacters 数据）。 */
  const dict: string
  export default dict
}

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string
  readonly VITE_CLIENT_VERSION?: string
  readonly VITE_TELEMETRY_URL?: string
  /** 仅 development 读取；生产构建不含 .env.development。 */
  readonly VITE_DEV_AUTH_TOKEN?: string
}
