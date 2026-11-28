import { zhText, type TranslationKey } from './zh-CN'

export type OrderStatusCode =
  | 'CREATED' | 'PENDING_PAY' | 'PAID' | 'CONFIRMED'
  | 'CANCELLING' | 'CANCELLED' | 'REFUND_FAILED' | 'CLOSED'

export type RefundStatusCode = 'INIT' | 'PROCESSING' | 'SUCCESS' | 'FAILED'
export type PenaltyTypeCode = 'FREE' | 'FIXED' | 'FIRST_NIGHT'
export type DocTypeCode = 'PASSPORT' | 'HKMO_PERMIT' | 'TW_PERMIT'
export type AmountItemTypeCode = 'ROOM' | 'TAX' | 'FEE' | 'DISCOUNT' | 'PENALTY' | 'REFUND'
export type FxModeCode = 'ORIGINAL_AMOUNT' | 'RATE_AT_REFUND'
export type CancelReasonCode = 'PLAN_CHANGED' | 'FLIGHT_CHANGED' | 'BOOKED_ELSEWHERE' | 'PRICE_ISSUE' | 'OTHER'
export type RefundEtaCode = '7_15' | '3_7'
export type ServiceHoursCode = 'SERVICE_HOURS_0900_2100' | 'SERVICE_HOURS_24H'
export type DeadlineRuleCode = 'HOTEL_LOCAL_DAY_18:00'
export type DescriptionCode = 'ROOM_2_NIGHTS' | 'ROOM_NIGHTS' | 'CITY_TAX'
export type TimelineEventCode =
  | 'ORDER_CREATED' | 'PAY_SUCCEEDED' | 'HOTEL_CONFIRMED' | 'ORDER_CANCELLED'
  | 'REFUND_REQUESTED' | 'REFUND_ACCEPTED' | 'REFUND_SUCCEEDED' | 'REFUND_FAILED'

export type ErrorCode =
  | 'INVALID_PARAM' | 'UNAUTHORIZED' | 'FORBIDDEN' | 'QUOTE_EXPIRED' | 'PRICE_CHANGED'
  | 'ROOM_UNAVAILABLE' | 'HOTEL_NOT_ELIGIBLE' | 'GUEST_DOC_INVALID' | 'TERMS_VERSION_EXPIRED'
  | 'FX_RATE_UNAVAILABLE' | 'AMOUNT_MISMATCH' | 'IDEMPOTENCY_CONFLICT' | 'PAYMENT_FAILED'
  | 'ORDER_STATUS_CONFLICT' | 'CANCEL_DEADLINE_PASSED' | 'PENALTY_CHANGED' | 'REFUND_IN_PROGRESS'
  | 'DOWNSTREAM_UNAVAILABLE' | 'RATE_LIMITED' | 'PAYLOAD_TOO_LARGE' | 'REQUEST_TIMEOUT'
  | 'INTERNAL_ERROR' | 'ORDER_NOT_FOUND' | 'TERMS_LANG_UNAVAILABLE' | 'RISK_REJECTED'
  // 以下为前端本地产生的错误码（无服务端响应），不属于契约 §8.2 的服务端错误码。
  | 'NETWORK_ERROR'

export const orderStatusKeys: Record<OrderStatusCode, TranslationKey> = {
  CREATED: 'ORDER_STATUS_CREATED',
  PENDING_PAY: 'ORDER_STATUS_PENDING_PAY',
  PAID: 'ORDER_STATUS_PAID',
  CONFIRMED: 'ORDER_STATUS_CONFIRMED',
  CANCELLING: 'ORDER_STATUS_CANCELLING',
  CANCELLED: 'ORDER_STATUS_CANCELLED',
  REFUND_FAILED: 'ORDER_STATUS_REFUND_FAILED',
  CLOSED: 'ORDER_STATUS_CLOSED',
}

export const refundStatusKeys: Record<RefundStatusCode, TranslationKey> = {
  INIT: 'REFUND_STATUS_INIT',
  PROCESSING: 'REFUND_STATUS_PROCESSING',
  SUCCESS: 'REFUND_STATUS_SUCCESS',
  FAILED: 'REFUND_STATUS_FAILED',
}

export const penaltyTypeKeys: Record<PenaltyTypeCode, TranslationKey> = {
  FREE: 'PENALTY_FREE',
  FIXED: 'PENALTY_FIXED',
  FIRST_NIGHT: 'PENALTY_FIRST_NIGHT',
}

export const docTypeKeys: Record<DocTypeCode, TranslationKey> = {
  PASSPORT: 'DOC_TYPE_PASSPORT',
  HKMO_PERMIT: 'DOC_TYPE_HKMO_PERMIT',
  TW_PERMIT: 'DOC_TYPE_TW_PERMIT',
}

export const amountItemKeys: Record<AmountItemTypeCode, TranslationKey> = {
  ROOM: 'AMOUNT_ITEM_ROOM',
  TAX: 'AMOUNT_ITEM_TAX',
  FEE: 'AMOUNT_ITEM_FEE',
  DISCOUNT: 'AMOUNT_ITEM_DISCOUNT',
  PENALTY: 'AMOUNT_ITEM_PENALTY',
  REFUND: 'AMOUNT_ITEM_REFUND',
}

export const descriptionKeys: Record<DescriptionCode, TranslationKey> = {
  ROOM_2_NIGHTS: 'DESC_ROOM_2_NIGHTS',
  ROOM_NIGHTS: 'DESC_ROOM_NIGHTS',
  CITY_TAX: 'DESC_CITY_TAX',
}

