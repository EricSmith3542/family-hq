import type { Api } from '../api.ts'
import type { Account } from '../account/account.ts'

// Remembers which sign-in this browser's push address was set up for, in case it could
// not be removed when that one ended.
const OWNER = 'notifications-belong-to'

export function isSupported() {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

export async function isOn(account: Account) {
  if (Notification.permission !== 'granted' || localStorage.getItem(OWNER) !== account.deviceId) return false
  const registration = await navigator.serviceWorker.getRegistration()
  return Boolean(await registration?.pushManager.getSubscription())
}

/** Call only when someone presses a button. Browsers ignore the question otherwise. */
export async function turnOn(api: Api, account: Account) {
  // Must come first: Safari forgets about the button press after other waiting.
  const permission = await Notification.requestPermission()
  if (permission !== 'granted') throw new NotAllowed()
  await subscribe(api, account)
}

/**
 * Tells the server this device's address again. Browsers sometimes change it, and the
 * server may have been restored from an older backup.
 */
export async function refresh(api: Api, account: Account) {
  if (await isOn(account)) await subscribe(api, account)
}

export async function turnOff(api: Api) {
  const subscription = await forgetPushAddress()
  if (subscription) await api.post('/api/notifications/turn-off', { endpoint: subscription.endpoint })
}

/** Works offline too: the push service then tells our server that this device is gone. */
export async function forgetPushAddress() {
  localStorage.removeItem(OWNER)
  if (!isSupported()) return null
  const registration = await navigator.serviceWorker.getRegistration()
  const subscription = await registration?.pushManager.getSubscription()
  await subscription?.unsubscribe()
  return subscription ?? null
}

export class NotAllowed extends Error {}

async function subscribe(api: Api, account: Account) {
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
  localStorage.setItem(OWNER, account.deviceId)
}

function keyOf(subscription: PushSubscription) {
  const key = new Uint8Array(subscription.options.applicationServerKey ?? new ArrayBuffer(0))
  return btoa(String.fromCharCode(...key))
    .replaceAll('+', '-')
    .replaceAll('/', '_')
    .replaceAll('=', '')
}
