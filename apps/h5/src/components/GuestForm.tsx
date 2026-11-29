import { T } from '../i18n/translateAdapter'
import { codeText, docTypeKeys, type DocTypeCode } from '../i18n/codeMap'
import type { InterpolationParams, TranslationKey } from '../i18n/zh-CN'
import type { GuestInput } from '../api/types'
import { Button } from '../ui/Button/Button'
import { Input } from '../ui/Input/Input'
import { SelectField } from '../ui/Select/Select'
import styles from './GuestForm.module.css'

export interface FieldIssue {
  key: TranslationKey
  params?: InterpolationParams
}

export type GuestErrors = Record<string, FieldIssue>

const COUNTRIES = ['CN', 'US', 'GB', 'HK', 'MO', 'TW', 'SG', 'JP', 'DE', 'FR', 'AU', 'CA']
const COUNTRY_OPTIONS = COUNTRIES.map((country) => ({ value: country, label: country }))
const MAX_GUESTS = 20

function dateValue(at: number): string {
  return at ? new Date(at).toISOString().slice(0, 10) : ''
}

export function GuestForm({ guests, allowedDocTypes, errors, onGuestsChange }: {
  guests: GuestInput[]
  allowedDocTypes: DocTypeCode[]
  errors: GuestErrors
  onGuestsChange: (guests: GuestInput[]) => void
}) {
  const patch = (index: number, change: Partial<GuestInput>) => {
    onGuestsChange(guests.map((guest, current) => (current === index ? { ...guest, ...change } : guest)))
  }
  const docTypeOptions = allowedDocTypes.map((type) => ({
    value: type,
    label: codeText(docTypeKeys, type, 'DOC_TYPE_UNKNOWN'),
  }))

  return (
    <section className="card">
      <T id="GUEST_TITLE" className="card-title" />
      {guests.map((guest, index) => {
        const errorId = (field: string) => `guest-${index}-${field}-error`
        const issue = (field: string) => errors[`guest-${index}.${field}`]
        const fieldError = (field: string) => {
          const found = issue(field)
          return found ? <T id={found.key} params={found.params} className={styles.error} /> : null
        }
        const describedBy = (field: string) => (issue(field) ? errorId(field) : undefined)
        return (
          <div className={styles.guest} key={`guest-${index}`}>
            <T id="LABEL_GUEST_INDEX" params={{ index: index + 1 }} className={styles.guestTitle} />
            <label className={styles.field}>
              <T id="LABEL_GIVEN_NAME" />
              <Input
                className="notranslate"
                translate="no"
                autoCapitalize="off"
                autoCorrect="off"
                spellCheck={false}
                value={guest.givenName}
                aria-describedby={describedBy('givenName')}
                onChange={(event) => patch(index, { givenName: event.target.value })}
              />
              <span id={errorId('givenName')}>{fieldError('givenName')}</span>
            </label>
            <label className={styles.field}>
              <T id="LABEL_SURNAME" />
              <Input
                className="notranslate"
                translate="no"
                autoCapitalize="off"
                autoCorrect="off"
                spellCheck={false}
                value={guest.surname}
                aria-describedby={describedBy('surname')}
                onChange={(event) => patch(index, { surname: event.target.value })}
              />
              <span id={errorId('surname')}>{fieldError('surname')}</span>
            </label>
            <div className={styles.field}>
              <SelectField
                label={<T id="LABEL_DOC_TYPE" />}
                value={guest.docType}
                onValueChange={(next) => patch(index, { docType: next as DocTypeCode })}
                options={docTypeOptions}
              />
            </div>
            <label className={styles.field}>
              <T id="LABEL_DOC_NO" />
              <Input
                className="notranslate"
                translate="no"
                autoCapitalize="off"
                autoCorrect="off"
                spellCheck={false}
                value={guest.docNo}
                aria-describedby={describedBy('docNo')}
                onChange={(event) => patch(index, { docNo: event.target.value })}
              />
              <span id={errorId('docNo')}>{fieldError('docNo')}</span>
            </label>
            <label className={styles.field}>
              <T id="LABEL_DOC_EXPIRE" />
              <Input
                type="date"
                className="notranslate"
                translate="no"
                value={dateValue(guest.docExpireAt)}
                aria-describedby={describedBy('docExpireAt')}
                onChange={(event) => patch(index, { docExpireAt: Date.parse(event.target.value) })}
              />
              <span id={errorId('docExpireAt')}>{fieldError('docExpireAt')}</span>
            </label>
            <div className={styles.field}>
              <SelectField
                label={<T id="LABEL_NATIONALITY" />}
                value={guest.nationality}
                onValueChange={(next) => patch(index, { nationality: next })}
                options={COUNTRY_OPTIONS}
              />
            </div>
            <div className={styles.field}>
              <SelectField
                label={<T id="LABEL_ISSUING_COUNTRY" />}
                value={guest.issuingCountry}
                onValueChange={(next) => patch(index, { issuingCountry: next })}
                options={COUNTRY_OPTIONS}
              />
            </div>
            {guests.length > 1 && (
              <Button
                variant="secondary"
                onClick={() => onGuestsChange(guests.filter((_, current) => current !== index))}
              >
                <T id="BTN_REMOVE_GUEST" />
              </Button>
            )}
          </div>
        )
      })}
      <Button
        variant="secondary"
        disabled={guests.length >= MAX_GUESTS}
        onClick={() => onGuestsChange([...guests, {
          givenName: '', surname: '', docType: allowedDocTypes[0] ?? 'PASSPORT', docNo: '',
          nationality: 'CN', issuingCountry: 'CN', docExpireAt: 0, isPrimary: false,
        }])}
      >
        <T id="BTN_ADD_GUEST" />
      </Button>
      <T id="VALID_GUEST_COUNT" params={{ max: MAX_GUESTS }} className={styles.hint} />
    </section>
  )
}
