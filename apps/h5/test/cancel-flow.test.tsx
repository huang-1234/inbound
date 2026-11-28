import { describe, expect, it, vi } from 'vitest'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { ApiError } from '../src/api/client'
import { DisplayProvider } from '../src/api/display'
import { TranslationProvider } from '../src/i18n/translateAdapter'
import { CancelPage } from '../src/pages/CancelPage'

const mocks = vi.hoisted(() => ({
  cancelOrder: vi.fn(),
  getOrder: vi.fn(),
  refetchPreview: vi.fn(),
  preview: {
    orderId: '1',
    calculatedAt: 1764177000000,
    freeCancelDeadlineAt: 1764307200000,
    isFreeCancel: false,
    penalty: { amount: 56800, currency: 'CNY', penaltyType: 'FIXED' },
    refundCny: { amount: 66656, currency: 'CNY' },
    refundDisplay: { amount: 9242, currency: 'USD', fxRateId: 'fx_001' },
    fxMode: 'ORIGINAL_AMOUNT',
    refundEtaWorkdays: '7_15',
    termsVersion: 'cn-2026-11-01',
    policyVersion: 3,
  },
}))

vi.mock('../src/api/orders', () => ({
  useCancelPreview: () => ({ data: mocks.preview, isPending: false, error: null, refetch: mocks.refetchPreview }),
  useRefund: () => ({ data: undefined, refetch: vi.fn() }),
  cancelOrder: mocks.cancelOrder,
  getOrder: mocks.getOrder,
}))

function renderPage() {
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <DisplayProvider>
        <TranslationProvider lang="zh-CN">
          <MemoryRouter initialEntries={['/orders/1/cancel']}>
            <Routes>
              <Route path="/orders/:orderId/cancel" element={<CancelPage />} />
            </Routes>
          </MemoryRouter>
        </TranslationProvider>
      </DisplayProvider>
    </QueryClientProvider>,
  )
}

describe('取消链路', () => {
  it('二次确认包含不可恢复、到账周期与退款币种规则', () => {
    renderPage()
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }))
    const dialog = screen.getByRole('dialog')
    expect(dialog).toHaveTextContent('取消后不可恢复')
    expect(dialog).toHaveTextContent('7 至 15 个工作日')
    expect(dialog).toHaveTextContent('原支付币种同额原路退回')
  })

  it('PENALTY_CHANGED 中断流程回试算页，不自动重试提交', async () => {
    mocks.cancelOrder.mockRejectedValueOnce(
      new ApiError('PENALTY_CHANGED', 409, 'req_1', { newPenalty: { amount: 60000, currency: 'CNY' } }),
    )
    renderPage()
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(screen.getByRole('button', { name: '取消订单' }))
    fireEvent.click(screen.getByRole('button', { name: '确认取消' }))

    await waitFor(() => {
      expect(screen.getByText('罚金已变化，请按新金额重新确认')).toBeInTheDocument()
    })
    expect(mocks.cancelOrder).toHaveBeenCalledTimes(1)
    expect(mocks.refetchPreview).toHaveBeenCalledTimes(1)
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument()
  })
})
