export type TelemetryEvent =
  | 'translation_applied_duration'
  | 'fouc_ms'
  | 'untranslated_node_count'
  | 'translate_error'
  | 'order_submit_code'
  | 'penalty_changed_count'
  | 'idempotency_key_reuse_count'
  | 'url_too_long'
  | 'api_error_code'
  | 'account_switch'
  | 'stale_response_dropped'

const SENSITIVE_KEY = /(docno|passport|name|amount|email|phone|orderno|token|address)/i
let dropped = 0

export function getTelemetryDropCount(): number {
  return dropped
}

export function track(event: TelemetryEvent, fields: Record<string, string | number | boolean> = {}): void {
  const safe: Record<string, string | number | boolean> = {}
  for (const [key, value] of Object.entries(fields)) {
    if (!SENSITIVE_KEY.test(key)) safe[key] = value
  }
  const payload = JSON.stringify({ event, fields: safe })
  const ok = typeof navigator.sendBeacon === 'function'
    ? navigator.sendBeacon('/api/v1/telemetry', payload)
    : false
  if (!ok) {
    dropped += 1
    void fetch('/api/v1/telemetry', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: payload,
      keepalive: true,
    }).catch(() => { dropped += 1 })
  }
}
