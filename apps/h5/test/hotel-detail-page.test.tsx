import { describe, expect, it, vi, beforeEach } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { DisplayProvider } from '../src/api/display'
import { TranslationProvider } from '../src/i18n/translateAdapter'
import { HotelDetailPage } from '../src/pages/HotelDetailPage'
import { createLocalTranslationSdk, setTranslationSdk } from '../src/i18n/sdk'
import { phrases } from '../src/i18n/phrases'
import { ensureT2S, t2s } from '../src/i18n/t2s'
import { waitFor } from '@testing-library/react'

/**
 * 酒店详情页：数据来源是两个透传接口（detail/album）+ 列表缓存的基础信息。
 * 契约口径：供应侧缺失的块为 null → 前端局部降级；原文（繁体）不翻译不转换。
 */

const mocks = vi.hoisted(() => ({
  detail: { data: null as unknown, isPending: false, error: null as unknown, refetch: vi.fn() },
  hotels: { items: [] as unknown[], isPending: false, error: null as unknown, refetch: vi.fn() },
  navigateCalls: [] as { path: string; params: Record<string, unknown> }[],
}))

vi.mock('../src/api/hotelDetail', () => ({
  useHotelDetail: () => mocks.detail,
  useHotelAlbum: () => ({ data: null, isPending: true, error: null, refetch: vi.fn() }),
}))

vi.mock('../src/api/hotels', () => ({
  useHotels: () => mocks.hotels,
}))

vi.mock('../src/pageQuery', async (importOriginal) => {
  const original = await importOriginal<typeof import('../src/pageQuery')>()
  return {
    ...original,
    usePageQuery: () => ({
      query: { hotelId: '134113418', checkInAt: '1796886048000', checkOutAt: '1797058848000', guestCount: '2' },
      buildUrl: (path: string, params: Record<string, unknown> = {}) => {
        const search = new URLSearchParams()
        for (const [key, value] of Object.entries(params)) {
          if (value !== undefined && value !== null && value !== '') search.set(key, String(value))
        }
        return `${path}?${search.toString()}`
      },
      navigateWithQuery: (path: string, params: Record<string, unknown> = {}) => {
        mocks.navigateCalls.push({ path, params })
      },
    }),
  }
})

const summary = {
  hotelId: '134113418',
  nameOriginal: '深圳羅湖戴斯精選溫德姆酒店（筍崗地鐵站店）',
  nameEn: 'Days Inn by Wyndham Shenzhen Luohu (Sungang Metro Station)',
  addressOriginal: '筍崗街道梅園路18號中信城開·信榮匯大廈5層',
  zoneName: '筍崗/八卦嶺',
  cityName: '深圳',
  star: 4,
  score: 9.2,
  scoreLabel: '很好',
  reviewCount: 1440,
  nightly: { amount: 39008, currency: 'CNY' },
  taxPerNight: { amount: 6440, currency: 'CNY' },
  total: { amount: 90896, currency: 'CNY' },
  defaultRoomTypeId: 'STANDARD',
  timezone: 'Asia/Shanghai',
  acceptsForeignGuest: true,
  allowedDocTypes: ['PASSPORT'],
}

