import { useCallback, useMemo } from 'react'
import { useLocation, useNavigate, type NavigateOptions } from 'react-router-dom'

export type PageParams = Record<string, string | number | undefined | null>
export type PageQuery = Record<string, string>

// 页面参数统一从 URL 的 ? 后读取；重复键取最后一个，等价于去重。
// 只用 URLSearchParams（浏览器原生），不引 qs：本项目参数全是扁平字符串，
// 没有嵌套与数组场景，qs 的 17.8KB gzip 不划算（FE-L1-25 首屏预算）。
export function parsePageQuery(search: string): PageQuery {
  const params = new URLSearchParams(search.startsWith('?') ? search.slice(1) : search)
  const result: PageQuery = {}
  // 重复键取最后一个：URLSearchParams 按出现顺序返回，逆序遍历即可先命中最后一个值。
  for (const [key, value] of [...params.entries()].reverse()) {
    if (result[key] !== undefined) continue
    if (value !== '') result[key] = value
  }
  return result
}

// 拼装自动 encode、跳过空值与 undefined、同键去重（对象天然单键）。
export function stringifyPageQuery(params: PageParams): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    // 0 是合法值（如 count=0），只有 undefined/null/空串才跳过。
    if (value === undefined || value === null || value === '') continue
    search.set(key, String(value))
  }
  // 空参数不产生裸问号；URLSearchParams 用 + 表示空格，改回 %20 与 qs 保持一致。
  const query = search.toString()
  return query ? `?${query.replace(/\+/g, '%20')}` : ''
}

export function usePageQuery() {
  const location = useLocation()
  const navigate = useNavigate()
  const query = useMemo(() => parsePageQuery(location.search), [location.search])

  const buildUrl = useCallback((pathname: string, params: PageParams = {}, hash = '') =>
    `${pathname}${stringifyPageQuery(params)}${hash}`, [])

  const navigateWithQuery = useCallback((pathname: string, params: PageParams = {}, options?: NavigateOptions) =>
    navigate(buildUrl(pathname, params), options), [navigate, buildUrl])

  return { query, buildUrl, navigateWithQuery }
}
