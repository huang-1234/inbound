import { useInfiniteQuery } from '@tanstack/react-query'
import { request } from './client'
import type { HotelList } from './types'

/**
 * 列表查询条件。全部可选，空数组 / undefined 表示不限。
 *
 * 约定：价格与评分只传服务端下发的 `optionCode`，前端不得自造区间阈值，
 * 否则改档位要同时改两端，必然漂移。
 */
export interface HotelListFilters {
  zone?: string[]
  star?: number[]
  price?: string | null
  score?: string | null
  keyword?: string | null
  sort?: string
}

/** 单页条数：与后端 DEFAULT_LIMIT 对齐，首屏 10 条，触底再取 10 条。 */
export const HOTELS_PAGE_SIZE = 10

/** 多选以逗号拼接：Spring 的 List 绑定默认按逗号拆分，避免依赖「重复 query key」的行为差异。 */
function listParam(values?: (string | number)[]): string | undefined {
  if (!values || values.length === 0) return undefined
  return values.join(',')
}

// 酒店列表属于字典类数据：筛选变化才重新请求，5 分钟内复用缓存，切页不重复。
export function hotelsQuery(checkInAt: number, checkOutAt: number, filters: HotelListFilters = {}) {
  return {
    queryKey: ['hotels', checkInAt, checkOutAt, filters] as const,
    queryFn: async ({ pageParam }: { pageParam: number }) => (await request<HotelList>('/hotels', {
      query: {
        checkInAt,
        checkOutAt,
        zone: listParam(filters.zone),
        star: listParam(filters.star),
        price: filters.price ?? undefined,
        score: filters.score ?? undefined,
        keyword: filters.keyword ?? undefined,
        sort: filters.sort ?? undefined,
        offset: pageParam,
        limit: HOTELS_PAGE_SIZE,
      },
    })).data,
    staleTime: 5 * 60_000,
  }
}

/**
 * 无限滚动列表。
 *
 * 筛选条件进 queryKey：条件一变 key 就变，分页自动归零，不会把上一页的 offset 带到新结果上。
 * 页面数据由各页 items 拼接而成，totalCount / filters / nights 取第一页（口径与筛选一致）。
 */
export function useHotels(checkInAt: number, checkOutAt: number, filters: HotelListFilters = {}) {
  const query = useInfiniteQuery({
    ...hotelsQuery(checkInAt, checkOutAt, filters),
    initialPageParam: 0,
    // 下一页起点由服务端给出（nextOffset），前端不按已加载条数推算：
    // 推算会在数据变动或末页不满时错位，导致重复拉取或漏数据。
    getNextPageParam: (lastPage) => lastPage.nextOffset ?? undefined,
  })

  const pages = query.data?.pages ?? []
  const first = pages[0]
  return {
    ...query,
    items: pages.flatMap((page) => page.items),
    totalCount: first?.totalCount ?? 0,
    filters: first?.filters ?? [],
    appliedFilters: first?.appliedFilters,
    nights: first?.nights,
    hasMore: pages.length > 0 ? pages[pages.length - 1].hasMore : false,
  }
}