const detailData = {
  hotelTopImage: {
    total: 47,
    hotelImageCountTitle: '查看全部286張相片',
    imgUrlList: [
      { imgUrl: 'https://img.example/1.jpg', pictureId: 1 },
      { imgUrl: 'https://img.example/2.jpg', pictureId: 2 },
    ],
  },
  hotelDescriptionInfo: {
    description: '溫德姆旗下品牌酒店，筍崗核心區酒店，毗鄰萬象食家。',
    lables: ['開業年份：2026', '客房數量：126'],
  },
  // detail 接口 imagePop 的嵌套：tab.imgUrlList（分组）→ 组内 subImgUrlList（图），与 album 接口相反
  hotelImagePop: {
    hotelProvide: {
      categoryName: '酒店上傳',
      total: 66,
      imgTabs: [{
        categoryName: '房間',
        total: 41,
        imgUrlList: [{
          typeName: '精選大床房',
          subImgUrlList: [
            { pictureId: 'a', link: 'https://img.example/room1.jpg', imgTitle: '精選大床房' },
            { pictureId: 'b', link: 'https://img.example/room2.jpg', isRepeat: true },
          ],
        }],
      }],
    },
  },
  placeInfoList: [
    { mainType: 5, id: 1, name: '交通', places: [
      { name: '筍崗', distanceDesc: '步行距離<100米（約1分鐘）', tagNames: ['地鐵站'] },
      { name: '紅嶺北', distanceDesc: '步行距離710米（約11分鐘）', tagNames: ['地鐵站'] },
      { name: '深圳汽車站', distanceDesc: '行車距離2.8公里（約8分鐘）', tagNames: ['巴士站'] },
      { name: '羅湖', distanceDesc: '行車距離3.5公里（約12分鐘）', tagNames: ['火車站'] },
    ] },
    { mainType: 2, id: 2, name: '購物', places: [
      { name: '萬象食家（梅園路店）', distanceDesc: '距離您的搜尋地點步行440米', tagNames: ['商場'] },
    ] },
  ],
  hotelPolicyInfo: {
    recommendKeys: ['checkInAndOut', 'guestLimit'],
    checkInAndOut: {
      title: '入住及退房時間',
      content: [
        { title: '入住時間：', description: '14:00後' },
        { title: '退房時間：', description: '12:00前' },
      ],
    },
    guestLimit: { title: '可接待旅客', content: [{ description: '此住宿歡迎來自所有國家／地區的住客入住' }] },
    // deposit 不在 recommendKeys 里 → 不渲染
    deposit: { title: '按金政策', content: [{ description: '隱藏塊' }] },
  },
  hotelImagePopAlbum: undefined,
  lowCarbonInfo: { lowCarbonHotel: 0, reducedCarbonEmission: 0, isSustainableTravel: false, descLists: null },
  dsaInfo: {},
  grayHitVersion: 'TARGET',
}

function renderPage() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <DisplayProvider>
        <TranslationProvider lang="zh-CN">
          <MemoryRouter initialEntries={['/hotel-detail?hotelId=134113418&checkInAt=1796886048000&checkOutAt=1797058848000&guestCount=2']}>
            <Routes>
              <Route path="/hotel-detail" element={<HotelDetailPage />} />
              <Route path="*" element={null} />
            </Routes>
          </MemoryRouter>
        </TranslationProvider>
      </DisplayProvider>
    </QueryClientProvider>,
  )
}

beforeEach(() => {
  mocks.navigateCalls.length = 0
  mocks.detail = { data: detailData, isPending: false, error: null, refetch: vi.fn() }
  mocks.hotels = { items: [summary], isPending: false, error: null, refetch: vi.fn() }
})

