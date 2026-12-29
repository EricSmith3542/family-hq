import type { Api } from '../api.ts'
import type { Person } from '../sync/people.ts'

// A browser has one push address for the whole app, so this remembers which made-up
// person it belongs to. Not needed once each device has one real person.
const OWNER = 'notifications-belong-to'

export function isSupported() {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

export async function isOn(person: Person) {
  if (Notification.permission !== 'granted' || localStorage.getItem(OWNER) !== person) return false
  const registration = await navigator.serviceWorker.getRegistration()
  return Boolean(await registration?.pushManager.getSubscription())
}

/** Call only when someone presses a button. Browsers ignore the question otherwise. */
export async function turnOn(api: Api, person: Person) {
  // Must come first: Safari forgets about the button press after other waiting.
  const permission = await Notification.requestPermission()
  if (permission !== 'granted') throw new NotAllowed()
  await subscribe(api, person)
}

/**
 * Tells the server this device's address again. Browsers sometimes change it, and the
 * server may have been restored from an older backup.
 */
export async function refresh(api: Api, person: Person) {
  if (await isOn(person)) await subscribe(api, person)
}

export async function turnOff(api: Api) {
  localStorage.removeItem(OWNER)
  const registration = await navigator.serviceWorker.getRegistration()
  const subscription = await registration?.pushManager.getSubscription()
  if (!subscription) return
  // Works offline too: the push service then tells our server that this device is gone.
  await subscription.unsubscribe()
  await api.post('/api/notifications/turn-off', { endpoint: subscription.endpoint })
}

export class NotAllowed extends Error {}

async function subscribe(api: Api, person: Person) {
  const registration = await navigator.serviceWorker.getRegistration()
  if (!registration) throw new Error('Notifications need the built app')
  const { publicKey } = await api.get<{ publicKey: string }>('/api/notifications/key')

  let subscription = await registration.pushManager.getSubscription()
  if (subscription && keyOf(subscription) !== publicKey) {
    // Made for a different server database, which could never reach this device.
    await subscription.unsubscribe()
    subscription = null
  }
  subscription ??= await registration.pushManager.subscribe({
    userVisibleOnly: true,
    applicationServerKey: publicKey,
  })
  await api.post('/api/notifications/turn-on', subscription.toJSON())
  localStorage.setItem(OWNER, person)
}

function keyOf(subscription: PushSubscription) {
  const key = new Uint8Array(subscription.options.applicationServerKey ?? new ArrayBuffer(0))
  return btoa(String.fromCharCode(...key))
    .replaceAll('+', '-')
    .replaceAll('/', '_')
    .replaceAll('=', '')
}
