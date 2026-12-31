import { useSyncExternalStore } from 'react'

export const HOME = '/'

/** The address of the open screen, such as `/list`. Follows the Back button too. */
export function usePath() {
  return useSyncExternalStore(subscribe, () => window.location.pathname)
}

function subscribe(onChange: () => void) {
  window.addEventListener('popstate', onChange)
  return () => window.removeEventListener('popstate', onChange)
}

export function goTo(path: string) {
  // Back to Home rather than another copy of it, so that Back then leaves the app, as
  // it does on a phone.
  if (path === HOME && window.history.state?.fromHome) {
    window.history.back()
    return
  }
  const fromHome = window.location.pathname === HOME
  window.history.pushState({ fromHome }, '', path)
  // The browser announces only its own Back and Forward.
  window.dispatchEvent(new PopStateEvent('popstate'))
}
