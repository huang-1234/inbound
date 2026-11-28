import { describe, expect, it } from 'vitest'
import { actionsFor, can } from '../src/domain/order-status'

describe('订单状态派生可执行动作', () => {
  it.each(['CREATED', 'PENDING_PAY', 'PAID', 'CONFIRMED'])('%s 可刷新也可取消', (status) => {
    expect(actionsFor(status)).toEqual(['refresh', 'cancel'])
    expect(can(status, 'refresh')).toBe(true)
    expect(can(status, 'cancel')).toBe(true)
  })

  it.each(['CANCELLING', 'CANCELLED', 'CLOSED', 'REFUND_FAILED'])('%s 只可刷新', (status) => {
    expect(actionsFor(status)).toEqual(['refresh'])
    expect(can(status, 'refresh')).toBe(true)
    expect(can(status, 'cancel')).toBe(false)
  })

  it('未知状态只可刷新，不暴露取消入口', () => {
    expect(actionsFor('SOME_NEW_STATUS')).toEqual(['refresh'])
    expect(can('SOME_NEW_STATUS', 'refresh')).toBe(true)
    expect(can('SOME_NEW_STATUS', 'cancel')).toBe(false)
  })
})
