import { describe, expect, it } from 'vitest'
import { allMappedCodes, allMappedKeys, codeKey, errorKeys, orderStatusKeys } from '../src/i18n/codeMap'
import { zh } from '../src/i18n/zh-CN'

const contractCodes = [
  'CREATED', 'PENDING_PAY', 'PAID', 'CONFIRMED', 'CANCELLING', 'CANCELLED', 'REFUND_FAILED', 'CLOSED',
  'INIT', 'PROCESSING', 'SUCCESS', 'FAILED',
  'FREE', 'FIXED', 'FIRST_NIGHT',
  'PASSPORT', 'HKMO_PERMIT', 'TW_PERMIT',
  'ROOM', 'TAX', 'FEE', 'DISCOUNT', 'PENALTY', 'REFUND',
  'ORIGINAL_AMOUNT', 'RATE_AT_REFUND',
  'PLAN_CHANGED', 'FLIGHT_CHANGED', 'BOOKED_ELSEWHERE', 'PRICE_ISSUE', 'OTHER',
  '7_15', '3_7', 'SERVICE_HOURS_0900_2100', 'SERVICE_HOURS_24H', 'HOTEL_LOCAL_DAY_18:00',
  'ROOM_2_NIGHTS', 'ROOM_NIGHTS', 'CITY_TAX',
  'ORDER_CREATED', 'PAY_SUCCEEDED', 'HOTEL_CONFIRMED', 'ORDER_CANCELLED',
  'REFUND_REQUESTED', 'REFUND_ACCEPTED', 'REFUND_SUCCEEDED', 'REFUND_FAILED',
  'INVALID_PARAM', 'UNAUTHORIZED', 'FORBIDDEN', 'QUOTE_EXPIRED', 'PRICE_CHANGED',
  'ROOM_UNAVAILABLE', 'HOTEL_NOT_ELIGIBLE', 'GUEST_DOC_INVALID', 'TERMS_VERSION_EXPIRED',
  'FX_RATE_UNAVAILABLE', 'AMOUNT_MISMATCH', 'IDEMPOTENCY_CONFLICT', 'PAYMENT_FAILED',
  'ORDER_STATUS_CONFLICT', 'CANCEL_DEADLINE_PASSED', 'PENALTY_CHANGED', 'REFUND_IN_PROGRESS',
  'DOWNSTREAM_UNAVAILABLE', 'RATE_LIMITED', 'PAYLOAD_TOO_LARGE', 'REQUEST_TIMEOUT',
  'INTERNAL_ERROR', 'ORDER_NOT_FOUND', 'TERMS_LANG_UNAVAILABLE', 'RISK_REJECTED',
]

describe('codeMap 完整性', () => {
  it('覆盖接口契约中的全部 code', () => {
    for (const code of contractCodes) expect(allMappedCodes).toContain(code)
  })

  it('所有映射目标都在唯一中文文案表中', () => {
    for (const key of allMappedKeys) expect(key in zh).toBe(true)
  })

  it('未知 code 走兜底文案', () => {
    expect(codeKey(orderStatusKeys, 'NEW_STATUS', 'ORDER_STATUS_UNKNOWN')).toBe('ORDER_STATUS_UNKNOWN')
    expect(codeKey(errorKeys, undefined, 'ERROR_UNKNOWN')).toBe('ERROR_UNKNOWN')
  })
})
