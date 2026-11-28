import { T } from '../i18n/translateAdapter'
import { codeKey, deadlineRuleKeys, penaltyTypeKeys } from '../i18n/codeMap'
import { formatMoney } from './AmountLine'
import { DateTimeDual } from './DateTimeDual'
import { parts } from '../lib/date'
import type { CancelPolicy as CancelPolicyData } from '../api/types'
import styles from './CancelPolicy.module.css'

export function CancelPolicy({ policy, hotelTz, displayTz }: {
  policy: CancelPolicyData
  hotelTz: string
  displayTz: string
}) {
  const local = parts(policy.freeCancelDeadlineAt, hotelTz)
  return (
    <section className="card">
      <T id="LABEL_CANCEL_POLICY" className="card-title" />
      <T id="CANCEL_FREE_DEADLINE" params={{ date: local.date, time: local.time }} className={styles.deadline} />
      <DateTimeDual
        at={policy.freeCancelDeadlineAt}
        hotelTz={hotelTz}
        displayTz={displayTz}
        labelKey="LABEL_FREE_CANCEL_DEADLINE"
      />
      {policy.deadlineRuleCode && (
        <T id={codeKey(deadlineRuleKeys, policy.deadlineRuleCode, 'OPTIONAL_UNAVAILABLE')} className={styles.rule} />
      )}
      {policy.rules.map((rule, index) => (
        <div className={styles.ruleRow} key={`${rule.penaltyType}-${index}`}>
          <T id={codeKey(penaltyTypeKeys, rule.penaltyType, 'PENALTY_UNKNOWN')} />
          <span className={styles.ruleFee} translate="no" data-notranslate>
            {formatMoney(rule.fee)} {rule.fee.currency}
          </span>
        </div>
      ))}
    </section>
  )
}
