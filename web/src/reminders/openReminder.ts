import { useSyncExternalStore } from 'react'

// The reminder on the snooze screen. Kept outside any one screen, because a
// notification can be tapped while any of them is open.
let openId = new URLSearchParams(window.location.search).get('reminder')
const listeners = new Set<() => void>()

export function useOpenReminder() {
  return useSyncExternalStore(subscribe, () => openId)
}

function subscribe(listener: () => void) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function openReminder(id: string | null) {
  openId = id
  listeners.forEach((listener) => listener())
}

export function closeReminder() {
  // Otherwise reloading the page would open a finished reminder again.
  const url = new URL(window.location.href)
  url.searchParams.delete('reminder')
  window.history.replaceState(window.history.state, '', url)
  openReminder(null)
}
