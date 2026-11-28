import { T } from '../i18n/translateAdapter'
import { errorKeys } from '../i18n/codeMap'
import type { InterpolationParams, TranslationKey } from '../i18n/zh-CN'
import { formatMoney } from './AmountLine'
import { ApiError } from '../api/client'
import type { Money } from '../api/types'

export interface Banner {
  key: TranslationKey
  params?: InterpolationParams
}

// 带 {requestId} 的模板在拿不到编号时降级为无编号文案，避免出现「请求编号 -」。
const PLAIN_FALLBACK: Partial<Record<TranslationKey, TranslationKey>> = {
  ERROR_GENERIC: 'ERROR_GENERIC_PLAIN',
  ERROR_INTERNAL_ERROR: 'ERROR_INTERNAL_PLAIN',
  ERROR_UNKNOWN: 'ERROR_UNKNOWN_PLAIN',
}

function withRequestId(key: TranslationKey, requestId?: string): Banner {
  if (requestId) return { key, params: { requestId } }
  return { key: PLAIN_FALLBACK[key] ?? key }
}

export function errorBanner(error: ApiError): Banner {
  switch (error.code) {
    case 'PRICE_CHANGED': {
      const next = error.params.newAmount as Money | undefined
      return {
        key: 'ERROR_PRICE_CHANGED',
        params: next ? { amount: formatMoney(next), currency: next.currency } : { amount: '-', currency: '' },
      }
    }
    case 'INVALID_PARAM':
      return { key: 'ERROR_INVALID_PARAM', params: { field: String(error.params.field ?? '-') } }
    case 'GUEST_DOC_INVALID':
      return {
        key: 'ERROR_GUEST_DOC_INVALID',
        params: {
          guestIndex: Number(error.params.guestIndex ?? 0) + 1,
          field: String(error.params.field ?? '-'),
        },
      }
    case 'HOTEL_NOT_ELIGIBLE':
      return { key: 'ERROR_HOTEL_NOT_ELIGIBLE', params: { reasonCode: String(error.params.reasonCode ?? '-') } }
    case 'ORDER_STATUS_CONFLICT':
      return { key: 'ERROR_ORDER_STATUS_CONFLICT', params: { currentStatus: String(error.params.currentStatus ?? '-') } }
    case 'RATE_LIMITED':
      return { key: 'ERROR_RATE_LIMITED', params: { seconds: Math.ceil(Number(error.params.retryAfterMs ?? 0) / 1000) } }
    case 'NETWORK_ERROR':
      return { key: 'ERROR_NETWORK' }
    case 'INTERNAL_ERROR':
      return withRequestId('ERROR_INTERNAL_ERROR', error.requestId)
    case 'UNKNOWN':
      return withRequestId('ERROR_UNKNOWN', error.requestId)
    default:
      return withRequestId(errorKeys[error.code as keyof typeof errorKeys] ?? 'ERROR_UNKNOWN', error.requestId)
  }
}

export function ErrorBanner({ value }: { value: Banner | null }) {
  if (!value) return null
  return (
    <div className="error-banner" role="alert">
      <T id={value.key} params={value.params} />
    </div>
  )
}
