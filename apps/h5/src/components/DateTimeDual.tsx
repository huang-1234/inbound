import { T } from '../i18n/translateAdapter'
import type { TranslationKey } from '../i18n/zh-CN'
import { parts, zoneOffset } from '../lib/date'
import styles from './DateTimeDual.module.css'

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
