import { track } from '../telemetry/events'

export const URL_LIMIT = 2048

function decode(value: string): string {
  try {
    return decodeURIComponent(value.replace(/\+/g, ' '))
  } catch {
    return value
  }
}

// 按首个 '=' 切分，支持 #/route?x=1；值里含 '=' 不截断。
export function parseQuery(input: string): Record<string, string> {
  const hashIndex = input.indexOf('#')
  let source = ''
  if (hashIndex >= 0) {
    const hash = input.slice(hashIndex)
    if (hash.includes('?')) source = hash.slice(hash.indexOf('?') + 1)
  } else if (input.includes('?')) {
    source = input.slice(input.indexOf('?') + 1)
  } else if (input.includes('=')) {
    source = input
  }
  const result: Record<string, string> = {}
  for (const part of source.split('&')) {
    if (!part) continue
    const index = part.indexOf('=')
    const key = decode(index < 0 ? part : part.slice(0, index))
    const value = index < 0 ? '' : decode(part.slice(index + 1))
    if (key) result[key] = value
  }
  return result
}

export function appendQuery(
  base: string,
  params: Record<string, string | number | undefined | null>,
  keepKeys: string[] = [],
): string {
  const hashIndex = base.indexOf('#')
  const hash = hashIndex >= 0 ? base.slice(hashIndex) : ''
  const before = hashIndex >= 0 ? base.slice(0, hashIndex) : base
  const hashRouter = hash.startsWith('#/')
  const querySource = hashRouter
    ? (hash.includes('?') ? hash.slice(hash.indexOf('?') + 1) : '')
    : before
  const prefix = hashRouter
    ? before + (hash.includes('?') ? hash.slice(0, hash.indexOf('?')) : hash)
    : (before.includes('?') ? before.slice(0, before.indexOf('?')) : before)

  const merged: Record<string, string> = { ...parseQuery(querySource) }
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null || value === '') continue
    merged[key] = String(value)
  }
  let entries = Object.entries(merged)
  if (prefix.length + entries.reduce((size, [key, value]) => size + key.length + value.length + 2, 0) > URL_LIMIT) {
    track('url_too_long', { length: prefix.length + entries.length })
    const keep = new Set(keepKeys)
    entries = entries.filter(([key]) => keep.has(key))
  }
  const query = entries
    .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(value)}`)
    .join('&')
  const result = query ? `${prefix}?${query}` : prefix
  return hashRouter ? result : result + hash
}
