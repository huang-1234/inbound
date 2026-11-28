import { useEffect, useMemo, useRef } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ApiError, getEtag, request, setEtag } from './client'
import { useDisplay } from './display'
import { track } from '../telemetry/events'
import type {
  CancelPreview, CancelRequest, CancelResult, CreateOrderRequest, CreateOrderData,
  OrderDetail, QuoteData, QuoteRequest, RefundDetail, TermsDetail,
} from './types'

type WithRequestId<T> = T & { requestId?: string }

export async function createQuote(input: QuoteRequest, signal?: AbortSignal): Promise<QuoteData> {
  const result = await request<QuoteData>('/orders/quotes', { method: 'POST', body: input, signal })
  return result.data
}

export async function createOrder(
  body: CreateOrderRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<WithRequestId<CreateOrderData>> {
  const result = await request<CreateOrderData>('/orders', {
    method: 'POST', body, write: true, idempotencyKey, signal,
  })
  return { ...result.data, requestId: result.requestId }
}

export async function getOrder(
  orderId: string,
  options: { etag?: string; signal?: AbortSignal } = {},
) {
  return request<OrderDetail>(`/orders/${encodeURIComponent(orderId)}`, options)
}

export async function getCancelPreview(orderId: string, signal?: AbortSignal): Promise<CancelPreview> {
  const result = await request<CancelPreview>(`/orders/${encodeURIComponent(orderId)}/cancel-preview`, { signal })
  return result.data
}

export async function cancelOrder(
  orderId: string,
  body: CancelRequest,
  idempotencyKey: string,
  signal?: AbortSignal,
): Promise<WithRequestId<CancelResult>> {
  const result = await request<CancelResult>(`/orders/${encodeURIComponent(orderId)}/cancel`, {
    method: 'POST', body, write: true, idempotencyKey, signal,
  })
  return { ...result.data, requestId: result.requestId }
}

export async function getRefund(refundId: string, signal?: AbortSignal): Promise<RefundDetail> {
  const result = await request<RefundDetail>(`/refunds/${encodeURIComponent(refundId)}`, { signal })
  return result.data
}

export async function getTerms(scene: string, lang: string, signal?: AbortSignal): Promise<TermsDetail> {
  const result = await request<TermsDetail>('/terms', { query: { scene, lang }, signal })
  return result.data
}

export function useOrder(orderId: string) {
  const { lang, tz } = useDisplay()
  const queryClient = useQueryClient()
  const key = useMemo(() => ['order', orderId, lang, tz] as const, [orderId, lang, tz])
  const storageKey = key.join('/')

  return useQuery({
    queryKey: key,
    enabled: Boolean(orderId),
    staleTime: 10_000,
    queryFn: async ({ signal }) => {
      const result = await getOrder(orderId, { etag: getEtag(storageKey), signal })
      if (result.notModified) {
        const cached = queryClient.getQueryData<OrderDetail>(key)
        if (!cached) throw new ApiError('INTERNAL_ERROR', 0)
        return cached
      }
      const cached = queryClient.getQueryData<OrderDetail>(key)
      if (cached && result.data.version < cached.version) {
        track('stale_response_dropped', { entity: 'order' })
        return cached
      }
      setEtag(storageKey, result.etag)
      return result.data
    },
  })
}

export function useCancelPreview(orderId: string) {
  const { lang, tz } = useDisplay()
  const key = useMemo(() => ['cancel-preview', orderId, lang, tz] as const, [orderId, lang, tz])
  return useQuery({
    queryKey: key,
    enabled: Boolean(orderId),
    queryFn: ({ signal }) => getCancelPreview(orderId, signal),
  })
}

export function useRefund(refundId: string, active: boolean) {
  const { lang, tz } = useDisplay()
  const key = useMemo(() => ['refund', refundId, lang, tz] as const, [refundId, lang, tz])
  const startedAt = useRef(Date.now())

  useEffect(() => {
    startedAt.current = Date.now()
  }, [refundId])

  return useQuery({
    queryKey: key,
    enabled: active && Boolean(refundId),
    queryFn: ({ signal }) => getRefund(refundId, signal),
    refetchInterval: () => (Date.now() - startedAt.current < 10 * 60 * 1000 ? 5000 : false),
  })
}
