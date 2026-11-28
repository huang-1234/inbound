import { useEffect, useRef, useState } from 'react'
import { T, Overlay } from '../i18n/translateAdapter'
import { usePageQuery } from '../pageQuery'
import {
  cancelReasonKeys, codeKey, fxModeKeys, penaltyTypeKeys, refundEtaKeys, refundStatusKeys, eventKeys,
  type CancelReasonCode,
} from '../i18n/codeMap'
import { ApiError, newIdempotencyKey } from '../api/client'
import { cancelOrder, getOrder, useCancelPreview, useRefund } from '../api/orders'
import { useDisplay } from '../api/display'
import { ErrorBanner, errorBanner, type Banner } from '../components/ErrorBanner'
import { AmountLine } from '../components/AmountLine'
import { DateTimeDual } from '../components/DateTimeDual'
import { parts } from '../lib/date'
import { track } from '../telemetry/events'
import styles from './CancelPage.module.css'

type Step = 'preview' | 'confirm' | 'progress'

export function CancelPage() {
  const { query } = usePageQuery()
  const orderId = query.orderId ?? ''
  const { lang, tz } = useDisplay()
  const previewQuery = useCancelPreview(orderId)
  const preview = previewQuery.data

  const [step, setStep] = useState<Step>('preview')
  const [reason, setReason] = useState<CancelReasonCode>('PLAN_CHANGED')
  const [otherReason, setOtherReason] = useState('')
  const [accepted, setAccepted] = useState(false)
  const [banner, setBanner] = useState<Banner | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const [refundId, setRefundId] = useState('')
  const [stopped, setStopped] = useState(false)
  const keyRef = useRef<string | null>(null)
  const attemptedRef = useRef(false)
  const refundQuery = useRefund(refundId, step === 'progress')

  useEffect(() => {
    if (step !== 'progress') return
    const timer = window.setTimeout(() => setStopped(true), 10 * 60 * 1000)
    return () => window.clearTimeout(timer)
  }, [step, refundId])

  const confirmResult = async () => {
    try {
      const detail = await getOrder(orderId)
      if (detail.data.refund?.refundId) {
        setRefundId(detail.data.refund.refundId)
        setStep('progress')
      } else if (detail.data.orderStatus === 'CANCELLING') {
        setBanner({ key: 'ERROR_PROCESSING' })
      } else {
        setBanner({ key: 'ERROR_REQUEST_TIMEOUT' })
      }
    } catch (cause) {
      setBanner(errorBanner(cause as ApiError))
    }
  }

  const submit = async () => {
    if (!preview) return
    if (!keyRef.current) return
    if (attemptedRef.current) track('idempotency_key_reuse_count', { action: 'cancel' })
    attemptedRef.current = true
    const key = keyRef.current
    setSubmitting(true)
    setBanner(null)
    try {
      const result = await cancelOrder(orderId, {
        cancelReasonCode: reason,
        expectedPenalty: { amount: preview.penalty.amount, currency: preview.penalty.currency },
        termsAccepted: { version: preview.termsVersion, lang },
      }, key)
      keyRef.current = null
      setStep('progress')
      setRefundId(result.refundId)
    } catch (cause) {
      const error = cause as ApiError
      if (error.code === 'PENALTY_CHANGED') {
        track('penalty_changed_count', { entity: 'cancel' })
        keyRef.current = null
        attemptedRef.current = false
        setAccepted(false)
        setStep('preview')
        setBanner({ key: 'NOTICE_PENALTY_CHANGED' })
        await previewQuery.refetch()
        return
      }
      if (error.code === 'REFUND_IN_PROGRESS') {
        const activeRefund = String(error.params.refundId ?? '')
        if (activeRefund) {
          setRefundId(activeRefund)
          setStep('progress')
          return
        }
      }
      if (error.code === 'ORDER_STATUS_CONFLICT') {
        keyRef.current = null
        attemptedRef.current = false
        setStep('preview')
        setBanner({ key: 'NOTICE_STATUS_CONFLICT' })
        await previewQuery.refetch()
        return
      }
      if (error.code === 'REQUEST_TIMEOUT') {
        await confirmResult()
        return
      }
      setBanner(errorBanner(error))
    } finally {
      setSubmitting(false)
    }
  }

  if (previewQuery.isPending) {
    return <main><div className="skeleton-block" /><div className="skeleton-block" /></main>
  }
  if (!preview) {
    return (
      <main>
        <ErrorBanner value={errorBanner(previewQuery.error as ApiError)} />
        <button type="button" className="secondary" onClick={() => previewQuery.refetch()}><T id="BTN_REFRESH" /></button>
      </main>
    )
  }

  const hotelTz = 'Asia/Shanghai'
  const deadline = parts(preview.freeCancelDeadlineAt, hotelTz)
  const refund = refundQuery.data

  return (
    <main>
      <T id="CANCEL_TITLE" className="card-title" />
      <ErrorBanner value={banner} />

      {step !== 'progress' && (
        <>
          <section className="card">
            <T id="CANCEL_IRREVERSIBLE" className={styles.warning} />
            <T id="CANCEL_FREE_DEADLINE" params={{ date: deadline.date, time: deadline.time }} />
            <DateTimeDual
              at={preview.freeCancelDeadlineAt}
              hotelTz={hotelTz}
              displayTz={tz}
              labelKey="LABEL_CANCEL_POLICY"
            />
            <T id={codeKey(penaltyTypeKeys, preview.penalty.penaltyType, 'PENALTY_UNKNOWN')} />
            <AmountLine labelKey="LABEL_PENALTY" money={preview.penalty} />
            <AmountLine labelKey="LABEL_REFUND_CNY" money={preview.refundCny} />
            <AmountLine labelKey="LABEL_REFUND_DISPLAY" money={preview.refundDisplay} />
            <T id="LABEL_FX_MODE_RULE" className={styles.metaLabel} />
            <T id={codeKey(fxModeKeys, preview.fxMode, 'FX_MODE_UNKNOWN')} />
            <T id="LABEL_REFUND_ETA" className={styles.metaLabel} />
            <T id={codeKey(refundEtaKeys, preview.refundEtaWorkdays, 'REFUND_ETA_UNKNOWN')} />
          </section>

          <section className="card">
            <T id="LABEL_CANCEL_REASON" className="card-title" />
            {(Object.keys(cancelReasonKeys) as CancelReasonCode[]).map((code) => (
              <label className={styles.reason} key={code}>
                <input
                  type="radio"
                  name="cancel-reason"
                  checked={reason === code}
                  onChange={() => { keyRef.current = null; setReason(code) }}
                />
                <T id={cancelReasonKeys[code]} />
              </label>
            ))}
            {reason === 'OTHER' && (
              <input
                className="notranslate"
                translate="no"
                value={otherReason}
                aria-label="OTHER"
                onChange={(event) => { keyRef.current = null; setOtherReason(event.target.value) }}
              />
            )}
          </section>

          <label className={styles.termsCheck}>
            <input
              type="checkbox"
              checked={accepted}
              onChange={(event) => { keyRef.current = null; setAccepted(event.target.checked) }}
            />
            <T id="TERMS_CONFIRM_HINT" params={{ version: preview.termsVersion, lang }} />
          </label>

          <div className="sticky-action">
            <button
              type="button"
              disabled={submitting || !accepted}
              onClick={() => {
                if (!keyRef.current) keyRef.current = newIdempotencyKey()
                setStep('confirm')
              }}
            >
              <T id="BTN_CANCEL_ORDER" />
            </button>
          </div>
        </>
      )}

      {step === 'confirm' && preview && (
        <Overlay>
          <div className={styles.dialog} role="dialog" aria-modal="true">
            <T id="CANCEL_CONFIRM_TITLE" className="card-title" />
            <T id="CANCEL_CONFIRM_IRREVERSIBLE" className={styles.warning} />
            <T id="LABEL_REFUND_ETA" className={styles.metaLabel} />
            <T id={codeKey(refundEtaKeys, preview.refundEtaWorkdays, 'REFUND_ETA_UNKNOWN')} />
            <T id="LABEL_FX_MODE_RULE" className={styles.metaLabel} />
            <T id={codeKey(fxModeKeys, preview.fxMode, 'FX_MODE_UNKNOWN')} />
            <div className={styles.dialogActions}>
              <button type="button" className="secondary" onClick={() => setStep('preview')}><T id="BTN_BACK" /></button>
              <button type="button" disabled={submitting} onClick={() => void submit()}><T id="BTN_CONFIRM_CANCEL" /></button>
            </div>
          </div>
        </Overlay>
      )}

      {step === 'progress' && (
        <section className="card">
          <T id="LABEL_REFUND_PROGRESS" className="card-title" />
          <T id="LABEL_REFUND_STATUS" className={styles.metaLabel} />
          <T id={codeKey(refundStatusKeys, refund?.refundStatus, 'REFUND_STATUS_UNKNOWN')} />
          {refund && (
            <>
              <AmountLine labelKey="LABEL_REFUND_CNY" money={refund.refundCny} />
              <AmountLine labelKey="LABEL_REFUND_DISPLAY" money={refund.refundDisplay} />
              {refund.events.map((event, index) => (
                <div className={styles.event} key={`${event.eventCode}-${index}`}>
                  <T id={codeKey(eventKeys, event.eventCode, 'EVENT_UNKNOWN')} />
                  <span translate="no" data-notranslate className={styles.eventTime}>{new Date(event.at).toISOString()}</span>
                </div>
              ))}
            </>
          )}
          {stopped && (
            <div className="notice-banner">
              <T id="REFUND_MANUAL_HINT" />
              <button type="button" className="secondary" onClick={() => refundQuery.refetch()}>
                <T id="BTN_MANUAL_REFRESH" />
              </button>
            </div>
          )}
        </section>
      )}
    </main>
  )
}
