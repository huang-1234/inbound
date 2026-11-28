/// <reference types="vite/client" />

declare module '*.module.css' {
  const classes: Record<string, string>
  export default classes
}

interface Window {
  __PRETRANSLATED__?: Record<string, Record<string, string>>
}

interface ImportMetaEnv {
  readonly VITE_API_BASE_URL?: string
  readonly VITE_CLIENT_VERSION?: string
  readonly VITE_TELEMETRY_URL?: string
  /** 仅 development 读取；生产构建不含 .env.development。 */
  readonly VITE_DEV_AUTH_TOKEN?: string
}
