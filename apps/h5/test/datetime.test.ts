import { describe, expect, it } from 'vitest'
import { parts } from '../src/components/DateTimeDual'

describe('DateTimeDual 时区与 DST', () => {
  it('绝对时间戳按 IANA 时区转换，DST 切换日不差一小时', () => {
    const before = parts(Date.parse('2026-03-08T06:00:00Z'), 'America/New_York')
    const after = parts(Date.parse('2026-03-08T08:00:00Z'), 'America/New_York')
    expect(before).toEqual({ date: '2026-03-08', time: '01:00' })
    expect(after).toEqual({ date: '2026-03-08', time: '04:00' })
  })

  it('酒店本地时间与用户时区分别展示', () => {
    const at = Date.parse('2026-11-27T04:00:00Z')
    expect(parts(at, 'Asia/Shanghai').date).toBe('2026-11-27')
    expect(parts(at, 'America/Los_Angeles').date).toBe('2026-11-26')
  })
})
