export type OrderAction = 'refresh' | 'cancel'

const ACTIONS: Record<string, OrderAction[]> = {
  CREATED: ['refresh', 'cancel'],
  PENDING_PAY: ['refresh', 'cancel'],
  PAID: ['refresh', 'cancel'],
  CONFIRMED: ['refresh', 'cancel'],
  CANCELLING: ['refresh'],
  CANCELLED: ['refresh'],
  CLOSED: ['refresh'],
  REFUND_FAILED: ['refresh'],
}

export function actionsFor(status: string): OrderAction[] {
  return ACTIONS[status] ?? ['refresh']
}

export function can(status: string, action: OrderAction): boolean {
  return actionsFor(status).includes(action)
}
