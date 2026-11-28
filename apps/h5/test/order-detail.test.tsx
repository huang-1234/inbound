import { describe, expect, it, vi } from 'vitest'
import { render, screen } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { DisplayProvider } from '../src/api/display'
import { TranslationProvider } from '../src/i18n/translateAdapter'
import { OrderDetailPage } from '../src/pages/OrderDetailPage'

// 2026-11-28 联调真实响应：GET /api/v1/orders/INB20261128220153513027
const mocks = vi.hoisted(() => ({
  refetch: vi.fn(),
  order: {
    serviceLanguage: { languages: ['zh-CN', 'en-US'], hoursCode: 'SERVICE_HOURS_0900_2100' },
    orderNo: 'INB20261128220153513027',
    orderId: '10',
    cancelPolicy: {
      freeCancelDeadlineAt: 1796119200000,
      policyId: 'cp_8821',
      termsVersion: 'cn-2026-11-01',
      rules: [
        { penaltyType: 'FREE', beforeHours: 48, fee: { amount: 0, currency: 'CNY' } },
        { penaltyType: 'FIXED', beforeHours: 0, fee: { amount: 56800, currency: 'CNY' } },
      ],
      version: 3,
    },
    orderStatus: 'CONFIRMED',
    version: 3,
    termsSnapshot: { acceptedLang: 'en-US', version: 'cn-2026-11-01' },
    stay: {
      checkOutAt: 1796306512000,
      hotelTimezone: 'Asia/Shanghai',
      displayTimezone: 'America/New_York',
      checkInAt: 1796133712000,
    },
    refundUnavailable: false,
    amounts: {
      total: { amount: 123456, currency: 'CNY' },
      display: { amount: 17123, currency: 'USD', fxRateId: 'fx_001', rate: 7.21, lockedAt: 1764000000000 },
      items: [
        { itemType: 'ROOM', amount: 113600, currency: 'CNY', descriptionCode: 'ROOM_NIGHTS' },
        { itemType: 'TAX', amount: 9856, currency: 'CNY', descriptionCode: 'CITY_TAX' },
      ],
    },
    guests: [{ docNoMask: 'E12****78', nationality: 'US', surname: 'Smith', docType: 'PASSPORT', givenName: 'John' }],
    hotel: {
      nameOriginal: '北京王府井半岛酒店',
      addressOriginal: '北京市东城区金宝街67号',
      timezone: 'Asia/Shanghai',
      hotelId: '88210031',
      nameEn: 'The Peninsula Beijing',
      phoneIntl: '+86-10-65128888',
    },
    timeline: [
      { eventCode: 'ORDER_CREATED', at: 1795874513027, params: {} },
      { eventCode: 'PAY_SUCCEEDED', at: 1795874513118, params: {} },
      { eventCode: 'HOTEL_CONFIRMED', at: 1795874513779, params: {} },
    ],
    serverTime: 1795878622816,
    updatedAt: 1795874513779,
    refund: null,
  },
}))

vi.mock('../src/api/orders', () => ({
  useOrder: () => ({ data: mocks.order, isPending: false, error: null, refetch: mocks.refetch }),
}))

function renderPage() {
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <DisplayProvider>
        <TranslationProvider lang="zh-CN">
          <MemoryRouter initialEntries={[`/orders?orderId=${mocks.order.orderId}`]}>
            <Routes>
              <Route path="/orders" element={<OrderDetailPage />} />
            </Routes>
          </MemoryRouter>
        </TranslationProvider>
      </DisplayProvider>
    </QueryClientProvider>,
  )
}

describe('订单详情页（真实响应）', () => {
  it('展示酒店中文原名、电话、状态与订单号', () => {
    renderPage()
    expect(screen.getByText('北京王府井半岛酒店')).toBeInTheDocument()
    expect(screen.getByText('+86-10-65128888')).toBeInTheDocument()
    expect(screen.getByText('酒店已确认')).toBeInTheDocument()
    expect(screen.getByText('INB20261128220153513027')).toBeInTheDocument()
  })

  it('费用项按 descriptionCode 映射，不出现未替换占位符', () => {
    renderPage()
    expect(screen.getByText('房费')).toBeInTheDocument()
    expect(screen.getByText('城市税')).toBeInTheDocument()
    expect(screen.queryByText(/费用项：/)).not.toBeInTheDocument()
    expect(screen.queryByText(/\{desc\}/)).not.toBeInTheDocument()
    expect(screen.getByText('¥1,234.56')).toBeInTheDocument()
  })

  it('取消政策只出现一次标题，罚金行不重复标签', () => {
    renderPage()
    expect(screen.getAllByText('取消政策')).toHaveLength(1)
    expect(screen.getByText('免费取消截止')).toBeInTheDocument()
    expect(screen.queryByText('取消费')).not.toBeInTheDocument()
  })

  it('展示取消政策、时间线与条款快照', () => {
    renderPage()
    expect(screen.getByText(/前可免费取消/)).toBeInTheDocument()
    expect(screen.getByText('酒店已确认订单')).toBeInTheDocument()
    expect(screen.getByText('cn-2026-11-01')).toBeInTheDocument()
    expect(screen.getByText('en-US')).toBeInTheDocument()
  })
})
