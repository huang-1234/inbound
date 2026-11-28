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
    case 'INTERNAL_ERROR':
    case 'UNKNOWN':
      return { key: 'ERROR_GENERIC', params: { requestId: error.requestId ?? '-' } }
    default:
      return { key: errorKeys[error.code as keyof typeof errorKeys] ?? 'ERROR_UNKNOWN', params: { requestId: error.requestId ?? '-' } }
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
