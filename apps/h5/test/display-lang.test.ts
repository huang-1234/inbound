import { afterEach, describe, expect, it, vi } from 'vitest'

// 展示语言持久化：display.tsx 模块级读 localStorage，用 resetModules 模拟「下次访问」。
describe('展示语言持久化', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    localStorage.clear()
    vi.resetModules()
  })

  it('setDisplayLang 写入 localStorage，重新加载模块后保持', async () => {
    const display = await import('../src/api/display')
    expect(display.getDisplay().lang).toBe('zh-CN')
    display.setDisplayLang('en-US')
    expect(localStorage.getItem('display.lang')).toBe('en-US')

    // 模拟刷新：重新加载模块，初始 lang 来自 localStorage
    vi.resetModules()
    const reloaded = await import('../src/api/display')
    expect(reloaded.getDisplay().lang).toBe('en-US')
  })

  it('localStorage 不可用时静默降级中文，不抛错', async () => {
    vi.stubGlobal('localStorage', {
      getItem: () => { throw new Error('storage blocked') },
      setItem: () => { throw new Error('storage blocked') },
    })
    vi.resetModules()
    const display = await import('../src/api/display')
    expect(display.getDisplay().lang).toBe('zh-CN')
    display.setDisplayLang('en-US') // 不应抛错
    expect(display.getDisplay().lang).toBe('en-US') // 内存仍生效
  })
})
