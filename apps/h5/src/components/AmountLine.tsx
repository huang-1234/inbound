import { T } from '../i18n/translateAdapter'
import type { TranslationKey } from '../i18n/zh-CN'
import type { Money } from '../api/types'
import styles from './AmountLine.module.css'

const MINOR_DIGITS: Record<string, number> = { CNY: 2, USD: 2, HKD: 2, JPY: 0, KRW: 0 }
const SYMBOLS: Record<string, string> = { CNY: '¥', USD: '$', HKD: 'HK$', JPY: '¥', KRW: '₩' }

// 固定格式：符号 + 固定小数位 + 空格 + 货币代码；不使用 toLocaleString。
export function formatMoney(money: Money): string {
  const digits = MINOR_DIGITS[money.currency] ?? 2
  const divisor = 10 ** digits
  const negative = money.amount < 0
  const absolute = Math.abs(money.amount)
  const integer = Math.floor(absolute / divisor)
  const fraction = absolute % divisor
  const grouped = String(integer).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
  const number = digits === 0 ? grouped : `${grouped}.${String(fraction).padStart(digits, '0')}`
  return `${negative ? '-' : ''}${SYMBOLS[money.currency] ?? ''}${number}`
}

export function AmountLine({ labelKey, labelParams, money, note, inline }: {
  labelKey: TranslationKey
  labelParams?: Record<string, string | number>
  money: Money
  note?: string
  /** inline：标签与金额同一行、两端对齐，用于列表卡片等窄区域。 */
  inline?: boolean
}) {
  return (
    <div className={inline ? `${styles.line} ${styles.lineInline}` : styles.line}>
      <T id={labelKey} params={labelParams} className={styles.label} />
      <div className={styles.amountRow}>
        <span className={styles.value} translate="no" data-notranslate>{formatMoney(money)}</span>
        <span className={styles.code} translate="no" data-notranslate>{money.currency}</span>
      </div>
      {note && <span className={styles.note} translate="no" data-notranslate>{note}</span>}
    </div>
  )
}
