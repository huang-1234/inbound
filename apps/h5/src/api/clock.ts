let offsetMs = 0

export function syncServerTime(serverTime?: number): void {
  if (!serverTime) return
  offsetMs = serverTime - Date.now()
}

export function serverNow(): number {
  return Date.now() + offsetMs
}
