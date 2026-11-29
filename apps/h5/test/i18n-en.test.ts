import { afterEach, describe, expect, it } from 'vitest'
import { en } from '../src/i18n/en-US'
import { zh, type TranslationKey } from '../src/i18n/zh-CN'
import { createLocalTranslationSdk, setTranslationSdk, getTranslationSdk } from '../src/i18n/sdk'

const PLACEHOLDER = /\{(\w+)\}/g

function placeholders(template: string): Set<string> {
  return new Set([...template.matchAll(PLACEHOLDER)].map((match) => match[1]))
}

describe('en-US 语言包覆盖度', () => {
  it('key 集合与 zh 完全一致（双向，不多不少）', () => {
    const zhKeys = Object.keys(zh)
    const enKeys = Object.keys(en)
    expect(enKeys).toEqual(expect.arrayContaining(zhKeys))
    expect(zhKeys).toEqual(expect.arrayContaining(enKeys))
  })

  it('每条英文非空', () => {
    for (const [key, value] of Object.entries(en)) {
      expect(value.trim().length, key).toBeGreaterThan(0)
    }
  })

  it('占位符与中文模板一致（插值参数不漏不错）', () => {
    for (const key of Object.keys(zh)) {
      const zhParams = placeholders(zh[key as TranslationKey])
      const enParams = placeholders(en[key as TranslationKey])
      // 集合比较：不同语言语序不同，占位符出现顺序可不同，集合必须一致
      expect([...enParams].sort(), key).toEqual([...zhParams].sort())
    }
  })
})

describe('createLocalTranslationSdk', () => {
  const sdk = createLocalTranslationSdk({
    'en-US': { BTN_RETRY: 'Retry', LABEL_TOTAL: 'Order total {count}' },
    'ja-JP': {},
  })

  afterEach(() => {
    if (getTranslationSdk() === sdk) setTranslationSdk(null)
  })

  it('命中词条返回译文模板', () => {
    expect(sdk.translateKey!('BTN_RETRY', 'en-US')).toBe('Retry')
  })

  it('缺词条返回 null（调用方降级中文）', () => {
    expect(sdk.translateKey!('BTN_REFRESH', 'en-US')).toBeNull()
  })

  it('缺语言包返回 null，语言包之间互不影响', () => {
    expect(sdk.translateKey!('BTN_RETRY', 'fr-FR')).toBeNull()
    expect(sdk.translateKey!('BTN_RETRY', 'ja-JP')).toBeNull()
  })

  it('空字符串词条视为未翻译（降级中文），不输出空 DOM', () => {
    const emptyPack = createLocalTranslationSdk({ 'en-US': { BTN_RETRY: '' } })
    expect(emptyPack.translateKey!('BTN_RETRY', 'en-US')).toBeNull()
  })

  it('注入后 getTranslationSdk 可取回，置 null 后卸载', () => {
    setTranslationSdk(sdk)
    expect(getTranslationSdk()?.version).toBe(sdk.version)
    setTranslationSdk(null)
    expect(getTranslationSdk()).toBeNull()
  })
})
