import { useCallback, useMemo } from 'react'
import { useLocation, useNavigate, type NavigateOptions } from 'react-router-dom'
import qs from 'qs'

export type PageParams = Record<string, string | number | undefined | null>
export type PageQuery = Record<string, string>

function decode(value: string): string {
  try {
    return decodeURIComponent(value.replace(/\+/g, ' '))
  } catch {
    return value
  }
}

// 页面参数统一从 URL 的 ? 后读取；重复键取最后一个，等价于去重。
export function parsePageQuery(search: string): PageQuery {
  const parsed = qs.parse(search.startsWith('?') ? search.slice(1) : search, {
    decoder: (value) => decode(value),
    depth: 1,
  })
  const result: PageQuery = {}
  for (const [key, value] of Object.entries(parsed)) {
    const normalized = Array.isArray(value) ? value[value.length - 1] : value
    if (typeof normalized === 'string' && normalized !== '') result[key] = normalized
  }
  return result
}

// 拼装自动 encode、跳过空值与 undefined、同键去重（对象天然单键）。
export function stringifyPageQuery(params: PageParams): string {
  const clean: Record<string, string> = {}
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue
    clean[key] = String(value)
  }
  return qs.stringify(clean, { addQueryPrefix: true, arrayFormat: 'repeat' })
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
