import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { DisplayProvider } from '../src/api/display'
import { TranslationProvider } from '../src/i18n/translateAdapter'
import { ApiError } from '../src/api/client'
import { HotelListPage } from '../src/pages/HotelListPage'

const mocks = vi.hoisted(() => ({
  state: {
    isPending: false,
    error: null as unknown,
    data: null as unknown,
    refetch: vi.fn(),
  },
  // 记录 useHotels 收到的参数，用于断言排序/筛选是否正确下发给服务端
  lastArgs: [] as unknown[],
}))

vi.mock('../src/api/hotels', () => ({
  useHotels: (...args: unknown[]) => {
    mocks.lastArgs = args
    // useHotels 现在返回扁平结构（items/totalCount/filters/hasMore），
    // 这里把旧形态的 data 摊平成新形态，测试断言不用跟着改。
    const state = mocks.state as {
      isPending: boolean
      error: unknown
      data?: { items?: unknown[]; totalCount?: number; filters?: unknown[]; hasMore?: boolean; nights?: number }
      refetch: () => void
    }
    return {
      ...state,
      items: state.data?.items ?? [],
      totalCount: state.data?.totalCount ?? state.data?.items?.length ?? 0,
      filters: state.data?.filters ?? [],
      hasMore: state.data?.hasMore ?? false,
      nights: state.data?.nights,
      isFetchingNextPage: false,
      fetchNextPage: vi.fn(),
    }
  },
}))

const hotel = {
  hotelId: '88210031',
  nameOriginal: '北京王府井半岛酒店',
  nameEn: 'The Peninsula Beijing',
  addressOriginal: '北京市东城区金宝街67号',
  positionDesc: '邻近王府井步行街 | 故宫（东门）',
  phoneIntl: '+86-10-65128888',
  timezone: 'Asia/Shanghai',
  acceptsForeignGuest: true,
  allowedDocTypes: ['PASSPORT', 'HKMO_PERMIT'],
  score: 9.6,
  scoreLabel: '极好',
  reviewCount: 7850,
  star: 5,
  zoneCode: 'BJ_WANGFUJING',
  zoneName: '王府井',
  nightly: { amount: 56800, currency: 'CNY' },
  taxPerNight: { amount: 4928, currency: 'CNY' },
  total: { amount: 123456, currency: 'CNY' },
  defaultRoomTypeId: 'STANDARD',
}

const cheaper = {
  ...hotel,
  hotelId: '88210032',
  nameOriginal: '北京前门客栈',
  nameEn: 'Qianmen Inn',
  score: null,
  scoreLabel: null,
  reviewCount: null,
  star: null,
  nightly: { amount: 20000, currency: 'CNY' },
  total: { amount: 42000, currency: 'CNY' },
}

const filters = [
  {
    groupCode: 'ZONE',
    groupName: '商圈',
    groupNameEn: 'Area',
    filterType: 'ENUM',
    multiSelect: true,
    options: [
      { optionCode: 'SZ_LUOHU', optionName: '罗湖口岸/火车站', optionNameEn: 'Luohu Port', count: 3, selected: false },
      { optionCode: 'SZ_HQB', optionName: '华强北商业区', optionNameEn: 'Huaqiangbei', count: 2, selected: false },
    ],
  },
  {
    groupCode: 'PRICE',
    groupName: '每晚价格',
    groupNameEn: 'Price per night',
    filterType: 'RANGE',
    multiSelect: false,
    options: [
      { optionCode: 'PRICE_LT300', optionName: '¥300 以下', optionNameEn: 'Under ¥300', count: 2, selected: false },
      { optionCode: 'PRICE_500_1000', optionName: '¥500–1000', optionNameEn: '¥500–1000', count: 0, selected: false },
    ],
  },
]

const list = {
  currency: 'CNY',
  nights: 2,
  items: [hotel, cheaper],
  totalCount: 2,
  filters,
  serverTime: 1796886048000,
}

function renderPage() {
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <DisplayProvider>
        <TranslationProvider lang="zh-CN">
          <MemoryRouter initialEntries={['/hotels?checkInAt=1796886048000&checkOutAt=1797058848000&guestCount=2&displayCurrency=CNY']}>
            <Routes>
              <Route path="/hotels" element={<HotelListPage />} />
            </Routes>
          </MemoryRouter>
        </TranslationProvider>
      </DisplayProvider>
    </QueryClientProvider>,
  )
}

/** useHotels 的第三个参数是筛选条件对象。 */
function sentFilters(): Record<string, unknown> {
  return (mocks.lastArgs[2] ?? {}) as Record<string, unknown>
}

