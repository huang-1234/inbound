import { useState } from 'react'
import { describe, expect, it } from 'vitest'
import { fireEvent, render, screen } from '@testing-library/react'
import { GuestForm } from '../src/components/GuestForm'
import { AmountLine } from '../src/components/AmountLine'
import { T, TranslationProvider } from '../src/i18n/translateAdapter'
import type { GuestInput } from '../src/api/types'

const guest: GuestInput = {
  givenName: 'Jöhn', surname: 'Ñørgaard', docType: 'PASSPORT', docNo: 'E123üØ',
  nationality: 'DE', issuingCountry: 'DE', docExpireAt: 1827936000000, isPrimary: true,
}

function StatefulGuestForm() {
  const [guests, setGuests] = useState([guest])
  return (
    <GuestForm
      guests={guests}
      allowedDocTypes={['PASSPORT']}
      errors={{}}
      onGuestsChange={setGuests}
    />
  )
}

describe('证件姓名与伪语言回归', () => {
  it('非 ASCII 姓名与证件号原样保留，不做过滤或转写', () => {
    render(
      <TranslationProvider lang="en-US">
        <StatefulGuestForm />
      </TranslationProvider>,
    )
    expect(screen.getByDisplayValue('Jöhn')).toBeInTheDocument()
    expect(screen.getByDisplayValue('Ñørgaard')).toBeInTheDocument()
    expect(screen.getByDisplayValue('E123üØ')).toHaveAttribute('translate', 'no')
    fireEvent.change(screen.getByDisplayValue('E123üØ'), { target: { value: 'Øñü-2026' } })
    expect(screen.getByDisplayValue('Øñü-2026')).toBeInTheDocument()
  })

  it('德语伪语言扩展文案但不改动金额数字', () => {
    render(
      <TranslationProvider lang="de-DE">
        <T id="BTN_SUBMIT_ORDER" />
        <AmountLine labelKey="LABEL_TOTAL" money={{ amount: 123456, currency: 'CNY' }} />
      </TranslationProvider>,
    )
    expect(screen.getByText(/⟪提交订单/)).toBeInTheDocument()
    expect(screen.getByText('¥1,234.56')).toBeInTheDocument()
  })
})
