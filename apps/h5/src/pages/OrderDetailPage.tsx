import { useEffect, useState } from 'react'
import { T } from '../i18n/translateAdapter'
import { usePageQuery } from '../pageQuery'
import {
  codeKey, descriptionKeys, docTypeKeys, eventKeys, orderStatusKeys,
  refundStatusKeys, serviceHoursKeys,
} from '../i18n/codeMap'
import { ApiError } from '../api/client'
import { useOrder } from '../api/orders'
import { useDisplay } from '../api/display'
import { ErrorBanner, errorBanner } from '../components/ErrorBanner'
import { AmountLine } from '../components/AmountLine'
import { CancelPolicy } from '../components/CancelPolicy'
import { DateTimeDual } from '../components/DateTimeDual'
import { PriceBreakdown } from '../components/PriceBreakdown'
import { formatStamp } from '../lib/date'
import { actionsFor, can } from '../domain/order-status'
import { Button } from '../ui/Button/Button'
import styles from './OrderDetailPage.module.css'

function dualStamp(at: number, hotelTz: string, displayTz: string): string {
  const hotel = formatStamp(at, hotelTz)
  if (hotelTz === displayTz) return hotel
  return `${hotel} / ${formatStamp(at, displayTz)}`
}

export function OrderDetailPage() {
  const { query: pageQuery, navigateWithQuery } = usePageQuery()
  const orderId = pageQuery.orderId ?? ''
  const { tz, applyOrderTz } = useDisplay()
  const query = useOrder(orderId)
  const [copied, setCopied] = useState(false)

  useEffect(() => {
    if (query.data?.stay.displayTimezone) applyOrderTz(query.data.stay.displayTimezone)
  }, [query.data?.stay.displayTimezone, applyOrderTz])

  if (query.isPending) {
    return (
      <main>
        <div className="skeleton-block" />
        <div className="skeleton-block" />
        <div className="skeleton-block" />
      </main>
    )
  }
  if (query.error) {
    return (
      <main>
        <ErrorBanner value={errorBanner(query.error as ApiError)} />
        <Button variant="secondary" onClick={() => query.refetch()}><T id="BTN_REFRESH" /></Button>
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
    <main className={styles.page}>
      <header className={styles.hero}>
        <div className={styles.heroTop}>
          <T id="LABEL_ORDER_STATUS" className={styles.heroCaption} />
          <span className={styles.badge} data-status={order.orderStatus}>
            <T id={codeKey(orderStatusKeys, order.orderStatus, 'ORDER_STATUS_UNKNOWN')} />
          </span>
        </div>
        <T id="LABEL_HOTEL_NAME_ORIGINAL" className={styles.heroCaption} />
        <h1 className={styles.hotelName} translate="no" data-notranslate>{order.hotel.nameOriginal}</h1>
        {order.hotel.addressOriginal && (
          <span className={styles.hotelMeta} translate="no" data-notranslate>{order.hotel.addressOriginal}</span>
        )}
        {order.hotel.nameEn && (
          <span className={styles.hotelMeta}>
            <T id="HOTEL_NAME_EN" /> <span translate="no" data-notranslate>{order.hotel.nameEn}</span>
          </span>
        )}
        {order.hotel.phoneIntl && (
          <span className={styles.hotelMeta}>
            <T id="HOTEL_PHONE" /> <span translate="no" data-notranslate>{order.hotel.phoneIntl}</span>
          </span>
        )}
        <Button variant="secondary" size="sm" className={styles.copyButton} onClick={copy}>
          <T id={copied ? 'BTN_COPIED' : 'BTN_COPY_CHINESE_NAME'} />
        </Button>
      </header>

      <section className={styles.card}>
        <T id="LABEL_ORDER_NO" className={styles.cardTitle} />
        <div className={styles.kv}>
          <span className={styles.mono} translate="no" data-notranslate>{order.orderNo}</span>
        </div>
        <div className={styles.kv}>
          <T id="LABEL_UPDATED_AT" className={styles.metaLabel} />
          <span className={styles.mono} translate="no" data-notranslate>{formatStamp(order.updatedAt, tz)}</span>
        </div>
      </section>

      <section className={styles.card}>
        <T id="LABEL_STAY" className={styles.cardTitle} />
        <div className={styles.grid}>
          <DateTimeDual at={order.stay.checkInAt} hotelTz={hotelTz} displayTz={tz} labelKey="LABEL_CHECK_IN" />
          <DateTimeDual at={order.stay.checkOutAt} hotelTz={hotelTz} displayTz={tz} labelKey="LABEL_CHECK_OUT" />
        </div>
      </section>

      <section className={styles.card}>
        <T id="LABEL_GUESTS" className={styles.cardTitle} />
        {order.guests.map((guest, index) => (
          <div className={styles.guestRow} key={`${order.orderId}-guest-${index}`}>
            <span className={styles.guestName} translate="no" data-notranslate>
              {guest.surname} {guest.givenName}
            </span>
            <T id={codeKey(docTypeKeys, guest.docType, 'DOC_TYPE_UNKNOWN')} className={styles.guestDocType} />
            <div className={styles.guestMeta}>
              <T id="LABEL_NATIONALITY" />
              <span translate="no" data-notranslate>{guest.nationality}</span>
              <T id="LABEL_DOC_NO" />
              <span translate="no" data-notranslate>{guest.docNoMask}</span>
            </div>
          </div>
        ))}
      </section>

      <section className={styles.card}>
        <T id="PRICE_TITLE" className={styles.cardTitle} />
        <PriceBreakdown
          currency={order.amounts.total.currency}
          total={order.amounts.total}
          lines={order.amounts.items.map((item, index) => ({
            key: `${item.itemType}-${index}`,
            labelKey: codeKey(descriptionKeys, item.descriptionCode, 'DESC_UNKNOWN'),
            money: item,
          }))}
        />
        <AmountLine labelKey="LABEL_DISPLAY_AMOUNT" money={order.amounts.display} />
        {order.amounts.display.rate !== undefined && (
          <div className={styles.kv}>
            <T id="LABEL_RATE" className={styles.metaLabel} />
            <span translate="no" data-notranslate>{order.amounts.display.rate}</span>
          </div>
        )}
        {order.amounts.display.lockedAt && (
          <div className={styles.kv}>
            <T id="LABEL_RATE_LOCKED_AT" className={styles.metaLabel} />
            <span className={styles.mono} translate="no" data-notranslate>
              {formatStamp(order.amounts.display.lockedAt, tz)}
            </span>
          </div>
        )}
      </section>

      <CancelPolicy policy={order.cancelPolicy} hotelTz={hotelTz} displayTz={tz} />

      <section className={styles.card}>
        <T id="LABEL_TIMELINE" className={styles.cardTitle} />
        <ol className={styles.timeline}>
          {order.timeline.map((event, index) => (
            <li key={`${event.eventCode}-${index}`}>
              <span className={styles.dot} aria-hidden="true" />
              <div>
                <T id={codeKey(eventKeys, event.eventCode, 'EVENT_UNKNOWN')} className={styles.eventTitle} />
                <span className={styles.eventTime} translate="no" data-notranslate>
                  {dualStamp(event.at, hotelTz, tz)}
                </span>
              </div>
            </li>
          ))}
        </ol>
      </section>

      {order.serviceLanguage && (
        <section className={styles.card}>
          <T id="LABEL_SERVICE_LANGUAGE" className={styles.cardTitle} />
          <div className={styles.kv}>
            <span translate="no" data-notranslate>{order.serviceLanguage.languages.join(' / ')}</span>
          </div>
          {order.serviceLanguage.hoursCode && (
            <div className={styles.kv}>
              <T id="LABEL_SERVICE_HOURS" className={styles.metaLabel} />
              <T id={codeKey(serviceHoursKeys, order.serviceLanguage.hoursCode, 'SERVICE_HOURS_UNKNOWN')} />
            </div>
          )}
        </section>
      )}

      <section className={styles.card}>
        <T id="LABEL_TERMS_SNAPSHOT" className={styles.cardTitle} />
        <div className={styles.kv}>
          <T id="LABEL_TERMS_VERSION" className={styles.metaLabel} />
          <span translate="no" data-notranslate>{order.termsSnapshot.version}</span>
        </div>
        <div className={styles.kv}>
          <T id="LABEL_TERMS_LANG" className={styles.metaLabel} />
          <span translate="no" data-notranslate>{order.termsSnapshot.acceptedLang}</span>
        </div>
      </section>

      {order.refund && (
        <section className={styles.card}>
          <T id="LABEL_REFUND_PROGRESS" className={styles.cardTitle} />
          <div className={styles.kv}>
            <T id="LABEL_REFUND_STATUS" className={styles.metaLabel} />
            <T id={codeKey(refundStatusKeys, order.refund.refundStatus, 'REFUND_STATUS_UNKNOWN')} />
          </div>
          <div className={styles.kv}>
            <T id="LABEL_REFUND_NO" className={styles.metaLabel} />
            <span className={styles.mono} translate="no" data-notranslate>{order.refund.refundNo}</span>
          </div>
          <AmountLine labelKey="LABEL_REFUND_CNY" money={order.refund.refundCny} />
          <AmountLine labelKey="LABEL_REFUND_DISPLAY" money={order.refund.refundDisplay} />
        </section>
      )}

      {order.refundUnavailable && (
        <div className="notice-banner"><T id="REFUND_UNAVAILABLE_HINT" /></div>
      )}

      <div className="sticky-action">
        {actionsFor(order.orderStatus).includes('refresh') && (
          <Button variant="secondary" onClick={() => query.refetch()}>
            <T id="BTN_REFRESH" />
          </Button>
        )}
        {can(order.orderStatus, 'cancel') && (
          <Button onClick={() => navigateWithQuery('/orders/cancel', { orderId })}>
            <T id="BTN_CANCEL_ORDER" />
          </Button>
        )}
      </div>
    </main>
  )
}
