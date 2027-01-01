/// <reference lib="webworker" />
import { cleanupOutdatedCaches, createHandlerBoundToURL, precacheAndRoute } from 'workbox-precaching'
import { NavigationRoute, registerRoute } from 'workbox-routing'

// The browser runs this file separately from the page, even when the app is closed.
// It opens the app offline and shows notifications.
declare const self: ServiceWorkerGlobalScope

// The build replaces __WB_MANIFEST with the list of files to keep on this device.
precacheAndRoute(self.__WB_MANIFEST)
cleanupOutdatedCaches()
// Any address inside the app loads the main page. Requests to the server never do.
registerRoute(
  new NavigationRoute(createHandlerBoundToURL('/index.html'), {
    denylist: [/^\/(actuator|api|sync)\b/],
  }),
)

// Sent by the Update button. Until then, a new version waits.
self.addEventListener('message', (event) => {
  if (event.data?.type === 'SKIP_WAITING') void self.skipWaiting()
})

/** Matches Notification.java. */
type Content = { title: string; body: string; tag: string; url: string }

self.addEventListener('push', (event) => {
  // Always show something: browsers may block apps that receive a push and stay silent.
  const content: Content = event.data?.json() ?? { title: 'Family HQ', body: '', tag: '', url: '/' }
  // The browser may stop this file as soon as the event ends, so ask it to wait.
  event.waitUntil(
    self.registration.showNotification(content.title, {
      body: content.body,
      icon: '/icon-192.png',
      data: content.url,
      ...(content.tag && { tag: content.tag, renotify: true }),
      // Not shown on every device, so tapping the notification does the same.
      ...(reminderIn(content.url) && { actions: [{ action: 'snooze', title: 'Snooze…' }] }),
    } as NotificationOptions),
  )
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  event.waitUntil(open(event.notification.data))
})

/** The reminder that an address opens, if any. */
function reminderIn(path: string) {
  return new URL(path, self.location.origin).searchParams.get('reminder')
}

/** Uses a window that is already open, so nothing typed there is lost. */
async function open(path: string) {
  const url = new URL(path, self.location.origin)
  const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
  const existing = windows[0]
  if (!existing) {
    await self.clients.openWindow(url)
    return
  }
  await existing.focus()
  const id = reminderIn(path)
  existing.postMessage(id ? { type: 'OPEN_REMINDER', id } : { type: 'OPEN_SCREEN', path })
}
