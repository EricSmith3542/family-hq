import { useRegisterSW } from 'virtual:pwa-register/react'

/**
 * Saves the page on this device so it opens offline, and offers new versions when
 * they are ready. Built app only.
 */
export function UpdateNotice() {
  const {
    needRefresh: [updateReady],
    updateServiceWorker,
  } = useRegisterSW({
    onRegisteredSW(_url, registration) {
      // Phones often resume an app without reloading it, so look for a new version
      // whenever someone comes back to it.
      document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'visible') registration?.update().catch(() => {})
      })
    },
  })

  if (!updateReady) return null
  return (
    <p role="status" className="notice">
      <span>A new version is ready.</span>
      <button type="button" onClick={() => updateServiceWorker()}>
        Update
      </button>
    </p>
  )
}
