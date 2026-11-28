import { describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { PriceBreakdown } from '../src/components/PriceBreakdown'
import { TranslationProvider } from '../src/i18n/translateAdapter'

const lines = [
  { key: 'ROOM-0', labelKey: 'DESC_ROOM_NIGHTS' as const, money: { amount: 113600, currency: 'CNY' } },
  { key: 'TAX-1', labelKey: 'DESC_CITY_TAX' as const, money: { amount: 9856, currency: 'CNY' } },
]

function renderBreakdown(totalAmount: number) {
  return render(
    <TranslationProvider lang="zh-CN">
      <PriceBreakdown lines={lines} total={{ amount: totalAmount, currency: 'CNY' }} currency="CNY" />
    </TranslationProvider>,
  )
}

describe('价格明细求和校验', () => {
  it('行项之和与 total 一致时渲染行项与总额', () => {
    renderBreakdown(123456)
    expect(screen.getByText('房费')).toBeInTheDocument()
    expect(screen.getByText('城市税')).toBeInTheDocument()
    expect(screen.getByText('¥1,234.56')).toBeInTheDocument()
    expect(screen.queryByText('金额校验失败，请联系客服')).not.toBeInTheDocument()
  })

  it('行项之和与 total 不一致时报错，且不修正金额', () => {
    renderBreakdown(123457)
    expect(screen.getByText('金额校验失败，请联系客服')).toBeInTheDocument()
    expect(screen.getByText('¥1,234.57')).toBeInTheDocument()
  })
})
