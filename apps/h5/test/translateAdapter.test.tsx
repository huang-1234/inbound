import { afterEach, describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { T, TranslationProvider } from '../src/i18n/translateAdapter'
import { setTranslationSdk } from '../src/i18n/sdk'

afterEach(() => setTranslationSdk(null))

describe('翻译适配层', () => {
  it('叶子文案被翻译，notranslate 原文保持不变', () => {
    setTranslationSdk({
      version: 'test-sdk',
      translate: (text) => (text === '酒店已确认' ? 'Confirmed by hotel' : text),
    })
    render(
      <TranslationProvider lang="en-US">
        <T id="ORDER_STATUS_CONFIRMED" />
        <span translate="no" className="notranslate">北京王府井半岛酒店</span>
      </TranslationProvider>,
    )
    expect(screen.getByText('Confirmed by hotel')).toBeInTheDocument()
    expect(screen.getByText('北京王府井半岛酒店')).toBeInTheDocument()
  })
})
