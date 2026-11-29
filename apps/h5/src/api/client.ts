import { getAuth, invalidateAuth, refreshAuth, clearAccountState } from './auth'
import { syncServerTime } from './clock'
import { getDisplay } from './display'
import { appendQuery } from './url'
import { track } from '../telemetry/events'
import type { Envelope } from './types'

export const APP_VERSION = import.meta.env.VITE_CLIENT_VERSION ?? 'h5.3.2.1'
export const MIN_CLIENT_VERSION = 'h5.3.0.0'
const API_BASE = (import.meta.env.VITE_API_BASE_URL ?? '/api/v1').replace(/\/$/, '')
const KEEP_QUERY_KEYS = ['orderId', 'refundId', 'hotelId', 'roomTypeId', 'scene', 'lang']

const HTTP_CODE_MAP: Record<number, string> = {
  400: 'INVALID_PARAM', 401: 'UNAUTHORIZED', 403: 'FORBIDDEN', 409: 'ORDER_STATUS_CONFLICT',
  413: 'PAYLOAD_TOO_LARGE', 414: 'URL_TOO_LONG', 429: 'RATE_LIMITED', 500: 'INTERNAL_ERROR',
  503: 'DOWNSTREAM_UNAVAILABLE', 504: 'REQUEST_TIMEOUT',
}

export class ApiError extends Error {
  constructor(
    readonly code: string,
    readonly status: number,
    readonly requestId?: string,
    readonly params: Record<string, unknown> = {},
  ) {
    super(code)
    this.name = 'ApiError'
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST'
  body?: unknown
  query?: Record<string, string | number | undefined | null>
  write?: boolean
  idempotencyKey?: string
  signal?: AbortSignal
  etag?: string
  timeoutMs?: number
  authRetried?: boolean
  readRetried?: boolean
}

export interface ApiResult<T> {
  data: T
  requestId?: string
  etag?: string | null
  notModified?: boolean
}

export function newIdempotencyKey(): string {
  return crypto.randomUUID()
}

export function compareVersion(a: string, b: string): number {
  const first = a.split('.').map(Number)
  const second = b.split('.').map(Number)
  for (let i = 0; i < Math.max(first.length, second.length); i += 1) {
    const diff = (first[i] ?? 0) - (second[i] ?? 0)
    if (diff !== 0) return diff
  }
  return 0
}

const etagStore = new Map<string, string>()

export function getEtag(key: string): string | undefined {
  return etagStore.get(key)
}

export function setEtag(key: string, etag?: string | null): void {
  if (etag) etagStore.set(key, etag)
}

export function clearEtags(): void {
  etagStore.clear()
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<ApiResult<T>> {
  const method = options.method ?? 'GET'
  const write = options.write ?? false
  const url = appendQuery(`${API_BASE}${path}`, options.query ?? {}, KEEP_QUERY_KEYS)
  const controller = new AbortController()
  const timeout = window.setTimeout(() => controller.abort(), options.timeoutMs ?? (write ? 5000 : 3000))
  const onAbort = () => controller.abort()
  if (options.signal) {
    if (options.signal.aborted) controller.abort()
    else options.signal.addEventListener('abort', onAbort, { once: true })
  }

  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    'X-Display-Lang': getDisplay().lang,
    'X-Display-Tz': getDisplay().tz,
    'X-Client-Version': APP_VERSION,
    'X-Trace-Id': newIdempotencyKey(),
  }
  const auth = getAuth()
  if (auth) headers.Authorization = `Bearer ${auth.token}`
  if (options.etag) headers['If-None-Match'] = options.etag
  if (write) headers['X-Idempotency-Key'] = options.idempotencyKey ?? ''

  let response: Response
  try {
    response = await fetch(url, {
      method,
      headers,
      body: options.body === undefined ? undefined : JSON.stringify(options.body),
      signal: controller.signal,
    })
  } catch (cause) {
    const timedOut = (cause as Error)?.name === 'AbortError' && !options.signal?.aborted
    if (timedOut && !write && !options.readRetried) {
      return request<T>(path, { ...options, readRetried: true })
    }
    const code = timedOut ? 'REQUEST_TIMEOUT' : 'NETWORK_ERROR'
    track('api_error_code', { code, method })
    throw new ApiError(code, 0)
  } finally {
    window.clearTimeout(timeout)
    options.signal?.removeEventListener('abort', onAbort)
  }

  syncServerTime(Number(response.headers.get('X-Server-Time')) || undefined)
  let envelope: Envelope<T> | null = null
  if (response.status !== 304) {
    try {
      envelope = await response.json() as Envelope<T>
    } catch {
      envelope = null
    }
  }
  syncServerTime(envelope?.serverTime)
  if (response.status === 304) {
    return { data: undefined as T, notModified: true }
  }

  const code = envelope?.code ?? HTTP_CODE_MAP[response.status] ?? 'UNKNOWN'
  if (!response.ok || code !== 'OK') {
    if (code === 'UNAUTHORIZED' && !options.authRetried) {
      invalidateAuth()
      if (await refreshAuth()) {
        return request<T>(path, { ...options, authRetried: true })
      }
      clearAccountState()
    }
    track('api_error_code', { code, status: response.status, method })
    throw new ApiError(code, response.status, envelope?.requestId, envelope?.params)
  }

  return { data: envelope!.data as T, requestId: envelope?.requestId, etag: response.headers.get('ETag') }
}