export const eventKeys: Record<TimelineEventCode, TranslationKey> = {
  ORDER_CREATED: 'EVENT_ORDER_CREATED',
  PAY_SUCCEEDED: 'EVENT_PAY_SUCCEEDED',
  HOTEL_CONFIRMED: 'EVENT_HOTEL_CONFIRMED',
  ORDER_CANCELLED: 'EVENT_ORDER_CANCELLED',
  REFUND_REQUESTED: 'EVENT_REFUND_REQUESTED',
  REFUND_ACCEPTED: 'EVENT_REFUND_ACCEPTED',
  REFUND_SUCCEEDED: 'EVENT_REFUND_SUCCEEDED',
  REFUND_FAILED: 'EVENT_REFUND_FAILED',
}

export const fxModeKeys: Record<FxModeCode, TranslationKey> = {
  ORIGINAL_AMOUNT: 'FX_MODE_ORIGINAL_AMOUNT',
  RATE_AT_REFUND: 'FX_MODE_RATE_AT_REFUND',
}

export const refundEtaKeys: Record<RefundEtaCode, TranslationKey> = {
  '7_15': 'REFUND_ETA_7_15',
  '3_7': 'REFUND_ETA_3_7',
}

export const serviceHoursKeys: Record<ServiceHoursCode, TranslationKey> = {
  SERVICE_HOURS_0900_2100: 'SERVICE_HOURS_0900_2100',
  SERVICE_HOURS_24H: 'SERVICE_HOURS_24H',
}

export const deadlineRuleKeys: Record<DeadlineRuleCode, TranslationKey> = {
  'HOTEL_LOCAL_DAY_18:00': 'DEADLINE_HOTEL_LOCAL_DAY_18_00',
}

export const cancelReasonKeys: Record<CancelReasonCode, TranslationKey> = {
  PLAN_CHANGED: 'CANCEL_REASON_PLAN_CHANGED',
  FLIGHT_CHANGED: 'CANCEL_REASON_FLIGHT_CHANGED',
  BOOKED_ELSEWHERE: 'CANCEL_REASON_BOOKED_ELSEWHERE',
  PRICE_ISSUE: 'CANCEL_REASON_PRICE_ISSUE',
  OTHER: 'CANCEL_REASON_OTHER',
}

export const errorKeys: Record<ErrorCode, TranslationKey> = {
  INVALID_PARAM: 'ERROR_INVALID_PARAM',
  UNAUTHORIZED: 'ERROR_UNAUTHORIZED',
  FORBIDDEN: 'ERROR_FORBIDDEN',
  QUOTE_EXPIRED: 'ERROR_QUOTE_EXPIRED',
  PRICE_CHANGED: 'ERROR_PRICE_CHANGED',
  ROOM_UNAVAILABLE: 'ERROR_ROOM_UNAVAILABLE',
  HOTEL_NOT_ELIGIBLE: 'ERROR_HOTEL_NOT_ELIGIBLE',
  GUEST_DOC_INVALID: 'ERROR_GUEST_DOC_INVALID',
  TERMS_VERSION_EXPIRED: 'ERROR_TERMS_VERSION_EXPIRED',
  FX_RATE_UNAVAILABLE: 'ERROR_FX_RATE_UNAVAILABLE',
  AMOUNT_MISMATCH: 'ERROR_AMOUNT_MISMATCH',
  IDEMPOTENCY_CONFLICT: 'ERROR_IDEMPOTENCY_CONFLICT',
  PAYMENT_FAILED: 'ERROR_PAYMENT_FAILED',
  ORDER_STATUS_CONFLICT: 'ERROR_ORDER_STATUS_CONFLICT',
  // 服务端已不再返回该码（契约 v1.3 §8.2 收敛）；免费取消截止已过用 isFreeCancel=false 表达。
  // 保留此 key 仅用于本地提示文案复用，不要据此判断接口错误。
  CANCEL_DEADLINE_PASSED: 'ERROR_CANCEL_DEADLINE_PASSED',
  PENALTY_CHANGED: 'ERROR_PENALTY_CHANGED',
  REFUND_IN_PROGRESS: 'ERROR_REFUND_IN_PROGRESS',
  DOWNSTREAM_UNAVAILABLE: 'ERROR_DOWNSTREAM_UNAVAILABLE',
  RATE_LIMITED: 'ERROR_RATE_LIMITED',
  PAYLOAD_TOO_LARGE: 'ERROR_PAYLOAD_TOO_LARGE',
  REQUEST_TIMEOUT: 'ERROR_REQUEST_TIMEOUT',
  INTERNAL_ERROR: 'ERROR_INTERNAL_ERROR',
  ORDER_NOT_FOUND: 'ERROR_ORDER_NOT_FOUND',
  TERMS_LANG_UNAVAILABLE: 'ERROR_TERMS_LANG_UNAVAILABLE',
  RISK_REJECTED: 'ERROR_GENERIC',
  NETWORK_ERROR: 'ERROR_NETWORK',
}

const maps = [
  orderStatusKeys, refundStatusKeys, penaltyTypeKeys, docTypeKeys, amountItemKeys,
  descriptionKeys, eventKeys, fxModeKeys, refundEtaKeys, serviceHoursKeys,
  deadlineRuleKeys, cancelReasonKeys, errorKeys,
]

export function codeKey(map: Record<string, TranslationKey>, code: string | null | undefined, fallback: TranslationKey): TranslationKey {
  if (!code) return fallback
  return map[code] ?? fallback
}

export function codeText(map: Record<string, TranslationKey>, code: string | null | undefined, fallback: TranslationKey, params?: Record<string, string | number>): string {
  return zhText(codeKey(map, code, fallback), params)
}

export const allMappedCodes = maps.flatMap((map) => Object.keys(map))
export const allMappedKeys = maps.flatMap((map) => Object.values(map))
