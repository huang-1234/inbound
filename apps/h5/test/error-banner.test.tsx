import { describe, expect, it } from 'vitest'
import { errorBanner } from '../src/components/ErrorBanner'
import { ApiError } from '../src/api/client'
import { zh } from '../src/i18n/zh-CN'

describe('错误提示映射', () => {
  it('后端不可达时给出网络提示，而不是「未知错误 + 请求编号 -」', () => {
    const banner = errorBanner(new ApiError('NETWORK_ERROR', 0))
    expect(banner.key).toBe('ERROR_NETWORK')
    expect(banner.params).toBeUndefined()
  })

  it('无 requestId 时不渲染「请求编号 -」占位', () => {
    for (const code of ['UNKNOWN', 'INTERNAL_ERROR', 'RISK_REJECTED']) {
      const banner = errorBanner(new ApiError(code, 500))
      expect(banner.params?.requestId).toBeUndefined()
      expect(String(zh[banner.key])).not.toContain('{requestId}')
    }
  })

  it('有 requestId 时保留可追溯编号', () => {
    const banner = errorBanner(new ApiError('INTERNAL_ERROR', 500, 'req_abc123'))
    expect(banner.key).toBe('ERROR_INTERNAL_ERROR')
    expect(banner.params).toEqual({ requestId: 'req_abc123' })
  })

  it('契约错误码仍走既有文案', () => {
    expect(errorBanner(new ApiError('ORDER_NOT_FOUND', 404)).key).toBe('ERROR_ORDER_NOT_FOUND')
  })
})
