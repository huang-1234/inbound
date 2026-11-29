import dayjs from 'dayjs'
import utc from 'dayjs/plugin/utc'
import timezone from 'dayjs/plugin/timezone'
import customParseFormat from 'dayjs/plugin/customParseFormat'
import 'dayjs/locale/zh-cn'
import 'dayjs/locale/en'

dayjs.extend(utc)
dayjs.extend(timezone)
dayjs.extend(customParseFormat)
dayjs.locale('zh-cn')

// 纯日期统一用 YYYY-MM-DD 字符串，比较按 'day' 粒度。
export type PlainDate = string

const PLAIN_DATE = 'YYYY-MM-DD'

function parsePlainDate(value: PlainDate) {
  return dayjs(value, PLAIN_DATE, true)
}

export function parts(at: number, tz: string): { date: string; time: string } {
  const local = dayjs(at).tz(tz)
  return { date: local.format(PLAIN_DATE), time: local.format('HH:mm') }
}

/** 详情页搜索栏等紧凑展示用：中文「12月10日」/ 其他语言「Dec 10」（按展示时区）。 */
export function shortDate(at: number, tz: string, lang = 'zh-CN'): string {
  const local = dayjs(at).tz(tz)
  if (lang.toLowerCase().startsWith('zh')) return local.format('M月D日')
  return local.locale('en').format('MMM D')
}

// 与 Intl timeZoneName: 'shortOffset' 一致：GMT+8 / GMT-4 / GMT+5:30
export function zoneOffset(at: number, tz: string): string {
  const offset = dayjs(at).tz(tz).utcOffset()
  const absolute = Math.abs(offset)
  const hours = Math.floor(absolute / 60)
  const minutes = absolute % 60
  const tail = minutes ? `:${String(minutes).padStart(2, '0')}` : ''
  return `GMT${offset < 0 ? '-' : '+'}${hours}${tail}`
}

export function formatStamp(at: number, tz: string): string {
  const value = parts(at, tz)
  return `${value.date} ${value.time}`
}

export function isSamePlainDate(a: PlainDate, b: PlainDate): boolean {
  return parsePlainDate(a).isSame(parsePlainDate(b), 'day')
}

export function isBeforePlainDate(a: PlainDate, b: PlainDate): boolean {
  return parsePlainDate(a).isBefore(parsePlainDate(b), 'day')
}

export function addPlainDays(value: PlainDate, days: number): PlainDate {
  return parsePlainDate(value).add(days, 'day').format(PLAIN_DATE)
}
