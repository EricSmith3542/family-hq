/** Who is signed in on this device. Matches SessionController.java. */
export type Account = { memberId: string; name: string; deviceId: string }

/** `ended` means this device was signed out, but its data may not be erased yet. */
type Saved = Account & { ended?: true }

// Only says whose data to open, so the app works offline. It proves nothing to the
// server: that needs the device's key, which is in a cookie this code cannot read.
const KEY = 'account'

export function savedAccount(): Saved | null {
  const saved = localStorage.getItem(KEY)
  return saved ? JSON.parse(saved) : null
}

/** Signs in and reloads the page as that person. Returns what went wrong, if anything. */
export async function signIn(name: string, password: string, deviceName: string) {
  let response: Response
  try {
    response = await fetch('/api/session/sign-in', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, password, deviceName }),
    })
  } catch {
    return 'Could not reach the server. Check your connection and that Tailscale is on.'
  }
  if (response.status === 429) return waitMessage(Number(response.headers.get('Retry-After')))
  if (response.status === 401) return 'That name and password do not match.'
  if (!response.ok) return 'Something went wrong. Try again in a moment.'

  localStorage.setItem(KEY, JSON.stringify(await response.json()))
  window.location.reload()
}

export function waitMessage(seconds: number) {
  const minutes = Math.max(1, Math.ceil(seconds / 60))
  return `Too many wrong passwords. Try again in ${minutes === 1 ? '1 minute' : `${minutes} minutes`}.`
}

/** Remembered before erasing starts, so that closing the app cannot interrupt it. */
export function markEnded(account: Account) {
  localStorage.setItem(KEY, JSON.stringify({ ...account, ended: true }))
}

/** Leaves a newer sign-in alone, in case another tab was quicker. */
export function forgetAccount(account: Account) {
  if (savedAccount()?.deviceId === account.deviceId) localStorage.removeItem(KEY)
}

/** Keeps the app's other tabs in step when one of them signs in or out. */
export function reloadWhenAccountChanges() {
  window.addEventListener('storage', (event) => {
    if (event.key === KEY) window.location.reload()
  })
}

/** A first guess at what to call this device. The person can change it. */
export function deviceNameFrom(userAgent: string) {
  if (/iPhone/.test(userAgent)) return 'iPhone'
  if (/iPad/.test(userAgent)) return 'iPad'
  if (/Android/.test(userAgent)) return 'Android phone'
  const browser = /Edg\//.test(userAgent)
    ? 'Edge'
    : /Chrome\//.test(userAgent)
      ? 'Chrome'
      : /Firefox\//.test(userAgent)
        ? 'Firefox'
        : /Safari\//.test(userAgent)
          ? 'Safari'
          : 'Browser'
  if (/Windows/.test(userAgent)) return `${browser} on Windows`
  if (/Macintosh/.test(userAgent)) return `${browser} on Mac`
  return browser
}