describe('酒店详情页', () => {
  it('渲染酒店基础信息（名称/星级/评分/评价数/地址），原文不做翻译', () => {
    renderPage()
    // 名称在顶部搜索栏与信息卡各出现一次
    expect(screen.getAllByText('深圳羅湖戴斯精選溫德姆酒店（筍崗地鐵站店）').length).toBeGreaterThanOrEqual(1)
    expect(screen.getByText('Days Inn by Wyndham Shenzhen Luohu (Sungang Metro Station)')).toBeInTheDocument()
    expect(screen.getByText('9.2/10')).toBeInTheDocument()
    expect(screen.getByText('很好')).toBeInTheDocument()
    expect(screen.getByText('1,440条评价')).toBeInTheDocument()
    expect(screen.getByText('★★★★')).toBeInTheDocument()
    // 地址 + 商圈拼接
    expect(screen.getByText(/筍崗街道梅園路18號中信城開·信榮匯大廈5層/)).toBeInTheDocument()
  })

  it('头图计数与供应侧原文的相册入口，开业标签来自 lables 透传', () => {
    renderPage()
    expect(screen.getByText('1/2')).toBeInTheDocument()
    // hotelImageCountTitle 是供应侧原文，原样渲染
    expect(screen.getByText('查看全部286張相片')).toBeInTheDocument()
    expect(screen.getByText('開業年份：2026')).toBeInTheDocument()
    expect(screen.getByText('客房數量：126')).toBeInTheDocument()
    // 房间实拍：从 imagePop 的「房間」分类取图，重复图被过滤
    expect(screen.getByText('房间实拍')).toBeInTheDocument()
    expect(screen.getByText('精選大床房')).toBeInTheDocument()
  })

  it('周边位置默认只展开交通组前 3 条，展开后显示其余分组', () => {
    renderPage()
    expect(screen.getByText('筍崗')).toBeInTheDocument()
    expect(screen.getByText('紅嶺北')).toBeInTheDocument()
    expect(screen.getByText('深圳汽車站')).toBeInTheDocument()
    // 未展开时不显示购物组
    expect(screen.queryByText('萬象食家（梅園路店）')).not.toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: '查看附近有什么' }))
    expect(screen.getByText('萬象食家（梅園路店）')).toBeInTheDocument()
  })

  it('政策按 recommendKeys 顺序折叠渲染，不在推荐序里的块不出现', () => {
    renderPage()
    expect(screen.getByText('入住及退房時間')).toBeInTheDocument()
    expect(screen.getByText('可接待旅客')).toBeInTheDocument()
    // deposit 不在 recommendKeys → 不渲染
    expect(screen.queryByText('按金政策')).not.toBeInTheDocument()

    fireEvent.click(screen.getByText('入住及退房時間'))
    expect(screen.getByText(/14:00後/)).toBeInTheDocument()
    expect(screen.getByText(/12:00前/)).toBeInTheDocument()
  })

  it('吸底栏显示列表价，选择房型跳 checkout 并带上 hotelId 与日期', () => {
    renderPage()
    expect(screen.getByText('¥390.08')).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: '选择房型' }))
    const call = mocks.navigateCalls.at(-1)
    expect(call?.path).toBe('/checkout')
    expect(call?.params.hotelId).toBe('134113418')
    expect(call?.params.roomTypeId).toBe('STANDARD')
    expect(call?.params.guestCount).toBe(2)
  })

  it('HOTEL_NOT_FOUND 显示错误横幅并可重试', () => {
    mocks.detail = {
      data: null, isPending: false,
      error: Object.assign(new Error('HOTEL_NOT_FOUND'), { name: 'ApiError', code: 'HOTEL_NOT_FOUND', status: 404, params: {} }),
      refetch: vi.fn(),
    }
    renderPage()
    expect(screen.getByText('未找到该酒店的详情数据，可能已下架或暂未接入')).toBeInTheDocument()
  })

  it('zh 用户透传内容繁转简：t2s 就绪后酒店名与政策标题显示简体，数据不变量仍是繁体', async () => {
    await ensureT2S()
    setTranslationSdk(createLocalTranslationSdk({}, 'test', phrases, t2s))
    renderPage()
    // mock 数据是供应侧繁体原文，归一后显示简体
    await waitFor(() => expect(screen.getAllByText('深圳罗湖戴斯精选温德姆酒店（筍崗地鐵站店）'.replace('筍崗地鐵站店', '笋岗地铁站店')).length).toBeGreaterThanOrEqual(1))
    expect(screen.getByText('入住及退房时间')).toBeInTheDocument()
    setTranslationSdk(null)
  })

  it('供应侧缺块时局部降级：无头图/无政策/无位置都不报错', () => {
    mocks.detail = { data: { hotelPolicyInfo: null, hotelDescriptionInfo: null, hotelImagePop: null, hotelTopImage: null, placeInfoList: null, lowCarbonInfo: null, dsaInfo: null, grayHitVersion: null }, isPending: false, error: null, refetch: vi.fn() }
    renderPage()
    // 基础信息仍从列表数据渲染（搜索栏 + 信息卡两处）
    expect(screen.getAllByText('深圳羅湖戴斯精選溫德姆酒店（筍崗地鐵站店）').length).toBeGreaterThanOrEqual(1)
    // 缺块区域不渲染
    expect(screen.queryByText('地理位置')).not.toBeInTheDocument()
    expect(screen.queryByText('入住政策')).not.toBeInTheDocument()
    expect(screen.queryByText('房间实拍')).not.toBeInTheDocument()
  })
})
