import { T } from '../i18n/translateAdapter'
import type { TranslationKey } from '../i18n/zh-CN'
import styles from './DateTimeDual.module.css'

export function parts(at: number, tz: string): { date: string; time: string } {
  const formatter = new Intl.DateTimeFormat('zh-CN', {
    timeZone: tz,
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', hour12: false,
  })
  const values: Record<string, string> = {}
  for (const part of formatter.formatToParts(at)) {
    if (part.type !== 'literal') values[part.type] = part.value
  }
  return {
    date: `${values.year}-${values.month}-${values.day}`,
    time: `${values.hour}:${values.minute}`,
  }
}

function zoneOffset(at: number, tz: string): string {
  const formatter = new Intl.DateTimeFormat('en-US', { timeZone: tz, timeZoneName: 'shortOffset' })
  return formatter.formatToParts(at).find((part) => part.type === 'timeZoneName')?.value ?? tz
}

export function DateTimeDual({ at, hotelTz, displayTz, labelKey }: {
  at: number
  hotelTz: string
  displayTz: string
  labelKey: TranslationKey
}) {
  const hotel = parts(at, hotelTz)
  const display = parts(at, displayTz)
  // 展示时区与酒店时区一致时只显示一行，避免同一时间重复两遍。
  const sameZone = hotelTz === displayTz && hotel.date === display.date && hotel.time === display.time
  return (
    <div className={styles.wrap}>
      <T id={labelKey} className={styles.label} />
      <div className={styles.row}>
        <span className={styles.tag}><T id="LABEL_HOTEL_LOCAL_TIME" params={{ tz: zoneOffset(at, hotelTz) }} /></span>
        <span className={styles.numbers} translate="no" data-notranslate>{hotel.date} {hotel.time}</span>
      </div>
      {!sameZone && (
        <div className={styles.row}>
          <span className={styles.tag}><T id="LABEL_MY_TIMEZONE" params={{ tz: displayTz }} /></span>
          <span className={styles.numbers} translate="no" data-notranslate>{display.date} {display.time}</span>
        </div>
      )}
    </div>
  )
}