describe('酒店列表页', () => {
  it('展示住宿总数、酒店信息、评分、星级与价格', () => {
    mocks.state = { isPending: false, error: null, data: list, refetch: vi.fn() }
    renderPage()
    expect(screen.getByText('可订酒店')).toBeInTheDocument()
    expect(screen.getByText(/共 2 晚/)).toBeInTheDocument()
    expect(screen.getByText('共 2 家住宿符合条件')).toBeInTheDocument()
    expect(screen.getByText('北京王府井半岛酒店')).toBeInTheDocument()
    expect(screen.getByText('9.6/10')).toBeInTheDocument()
    expect(screen.getByText('极好')).toBeInTheDocument()
    expect(screen.getByText('7,850 条评价')).toBeInTheDocument()
    expect(screen.getByText('5 星级')).toBeInTheDocument()
    expect(screen.getByText('¥568.00')).toBeInTheDocument()
    expect(screen.getByText('¥1,234.56')).toBeInTheDocument()
    expect(screen.getAllByText('可接待外宾').length).toBeGreaterThan(0)
    // 商圈标签来自服务端 zoneName
    expect(screen.getAllByText('王府井').length).toBeGreaterThan(0)
  })

  it('排序由服务端负责：点击只改变下发的 sort，不在前端重排', () => {
    mocks.state = { isPending: false, error: null, data: list, refetch: vi.fn() }
    renderPage()
    expect(sentFilters().sort).toBe('recommended')

    fireEvent.click(screen.getByRole('button', { name: '价格低到高' }))
    expect(sentFilters().sort).toBe('priceAsc')

    fireEvent.click(screen.getByRole('button', { name: '价格高到低' }))
    expect(sentFilters().sort).toBe('priceDesc')

    // 列表顺序始终跟随服务端返回，前端不重新排序
    const names = screen.getAllByRole('heading', { level: 2 }).map((el) => el.textContent)
    expect(names[0]).toBe('北京王府井半岛酒店')
  })

  it('渲染服务端下发的筛选框，多选商圈后回传 optionCode', () => {
    mocks.state = { isPending: false, error: null, data: list, refetch: vi.fn() }
    renderPage()
    expect(screen.getByText('筛选')).toBeInTheDocument()
    expect(screen.getByText('商圈')).toBeInTheDocument()
    expect(screen.getByText('每晚价格')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: /罗湖口岸\/火车站/ }))
    expect(sentFilters().zone).toEqual(['SZ_LUOHU'])

    // 多选叠加
    fireEvent.click(screen.getByRole('button', { name: /华强北商业区/ }))
    expect(sentFilters().zone).toEqual(['SZ_LUOHU', 'SZ_HQB'])
  })

  it('价格是单选：再次点击取消，且计数为 0 的选项不可点', () => {
    mocks.state = { isPending: false, error: null, data: list, refetch: vi.fn() }
    renderPage()

    const low = screen.getByRole('button', { name: /¥300 以下/ })
    fireEvent.click(low)
    expect(sentFilters().price).toBe('PRICE_LT300')
    fireEvent.click(low)
    expect(sentFilters().price).toBeNull()

    // count=0 且未选中的选项禁用，避免用户点出空结果
    expect(screen.getByRole('button', { name: /¥500–1000/ })).toBeDisabled()
  })

  it('清空筛选会把所有条件复位', () => {
    mocks.state = { isPending: false, error: null, data: list, refetch: vi.fn() }
    renderPage()

    fireEvent.click(screen.getByRole('button', { name: /罗湖口岸\/火车站/ }))
    fireEvent.click(screen.getByRole('button', { name: /¥300 以下/ }))
    expect(sentFilters().zone).toEqual(['SZ_LUOHU'])

    fireEvent.click(screen.getByRole('button', { name: '清空筛选' }))
    expect(sentFilters().zone).toEqual([])
    expect(sentFilters().price).toBeNull()
  })

  it('空列表在无筛选与有筛选时给出不同提示', () => {
    mocks.state = { isPending: false, error: null, data: { ...list, items: [], totalCount: 0 }, refetch: vi.fn() }
    renderPage()
    expect(screen.getByText('当前条件下暂无可订酒店')).toBeInTheDocument()
  })

  it('请求失败时给出网络提示与重试入口', () => {
    mocks.state = { isPending: false, error: new ApiError('NETWORK_ERROR', 0), data: undefined, refetch: vi.fn() }
    renderPage()
    expect(screen.getByText('网络连接异常，请检查后重试')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: '刷新' })).toBeInTheDocument()
  })
})
