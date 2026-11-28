import { beforeEach, describe, expect, it } from 'vitest'
import { bootstrapAuth, getAuth, invalidateAuth } from '../src/api/auth'

describe('登录态注入时机', () => {
  beforeEach(() => {
    invalidateAuth()
    delete (window as Window & { __AUTH__?: unknown }).__AUTH__
  })

  it('渲染前同步注入宿主提供的 token', () => {
    window.__AUTH__ = { token: 'u_7777', userId: '7777', expiresAt: Date.now() + 60_000 }
    bootstrapAuth()
    expect(getAuth()?.token).toBe('u_7777')
    expect(getAuth()?.userId).toBe('7777')
  })

  it('无注入且非开发态时不产生登录态', () => {
    bootstrapAuth()
    expect(getAuth()).toBeNull()
  })
})
