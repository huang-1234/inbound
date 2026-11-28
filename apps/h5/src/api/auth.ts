import { track } from '../telemetry/events'

interface AuthState {
  token: string
  userId: string
  expiresAt: number
}

let auth: AuthState | null = null
let refreshing: Promise<boolean> | null = null
let onAccountChange: () => void = () => undefined

export function setAccountChangeHandler(handler: () => void): void {
  onAccountChange = handler
}

// 唯一取值入口：token / 用户态只从这里读取，不设 URL 与 body 兜底。
export function getAuth(): AuthState | null {
  if (!auth) return null
  if (auth.expiresAt <= Date.now()) {
    auth = null
    return null
  }
  return auth
}

export function setAuth(token: string, userId: string, expiresAt: number): void {
  const switched = auth !== null && auth.userId !== userId
  auth = { token, userId, expiresAt }
  if (switched) {
    track('account_switch', { from: 'previous', to: 'current' })
    onAccountChange()
  }
}

export function invalidateAuth(): void {
  auth = null
}

export async function refreshAuth(): Promise<boolean> {
  if (refreshing) return refreshing
  refreshing = (async () => {
    try {
      const response = await fetch('/api/v1/auth/refresh', { method: 'POST', credentials: 'include' })
      if (!response.ok) return false
      const body = await response.json() as {
        code?: string
        data?: { token?: string; userId?: string; expiresAt?: number }
      }
      const next = body.data
      if (body.code !== 'OK' || !next?.token || !next.userId || !next.expiresAt) return false
      setAuth(next.token, next.userId, next.expiresAt)
      return true
    } catch {
      return false
    }
  })().finally(() => { refreshing = null })
  return refreshing
}

export function clearAccountState(): void {
  auth = null
  onAccountChange()
}
