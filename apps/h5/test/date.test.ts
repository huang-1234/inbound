import { describe, expect, it } from 'vitest'
import {
  addPlainDays, formatStamp, isBeforePlainDate, isSamePlainDate, parts, zoneOffset,
} from '../src/lib/date'

describe('时间入口（dayjs + IANA 时区）', () => {
  it('春季 DST 切换前按时区偏移展示', () => {
    expect(parts(Date.parse('2026-03-08T06:00:00Z'), 'America/New_York')).toEqual({
      date: '2026-03-08', time: '01:00',
    })
  })

  it('春季 DST 切换后自动跳到 EDT，不差一小时', () => {
    expect(parts(Date.parse('2026-03-08T08:00:00Z'), 'America/New_York')).toEqual({
      date: '2026-03-08', time: '04:00',
    })
  })

  it('展示时区与酒店时区分别输出日期时间', () => {
    const at = Date.parse('2026-11-27T04:00:00Z')
    expect(formatStamp(at, 'Asia/Shanghai')).toBe('2026-11-27 12:00')
    expect(formatStamp(at, 'America/Los_Angeles')).toBe('2026-11-26 20:00')
  })

  it('时区偏移按伦敦/纽约冬令时输出 GMT 偏移', () => {
    const at = Date.parse('2026-01-15T12:00:00Z')
    expect(zoneOffset(at, 'Asia/Shanghai')).toBe('GMT+8')
    expect(zoneOffset(at, 'America/New_York')).toBe('GMT-5')
    expect(zoneOffset(at, 'Asia/Kolkata')).toBe('GMT+5:30')
  })
})

describe('纯日期（YYYY-MM-DD）', () => {
  it('addPlainDays 跨月进位', () => {
    expect(addPlainDays('2026-01-31', 1)).toBe('2026-02-01')
    expect(addPlainDays('2026-03-01', -1)).toBe('2026-02-28')
  })

  it('addPlainDays 跨日按自然日推进', () => {
    expect(addPlainDays('2026-03-07', 1)).toBe('2026-03-08')
  })

  it('isSamePlainDate 只比较到日粒度', () => {
    expect(isSamePlainDate('2026-11-27', '2026-11-27')).toBe(true)
    expect(isSamePlainDate('2026-11-27', '2026-11-28')).toBe(false)
  })

  it('isBeforePlainDate 相邻日与跨月边界', () => {
    expect(isBeforePlainDate('2026-11-27', '2026-11-28')).toBe(true)
    expect(isBeforePlainDate('2026-11-28', '2026-11-27')).toBe(false)
    expect(isBeforePlainDate('2026-11-30', '2026-12-01')).toBe(true)
    expect(isBeforePlainDate('2026-12-01', '2026-12-01')).toBe(false)
  })
})
