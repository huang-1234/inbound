import { afterEach, describe, expect, it } from 'vitest'
import { render, screen } from '@testing-library/react'
import { CriticalText, T, TranslationProvider } from '../src/i18n/translateAdapter'
import { createLocalTranslationSdk, setTranslationSdk } from '../src/i18n/sdk'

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

  it('语言包 SDK 按词条直出英文（含插值），无 FOUC', () => {
    setTranslationSdk(createLocalTranslationSdk({
      'en-US': { HOTEL_LIST_COUNT: '{count} properties match your filters' },
    }))
    render(
      <TranslationProvider lang="en-US">
        <T id="HOTEL_LIST_COUNT" params={{ count: 35 }} />
      </TranslationProvider>,
    )
    // render 时同步直出，不依赖 DOM 替换链
    expect(screen.getByText('35 properties match your filters')).toBeInTheDocument()
  })

  it('语言包缺词时降级中文原文，并保留 data-translate 供文本级兜底', () => {
    setTranslationSdk(createLocalTranslationSdk({ 'en-US': {} }))
    render(
      <TranslationProvider lang="en-US">
        <T id="ORDER_STATUS_CONFIRMED" />
      </TranslationProvider>,
    )
    const node = screen.getByText('酒店已确认')
    expect(node).toHaveAttribute('data-translate')
    expect(node).toHaveAttribute('data-i18n-key', 'ORDER_STATUS_CONFIRMED')
  })

  it('zh-CN 下不进翻译链，节点保留 data-translate', () => {
    render(
      <TranslationProvider lang="zh-CN">
        <T id="ORDER_STATUS_CONFIRMED" />
      </TranslationProvider>,
    )
    expect(screen.getByText('酒店已确认')).toHaveAttribute('data-translate')
  })

  it('CriticalText 命中语言包时 notranslate 直出英文', () => {
    setTranslationSdk(createLocalTranslationSdk({
      'en-US': { BTN_SUBMIT_ORDER: 'Submit order' },
    }))
    render(
      <TranslationProvider lang="en-US">
        <CriticalText id="BTN_SUBMIT_ORDER" />
      </TranslationProvider>,
    )
    expect(screen.getByText('Submit order')).toBeInTheDocument()
  })
})
