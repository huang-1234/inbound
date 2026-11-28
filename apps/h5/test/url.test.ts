import { describe, expect, it } from 'vitest'
import { appendQuery, parseQuery } from '../src/api/url'

describe('统一拼参与解析', () => {
  it('解析按首个 = 切分', () => {
    expect(parseQuery('?a=1&b=2=3')).toEqual({ a: '1', b: '2=3' })
  })

  it('解析支持 #/route?x=1 与非法编码', () => {
    expect(parseQuery('#/route?x=1')).toEqual({ x: '1' })
    expect(parseQuery('a=%ZZ')).toEqual({ a: '%ZZ' })
    expect(parseQuery('a=%E4%B8%AD')).toEqual({ a: '中' })
  })

  it('拼接自动 encode、跳过空值、同键去重', () => {
    expect(appendQuery('/x', { a: '', b: undefined, c: 0, d: '中 文' })).toBe('/x?c=0&d=%E4%B8%AD%20%E6%96%87')
    expect(appendQuery('/x?a=1', { a: '2' })).toBe('/x?a=2')
    expect(appendQuery('/x', {})).toBe('/x')
  })

  it('hash 保留在 query 之后；hash 路由下 query 拼在 hash 内', () => {
    expect(appendQuery('/x#frag', { a: 1 })).toBe('/x?a=1#frag')
    expect(appendQuery('/base#/route', { a: 1 })).toBe('/base#/route?a=1')
  })
})
