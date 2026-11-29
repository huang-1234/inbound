import { useQuery } from '@tanstack/react-query'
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

/** 多选以逗号拼接：Spring 的 List 绑定默认按逗号拆分，避免依赖「重复 query key」的行为差异。 */
function listParam(values?: (string | number)[]): string | undefined {
  if (!values || values.length === 0) return undefined
  return values.join(',')
}

// 酒店列表属于字典类数据：筛选变化才重新请求，5 分钟内复用缓存，切页不重复。
export function hotelsQuery(checkInAt: number, checkOutAt: number, filters: HotelListFilters = {}) {
  return {
    queryKey: ['hotels', checkInAt, checkOutAt, filters] as const,
    queryFn: async () => (await request<HotelList>('/hotels', {
      query: {
        checkInAt,
        checkOutAt,
        zone: listParam(filters.zone),
        star: listParam(filters.star),
        price: filters.price ?? undefined,
        score: filters.score ?? undefined,
        keyword: filters.keyword ?? undefined,
        sort: filters.sort ?? undefined,
      },
    })).data,
    staleTime: 5 * 60_000,
  }
}

export function useHotels(checkInAt: number, checkOutAt: number, filters: HotelListFilters = {}) {
  return useQuery(hotelsQuery(checkInAt, checkOutAt, filters))
}
