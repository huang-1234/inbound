import { afterEach, describe, expect, it, vi } from 'vitest'
import { ensureT2S, t2s, getT2SState } from '../src/i18n/t2s'
import { createLocalTranslationSdk, setTranslationSdk } from '../src/i18n/sdk'
import { patterns, phrases } from '../src/i18n/phrases'

describe('繁转简（t2s，懒加载字级转换）', () => {
  afterEach(() => { vi.restoreAllMocks() })

  it('加载后转换供应侧典型文本', async () => {
    await ensureT2S()
    expect(getT2SState()).toBe('ready')
    expect(t2s('深圳羅湖戴斯精選溫德姆酒店（筍崗地鐵站店）'))
      .toBe('深圳罗湖戴斯精选温德姆酒店（笋岗地铁站店）')
    expect(t2s('入住及退房時間')).toBe('入住及退房时间')
    expect(t2s('步行距離<100米（約1分鐘）')).toBe('步行距离<100米（约1分钟）')
  })

  it('经典难例字级正确：乾濕分離 → 干湿分离', async () => {
    await ensureT2S()
    expect(t2s('乾濕分離衛浴')).toBe('干湿分离卫浴')
  })

  it('词级例外优先于字级：頭髮 → 头发', async () => {
    await ensureT2S()
    expect(t2s('提供吹頭髮服務')).toBe('提供吹头发服务')
  })

  it('已是简体的文本原样返回', async () => {
    await ensureT2S()
    expect(t2s('已预订其他酒店')).toBe('已预订其他酒店')
  })
})

describe('translatePhrase（后端下发文本归一）', () => {
  const fakeZhNormalizer = (text: string) => (text.includes('溫德姆') ? text.replace('溫德姆', '温德姆') : text)
  const sdk = createLocalTranslationSdk({ 'en-US': {} }, 'test', phrases, fakeZhNormalizer, patterns)

  afterEach(() => { setTranslationSdk(null) })

  it('en 命中短语词典：政策标题/相册分类/评分标签', () => {
    expect(sdk.translatePhrase?.('入住及退房時間', 'en-US')).toBe('Check-in & check-out')
    expect(sdk.translatePhrase?.('房間', 'en-US')).toBe('Rooms')
    expect(sdk.translatePhrase?.('很好', 'en-US')).toBe('Very good')
    expect(sdk.translatePhrase?.('酒店上傳', 'en-US')).toBe('By hotel')
  })

  it('en 未收录的自由长句返回 null（降级原文，不伪造翻译）', () => {
    expect(sdk.translatePhrase?.('溫德姆旗下品牌酒店，筍崗核心區酒店。', 'en-US')).toBeNull()
  })

  it('zh 走注入的归一器', () => {
    expect(sdk.translatePhrase?.('深圳羅湖戴斯精選溫德姆酒店', 'zh-CN')).toContain('温德姆')
  })

  it('未注入 zh 归一器时 zh 返回 null（调用方保持原文）', () => {
    const bare = createLocalTranslationSdk({ 'en-US': {} }, 'test', phrases)
    expect(bare.translatePhrase?.('入住及退房時間', 'zh-CN')).toBeNull()
  })

  it('en 模式句：数值/时间捕获类翻译', () => {
    expect(sdk.translatePhrase?.('查看全部286張相片', 'en-US')).toBe('View all 286 photos')
    expect(sdk.translatePhrase?.('開業年份：2026', 'en-US')).toBe('Year opened: 2026')
    expect(sdk.translatePhrase?.('客房數量：126', 'en-US')).toBe('Rooms: 126')
    expect(sdk.translatePhrase?.('步行距離<100米（約1分鐘）', 'en-US')).toBe('<100 m (approx. 1 min on foot)')
    expect(sdk.translatePhrase?.('行車距離2.8公里（約8分鐘）', 'en-US')).toBe('2.8 km (approx. 8 min by car)')
    expect(sdk.translatePhrase?.('距離您的搜尋地點步行440米', 'en-US')).toBe('440 m from your search location on foot')
    expect(sdk.translatePhrase?.('前台辦公時間：全日24小時', 'en-US')).toBe('Front desk hours: 24 hours')
    expect(sdk.translatePhrase?.('14:00後', 'en-US')).toBe('after 14:00')
    expect(sdk.translatePhrase?.('12:00前', 'en-US')).toBe('before 12:00')
    expect(sdk.translatePhrase?.('僅年滿18歲之入住登記人可辦理登記入住手續。', 'en-US')).toBe('Check-in is only available for guests aged 18 and above.')
  })

  it('en 政策模板句：连锁政策跨酒店复用', () => {
    expect(sdk.translatePhrase?.('此住宿歡迎來自所有國家／地區的住客入住', 'en-US')).toContain('welcomes all guests')
    expect(sdk.translatePhrase?.('不允許攜帶寵物', 'en-US')).toBe('Pets are not allowed')
    expect(sdk.translatePhrase?.('選項：自助餐', 'en-US')).toBe('Option: Buffet')
    expect(sdk.translatePhrase?.('入住時間：', 'en-US')).toBe('Check-in time: ')
  })

  it('模式与词典都未命中时保持原文（诚实降级）', () => {
    expect(sdk.translatePhrase?.('溫德姆旗下品牌酒店，筍崗核心區酒店。', 'en-US')).toBeNull()
  })

  it('短语词典的繁体 key 与种子数据一致（抽样）', () => {
    // 词典 key 必须是供应侧原文（透传不变量），拼写漂移会导致 en 侧漏翻
    for (const key of ['入住及退房時間', '交通', '地鐵站', '房間', '酒店上傳', '完美']) {
      expect(phrases[key], key).toBeDefined()
    }
  })
})
