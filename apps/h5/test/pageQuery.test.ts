import { describe, expect, it } from 'vitest'
import { parsePageQuery, stringifyPageQuery } from '../src/pageQuery'

describe('页面参数（qs）', () => {
  it('解析 ? 后参数，重复键取最后一个', () => {
    expect(parsePageQuery('?hotelId=882&orderId=10&orderId=11')).toEqual({
      hotelId: '882', orderId: '11',
    })
  })

  it('解析跳过空值，非法编码不抛错', () => {
    expect(parsePageQuery('?a=&b=%ZZ&c=%E4%B8%AD')).toEqual({ b: '%ZZ', c: '中' })
  })

  it('拼装 encode、跳过空值与 undefined，空参数不产生裸问号', () => {
    expect(stringifyPageQuery({
      hotelId: '', room: undefined, page: null, count: 0, currency: '中 文',
    })).toBe('?count=0&currency=%E4%B8%AD%20%E6%96%87')
    expect(stringifyPageQuery({})).toBe('')
  })

  it('解析与拼装可逆', () => {
    const params = { orderId: '10', lang: 'en-US', tz: 'America/New_York' }
    expect(parsePageQuery(stringifyPageQuery(params))).toEqual(params)
  })
})
