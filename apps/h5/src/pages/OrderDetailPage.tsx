import { useEffect, useState } from 'react'
import { useNavigate, useParams } from 'react-router-dom'
import { T } from '../i18n/translateAdapter'
import { codeKey, eventKeys, orderStatusKeys, serviceHoursKeys } from '../i18n/codeMap'
import { ApiError } from '../api/client'
import { useOrder } from '../api/orders'
import { useDisplay } from '../api/display'
import { ErrorBanner, errorBanner } from '../components/ErrorBanner'
import { AmountLine } from '../components/AmountLine'
import { DateTimeDual } from '../components/DateTimeDual'
import styles from './OrderDetailPage.module.css'

export function OrderDetailPage() {
  const { orderId = '' } = useParams()
  const navigate = useNavigate()
  const { tz, applyOrderTz } = useDisplay()
  const query = useOrder(orderId)
  const [copied, setCopied] = useState(false)

  useEffect(() => {
    if (query.data?.stay.displayTimezone) applyOrderTz(query.data.stay.displayTimezone)
  }, [query.data?.stay.displayTimezone, applyOrderTz])

  if (query.isPending) {
    return <main><div className="skeleton-block" /><div className="skeleton-block" /><div className="skeleton-block" /></main>
  }
  if (query.error) {
    return (
      <main>
        <ErrorBanner value={errorBanner(query.error as ApiError)} />
        <button type="button" className="secondary" onClick={() => query.refetch()}><T id="BTN_REFRESH" /></button>
      </main>
    )
  }
  const order = query.data
  if (!order) return null
  const hotelTz = order.stay.hotelTimezone || 'Asia/Shanghai'

  const copy = () => {
    void navigator.clipboard.writeText(order.hotel.nameOriginal)
      .then(() => setCopied(true))
      .catch(() => setCopied(false))
  }

  return (
    <main>
      <T id="ORDER_DETAIL_TITLE" className="card-title" />
      <ErrorBanner value={null} />
      <section className="card">
        <T id="LABEL_HOTEL_NAME_ORIGINAL" className={styles.metaLabel} />
        <span className={styles.hotelName} translate="no" data-notranslate>{order.hotel.nameOriginal}</span>
        {order.hotel.addressOriginal && (
          <span className={styles.hotelAddress} translate="no" data-notranslate>{order.hotel.addressOriginal}</span>
        )}
        <button type="button" className="secondary" onClick={copy}>
          <T id={copied ? 'BTN_COPIED' : 'BTN_COPY_CHINESE_NAME'} />
        </button>
        {order.hotel.nameEn && (
          <span className={styles.hotelAddress}>
            <T id="HOTEL_NAME_EN" /> <span translate="no" data-notranslate>{order.hotel.nameEn}</span>
          </span>
        )}
      </section>

      <section className="card">
        <T id="LABEL_ORDER_STATUS" className={styles.metaLabel} />
        <T id={codeKey(orderStatusKeys, order.orderStatus, 'ORDER_STATUS_UNKNOWN')} className={styles.status} />
        <T id="LABEL_ORDER_NO" className={styles.metaLabel} />
        <span translate="no" data-notranslate>{order.orderNo}</span>
      </section>

      <section className="card">
        <DateTimeDual at={order.stay.checkInAt} hotelTz={hotelTz} displayTz={tz} labelKey="LABEL_CHECK_IN" />
        <DateTimeDual at={order.stay.checkOutAt} hotelTz={hotelTz} displayTz={tz} labelKey="LABEL_CHECK_OUT" />
      </section>

      <section className="card">
        <T id="LABEL_GUESTS" className="card-title" />
        {order.guests.map((guest, index) => (
          <div className={styles.guest} key={`${order.orderId}-guest-${index}`}>
            <span translate="no" data-notranslate>{guest.surname} {guest.givenName}</span>
            <span translate="no" data-notranslate>{guest.docNoMask}</span>
          </div>
        ))}
      </section>

      <section className="card">
        <AmountLine labelKey="LABEL_TOTAL" money={order.amounts.total} />
        <AmountLine labelKey="LABEL_DISPLAY_AMOUNT" money={order.amounts.display} />
        {order.amounts.items.map((item, index) => (
          <AmountLine key={`${item.itemType}-${index}`} labelKey="LABEL_AMOUNT_ITEM" money={item} />
        ))}
      </section>

      <section className="card">
        <T id="LABEL_TIMELINE" className="card-title" />
        {order.timeline.map((event, index) => (
          <div className={styles.event} key={`${event.eventCode}-${index}`}>
            <T id={codeKey(eventKeys, event.eventCode, 'EVENT_UNKNOWN')} />
            <span translate="no" data-notranslate className={styles.eventTime}>{new Date(event.at).toISOString()}</span>
          </div>
        ))}
      </section>

      {order.serviceLanguage && (
        <section className="card">
          <T id="LABEL_SERVICE_LANGUAGE" className={styles.metaLabel} />
          <span translate="no" data-notranslate>{order.serviceLanguage.languages.join(' / ')}</span>
          {order.serviceLanguage.hoursCode && (
            <>
              <T id="LABEL_SERVICE_HOURS" className={styles.metaLabel} />
              <T id={codeKey(serviceHoursKeys, order.serviceLanguage.hoursCode, 'SERVICE_HOURS_UNKNOWN')} />
            </>
          )}
        </section>
      )}

      <section className="card">
        <T id="LABEL_TERMS_SNAPSHOT" className={styles.metaLabel} />
        <span translate="no" data-notranslate>
          {order.termsSnapshot.version} / {order.termsSnapshot.lang}
        </span>
      </section>

      {order.refundUnavailable && (
        <div className="notice-banner"><T id="REFUND_UNAVAILABLE_HINT" /></div>
      )}

      <div className="sticky-action">
        <button type="button" className="secondary" onClick={() => navigate(`/orders/${order.orderId}/cancel`)}>
          <T id="BTN_CANCEL_ORDER" />
        </button>
      </div>
    </main>
  )
}
