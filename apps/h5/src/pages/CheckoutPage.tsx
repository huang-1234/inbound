import { useEffect, useMemo, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { T, CriticalText } from '../i18n/translateAdapter'
import { usePageQuery } from '../pageQuery'
import { codeKey, descriptionKeys } from '../i18n/codeMap'
import { APP_VERSION, ApiError, MIN_CLIENT_VERSION, compareVersion, newIdempotencyKey } from '../api/client'
import { createOrder, createQuote } from '../api/orders'
import { useDisplay } from '../api/display'
import { ErrorBanner, errorBanner, type Banner } from '../components/ErrorBanner'
import { AmountLine } from '../components/AmountLine'
import { CancelPolicy } from '../components/CancelPolicy'
import { GuestForm, type GuestErrors } from '../components/GuestForm'
import { TermsBlock } from '../components/TermsBlock'
import { track } from '../telemetry/events'
import type { GuestInput, QuoteRequest } from '../api/types'
import { Button } from '../ui/Button/Button'
import { Input } from '../ui/Input/Input'
import styles from './CheckoutPage.module.css'

function parseAt(value: string | null): number {
  if (!value) return 0
  const numeric = Number(value)
  return Number.isFinite(numeric) && numeric > 0 ? numeric : Date.parse(value)
}

export function CheckoutPage() {
  const { query, navigateWithQuery } = usePageQuery()
  const queryClient = useQueryClient()
  const { lang, tz } = useDisplay()

  const quoteInput = useMemo<QuoteRequest>(() => ({
    hotelId: query.hotelId ?? '',
    roomTypeId: query.roomTypeId ?? '',
    checkInAt: parseAt(query.checkInAt),
    checkOutAt: parseAt(query.checkOutAt),
    guestCount: Math.max(1, Number(query.guestCount ?? 1) || 1),
    displayCurrency: query.displayCurrency ?? 'USD',
  }), [query])

  const canQuote = Boolean(quoteInput.hotelId && quoteInput.roomTypeId && quoteInput.checkInAt && quoteInput.checkOutAt)
  const quoteQuery = useQuery({
    queryKey: ['quote', quoteInput],
    enabled: canQuote,
    queryFn: ({ signal }) => createQuote(quoteInput, signal),
    // 报价本身有有效期（quoteExpireAt 通常十几分钟），1 分钟内同参数复用缓存即可。
    // 不加 staleTime 时，每次重新挂载（切走再回来、dev 下 StrictMode 重跑）都会重新询价，
    // 白白消耗服务端每用户每分钟的询价配额，很容易撞 429。
    staleTime: 60_000,
  })
  const quote = quoteQuery.data

  const [entry, setEntry] = useState({
    hotelId: '', roomTypeId: '', checkIn: '', checkOut: '', guestCount: '2', displayCurrency: 'USD',
  })
  const [contact, setContact] = useState({ email: '', phoneIntl: '' })
  const [guests, setGuests] = useState<GuestInput[]>([])
  const [errors, setErrors] = useState<GuestErrors>({})
  const [accepted, setAccepted] = useState(false)
  const [banner, setBanner] = useState<Banner | null>(null)
  const [submitting, setSubmitting] = useState(false)
  const keyRef = useRef<string | null>(null)

  useEffect(() => {
    if (!quote) return
    setGuests((previous) => previous.length ? previous : Array.from({ length: quoteInput.guestCount }, (_, index) => ({
      givenName: '', surname: '', docType: quote.hotel.allowedDocTypes?.[0] ?? 'PASSPORT',
      docNo: '', nationality: '', issuingCountry: '', docExpireAt: 0, isPrimary: index === 0,
    })))
  }, [quote, quoteInput.guestCount])

  useEffect(() => {
    keyRef.current = null
    setAccepted(false)
  }, [quote?.terms.version])

  const markDirty = () => { keyRef.current = null }

  const validate = (): GuestErrors => {
    const found: GuestErrors = {}
    if (!contact.email) found['contact.email'] = { key: 'VALID_REQUIRED', params: { field: 'email' } }
    else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(contact.email)) found['contact.email'] = { key: 'VALID_EMAIL' }
    if (!contact.phoneIntl) found['contact.phone'] = { key: 'VALID_REQUIRED', params: { field: 'phoneIntl' } }
    for (const [index, guest] of guests.entries()) {
      if (!guest.givenName) found[`guest-${index}.givenName`] = { key: 'VALID_REQUIRED', params: { field: 'givenName' } }
      if (!guest.surname) found[`guest-${index}.surname`] = { key: 'VALID_REQUIRED', params: { field: 'surname' } }
      if (!guest.docNo) found[`guest-${index}.docNo`] = { key: 'VALID_REQUIRED', params: { field: 'docNo' } }
      if (!guest.docExpireAt || guest.docExpireAt <= quoteInput.checkInAt) {
        found[`guest-${index}.docExpireAt`] = { key: 'VALID_DOC_EXPIRE' }
      }
    }
    return found
  }

  const handleError = async (error: ApiError) => {
    track('order_submit_code', { code: error.code })
    if (error.code === 'QUOTE_EXPIRED') {
      setBanner({ key: 'ERROR_QUOTE_EXPIRED' })
      await quoteQuery.refetch()
      return
    }
    if (error.code === 'PRICE_CHANGED') {
      setBanner(errorBanner(error))
      await quoteQuery.refetch()
      return
    }
    if (error.code === 'TERMS_VERSION_EXPIRED') {
      await queryClient.invalidateQueries({ queryKey: ['terms'] })
      setAccepted(false)
      setBanner(errorBanner(error))
      return
    }
    if (error.code === 'GUEST_DOC_INVALID') {
      const field = String(error.params.field ?? 'docNo')
      const index = Number(error.params.guestIndex ?? 0)
      setErrors({ [`guest-${index}.${field}`]: { key: 'ERROR_GUEST_DOC_INVALID', params: { field, guestIndex: index + 1 } } })
      return
    }
    setBanner(errorBanner(error))
  }

  const submit = async (confirmOnly = false) => {
    if (!quote) return
    if (compareVersion(APP_VERSION, MIN_CLIENT_VERSION) < 0) {
      setBanner({ key: 'VALID_LOWER_VERSION' })
      return
    }
    if (!confirmOnly) {
      const found = validate()
      setErrors(found)
      if (Object.keys(found).length > 0) return
      if (!accepted) {
        setBanner({ key: 'VALID_TERMS_REQUIRED' })
        return
      }
    }
    if (!keyRef.current) {
      if (confirmOnly) return
      keyRef.current = newIdempotencyKey()
    } else {
      track('idempotency_key_reuse_count', { action: 'submit' })
    }
    const key = keyRef.current
    setBanner(null)
    setSubmitting(true)
    try {
      const created = await createOrder({
        quoteId: quote.quoteId,
        displayCurrency: quoteInput.displayCurrency,
        guests,
        contact,
        termsAccepted: { version: quote.terms.version, lang: quote.terms.recommendedLang ?? lang },
      }, key)
      keyRef.current = null
      navigateWithQuery('/orders', { orderId: created.orderId })
    } catch (cause) {
      await handleError(cause as ApiError)
    } finally {
      setSubmitting(false)
    }
  }

  if (!canQuote) {
    return (
      <main>
        <T id="CHECKOUT_TITLE" className="card-title" />
        <section className="card">
          <label className={styles.field}>
            <T id="LABEL_QUOTE_HOTEL_ID" />
            <Input value={entry.hotelId} onChange={(event) => setEntry({ ...entry, hotelId: event.target.value })} />
          </label>
          <label className={styles.field}>
            <T id="LABEL_QUOTE_ROOM_TYPE_ID" />
            <Input value={entry.roomTypeId} onChange={(event) => setEntry({ ...entry, roomTypeId: event.target.value })} />
          </label>
          <label className={styles.field}>
            <T id="LABEL_QUOTE_CHECK_IN" />
            <Input type="date" value={entry.checkIn} onChange={(event) => setEntry({ ...entry, checkIn: event.target.value })} />
          </label>
          <label className={styles.field}>
            <T id="LABEL_QUOTE_CHECK_OUT" />
            <Input type="date" value={entry.checkOut} onChange={(event) => setEntry({ ...entry, checkOut: event.target.value })} />
          </label>
          <label className={styles.field}>
            <T id="LABEL_QUOTE_GUEST_COUNT" />
            <Input type="number" value={entry.guestCount} onChange={(event) => setEntry({ ...entry, guestCount: event.target.value })} />
          </label>
          <label className={styles.field}>
            <T id="LABEL_QUOTE_CURRENCY" />
            <Input value={entry.displayCurrency} onChange={(event) => setEntry({ ...entry, displayCurrency: event.target.value })} />
          </label>
          <Button onClick={() => navigateWithQuery('/checkout', {
            hotelId: entry.hotelId, roomTypeId: entry.roomTypeId,
            checkInAt: String(Date.parse(entry.checkIn)), checkOutAt: String(Date.parse(entry.checkOut)),
            guestCount: entry.guestCount, displayCurrency: entry.displayCurrency,
          })}>
            <T id="BTN_GO_QUOTE" />
          </Button>
        </section>
      </main>
    )
  }

  if (quoteQuery.isPending) {
    return <main><div className="skeleton-block" /><div className="skeleton-block" /><div className="skeleton-block" /></main>
  }
  if (quoteQuery.error) {
    return (
      <main>
        <ErrorBanner value={errorBanner(quoteQuery.error as ApiError)} />
        <Button variant="secondary" onClick={() => { void quoteQuery.refetch() }}><T id="BTN_GO_QUOTE" /></Button>
      </main>
    )
  }
  if (!quote) return null

  const display = quote.amounts.display
  const hotelTz = quote.hotel.timezone ?? 'Asia/Shanghai'
  const retryable = banner?.key === 'ERROR_DOWNSTREAM_UNAVAILABLE'
    || banner?.key === 'ERROR_REQUEST_TIMEOUT'
    || banner?.key === 'ERROR_FX_RATE_UNAVAILABLE'
    || banner?.key === 'ERROR_NETWORK'

  return (
    <main>
      <T id="CHECKOUT_TITLE" className="card-title" />
      <ErrorBanner value={banner} />
      <section className="card">
        <span className={styles.hotelName} translate="no" data-notranslate>{quote.hotel.nameOriginal}</span>
        {quote.hotel.nameEn && (
          <span className={styles.hotelEn}>
            <T id="HOTEL_NAME_EN" /> <span translate="no" data-notranslate>{quote.hotel.nameEn}</span>
          </span>
        )}
        {quote.hotel.addressOriginal && (
          <span className={styles.hotelEn}>
            <T id="HOTEL_ADDRESS" /> <span translate="no" data-notranslate>{quote.hotel.addressOriginal}</span>
          </span>
        )}
      </section>

      <section className="card">
        <T id="CONTACT_TITLE" className="card-title" />
        <label className={styles.field}>
          <T id="LABEL_CONTACT_EMAIL" />
          <Input
            type="email"
            value={contact.email}
            aria-describedby={errors['contact.email'] ? 'contact-email-error' : undefined}
            onChange={(event) => { markDirty(); setContact({ ...contact, email: event.target.value }) }}
          />
          <span id="contact-email-error">
            {errors['contact.email'] && <T id={errors['contact.email'].key} params={errors['contact.email'].params} className={styles.error} />}
          </span>
        </label>
        <label className={styles.field}>
          <T id="LABEL_CONTACT_PHONE" />
          <Input
            className="notranslate"
            translate="no"
            value={contact.phoneIntl}
            aria-describedby={errors['contact.phone'] ? 'contact-phone-error' : undefined}
            onChange={(event) => { markDirty(); setContact({ ...contact, phoneIntl: event.target.value }) }}
          />
          <span id="contact-phone-error">
            {errors['contact.phone'] && <T id={errors['contact.phone'].key} params={errors['contact.phone'].params} className={styles.error} />}
          </span>
        </label>
      </section>

      <GuestForm
        guests={guests}
        allowedDocTypes={quote.hotel.allowedDocTypes ?? ['PASSPORT']}
        errors={errors}
        onGuestsChange={(next) => { markDirty(); setGuests(next) }}
      />

      <section className="card">
        <T id="PRICE_TITLE" className="card-title" />
        <AmountLine labelKey="LABEL_TOTAL" money={quote.amounts.total} />
        <AmountLine labelKey="LABEL_DISPLAY_AMOUNT" money={display} />
        <T id="LABEL_RATE_LOCKED_AT" className={styles.metaLabel} />
        <span translate="no" data-notranslate className={styles.metaValue}>
          {display.lockedAt ? new Date(display.lockedAt).toISOString() : '-'}
        </span>
        {quote.amounts.items.map((item, index) => (
          <AmountLine
            key={`${item.itemType}-${index}`}
            labelKey="LABEL_AMOUNT_ITEM"
            labelParams={{ desc: codeKey(descriptionKeys, item.descriptionCode, 'DESC_UNKNOWN') }}
            money={item}
          />
        ))}
      </section>

      <CancelPolicy policy={quote.cancelPolicy} hotelTz={hotelTz} displayTz={tz} />
      <TermsBlock scene={quote.terms.scene} lang={quote.terms.recommendedLang ?? lang} version={quote.terms.version} />

      <label className={styles.termsCheck}>
        <input type="checkbox" checked={accepted} onChange={(event) => { markDirty(); setAccepted(event.target.checked) }} />
        <T id="TERMS_CONFIRM_HINT" params={{ version: quote.terms.version, lang: quote.terms.recommendedLang ?? lang }} />
      </label>

      <div className="sticky-action">
        <Button disabled={submitting} onClick={() => void submit(false)}>
          {submitting
            ? <T id="BTN_SUBMITTING" />
            : retryable ? <T id="BTN_RETRY" /> : <CriticalText id="BTN_SUBMIT_ORDER" />}
        </Button>
        {keyRef.current && (
          <Button variant="secondary" disabled={submitting} onClick={() => void submit(true)}>
            <T id="BTN_CONFIRM_RESULT" />
          </Button>
        )}
      </div>
    </main>
  )
}
