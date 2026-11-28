import { afterEach, describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { AmountLine, formatMoney } from '../src/components/AmountLine'
import { TranslationProvider } from '../src/i18n/translateAdapter'
import { setTranslationSdk } from '../src/i18n/sdk'

afterEach(() => setTranslationSdk(null))

describe('AmountLine 固定金额格式', () => {
  it('整数最小单位按固定小数位输出', () => {
    expect(formatMoney({ amount: 123456, currency: 'CNY' })).toBe('¥1,234.56')
    expect(formatMoney({ amount: 0, currency: 'CNY' })).toBe('¥0.00')
    expect(formatMoney({ amount: 17120, currency: 'USD' })).toBe('$171.20')
  })

  it('不随浏览器 locale 改变小数与分组位置', () => {
    setTranslationSdk({ version: 'test', translate: (text) => text })
    render(
      <TranslationProvider lang="de-DE">
        <AmountLine labelKey="LABEL_TOTAL" money={{ amount: 123456, currency: 'CNY' }} />
      </TranslationProvider>,
    )
    expect(screen.getByText('¥1,234.56')).toBeInTheDocument()
    expect(screen.queryByText('1.234,56')).not.toBeInTheDocument()
  })
})
