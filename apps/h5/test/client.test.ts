import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { ApiError, request } from '../src/api/client'

function makeResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers(),
    json: async () => body,
  } as unknown as Response
}

beforeEach(() => {
  vi.stubGlobal('fetch', vi.fn())
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('请求层', () => {
  it('写请求带幂等 key，失败不自动重试', async () => {
    const fetchMock = vi.fn().mockResolvedValue(makeResponse({ code: 'DOWNSTREAM_UNAVAILABLE' }, 503))
    vi.stubGlobal('fetch', fetchMock)
    await expect(request('/orders', {
      method: 'POST', write: true, idempotencyKey: 'key-1', body: {},
    })).rejects.toBeInstanceOf(ApiError)
    expect(fetchMock).toHaveBeenCalledTimes(1)
    expect(fetchMock.mock.calls[0][1].headers['X-Idempotency-Key']).toBe('key-1')
  })

  it('读超时自动重试一次', async () => {
    const fetchMock = vi.fn()
      .mockRejectedValueOnce(Object.assign(new Error('aborted'), { name: 'AbortError' }))
      .mockResolvedValueOnce(makeResponse({ code: 'OK', data: { ok: true } }))
    vi.stubGlobal('fetch', fetchMock)
    const result = await request<{ ok: boolean }>('/orders/1', { timeoutMs: 5 })
    expect(result.data).toEqual({ ok: true })
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('401 刷新后复用同一幂等 key 重试一次', async () => {
    const fetchMock = vi.fn()
      .mockResolvedValueOnce(makeResponse({ code: 'UNAUTHORIZED' }, 401))
      .mockResolvedValueOnce(makeResponse({
        code: 'OK', data: { token: 't', userId: 'u', expiresAt: Date.now() + 10000 },
      }))
      .mockResolvedValueOnce(makeResponse({ code: 'OK', data: { orderId: '1' } }))
    vi.stubGlobal('fetch', fetchMock)
    const result = await request<{ orderId: string }>('/orders', {
      method: 'POST', write: true, idempotencyKey: 'key-1', body: {},
    })
    expect(result.data).toEqual({ orderId: '1' })
    expect(fetchMock).toHaveBeenCalledTimes(3)
    expect(fetchMock.mock.calls[2][1].headers['X-Idempotency-Key']).toBe('key-1')
  })
})
