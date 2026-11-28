import { useEffect } from 'react'
import type { Money } from '../api/types'
import type { TranslationKey } from '../i18n/zh-CN'
import { track } from '../telemetry/events'
import { AmountLine } from './AmountLine'
import { ErrorBanner } from './ErrorBanner'

export function PriceBreakdown({ lines, total, currency }: {
  lines: { key: string; labelKey: TranslationKey; money: Money }[]
  total: Money
  currency: string
}) {
  const expected = lines.reduce((sum, line) => sum + line.money.amount, 0)
  // 行项必须与 total 同币种且求和一致；不一致只报错，不修正金额。
  const mismatch = total.currency !== currency
    || lines.some((line) => line.money.currency !== currency)
    || expected !== total.amount

  useEffect(() => {
    // FE-L1-27：埋点不得含金额，只上报「发生了一致性失败」这一事实。
    if (mismatch) track('amount_mismatch', { mismatch: true })
  }, [mismatch])

  return (
    <>
      {lines.map((line) => (
        <AmountLine key={line.key} labelKey={line.labelKey} money={line.money} />
      ))}
      <AmountLine labelKey="LABEL_TOTAL" money={total} />
      <ErrorBanner value={mismatch ? { key: 'ERROR_AMOUNT_MISMATCH' } : null} />
    </>
  )
}
