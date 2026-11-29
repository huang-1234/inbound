import { describe, expect, it, vi, beforeEach, afterEach } from 'vitest'
import { renderHook, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import type { ReactNode } from 'react'
import { useHotels } from '../src/api/hotels'

/**
 * 列表分页：每次 10 条，触底再取 10 条。
 * 这里不打桩 useHotels，而是打桩 fetch，真实跑 useInfiniteQuery 的分页拼接逻辑。
 */
describe('酒店列表分页', () => {
  const calls: string[] = []

  function hotel(id: string) {
    return { hotelId: id, nameOriginal: `酒店${id}`, nightly: { amount: 100, currency: 'CNY' } }
  }

  beforeEach(() => {
    calls.length = 0
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      calls.push(url)
      const offset = Number(new URL(url, 'http://localhost').searchParams.get('offset') ?? 0)
      const limit = Number(new URL(url, 'http://localhost').searchParams.get('limit') ?? 10)
      const total = 25
      const items = Array.from({ length: Math.max(0, Math.min(limit, total - offset)) }, (_, i) => hotel(String(offset + i)))
      const hasMore = offset + limit < total
      return {
        ok: true,
        status: 200,
        json: async () => ({
          code: 'OK',
          data: {
            currency: 'CNY',
            nights: 2,
            totalCount: total,
            hasMore,
            nextOffset: hasMore ? offset + limit : null,
            items,
          },
        }),
        headers: new Headers(),
      } as unknown as Response
    }))
  })

  afterEach(() => { vi.unstubAllGlobals() })

  function wrapper({ children }: { children: ReactNode }) {
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    return <QueryClientProvider client={client}>{children}</QueryClientProvider>
  }

  it('首屏只请求一页 10 条，并带上 limit=10', async () => {
    const { result } = renderHook(() => useHotels(1000, 2000), { wrapper })

    await waitFor(() => expect(result.current.items).toHaveLength(10))
    expect(result.current.totalCount).toBe(25)
    expect(result.current.hasMore).toBe(true)
    expect(calls[0]).toContain('limit=10')
    expect(calls[0]).toContain('offset=0')
  })

  it('触底加载后拼接第二页，offset 按已加载条数递增', async () => {
    const { result } = renderHook(() => useHotels(1000, 2000), { wrapper })

    await waitFor(() => expect(result.current.items).toHaveLength(10))
    await result.current.fetchNextPage()

    await waitFor(() => expect(result.current.items).toHaveLength(20))
    // 第二页从已加载的 10 条之后开始，不重复不跳号
    expect(calls[1]).toContain('offset=10')
    expect(result.current.items.map((h) => h.hotelId)).toEqual(
      Array.from({ length: 20 }, (_, i) => String(i)),
    )
    expect(result.current.hasMore).toBe(true)
  })

  it('最后一页加载完后 hasMore 为 false，不再多请求', async () => {
    const { result } = renderHook(() => useHotels(1000, 2000), { wrapper })

    await waitFor(() => expect(result.current.items).toHaveLength(10))
    await result.current.fetchNextPage()
    await waitFor(() => expect(result.current.items).toHaveLength(20))
    await result.current.fetchNextPage()

    await waitFor(() => expect(result.current.items).toHaveLength(25))
    expect(result.current.hasMore).toBe(false)
    expect(calls).toHaveLength(3)
  })

  it('筛选条件变化后分页归零，重新从 offset=0 开始', async () => {
    const { result, rerender } = renderHook(
      ({ keyword }: { keyword: string | null }) => useHotels(1000, 2000, { keyword }),
      { wrapper, initialProps: { keyword: null as string | null } },
    )

    await waitFor(() => expect(result.current.items).toHaveLength(10))
    await result.current.fetchNextPage()
    await waitFor(() => expect(result.current.items).toHaveLength(20))

    rerender({ keyword: '王府井' })
    await waitFor(() => expect(result.current.items).toHaveLength(10))
    // 新条件从第 0 页重新开始，不带着上一轮的 offset
    expect(calls[calls.length - 1]).toContain('offset=0')
    expect(calls[calls.length - 1]).toContain('keyword=')
  })
})
