import type { Authenticator, PowerSyncDatabase } from '@powersync/web'
import { forgetPushAddress } from '../notifications/push.ts'
import { type Account, forgetAccount, markEnded } from './account.ts'

/**
 * Gets the short-lived tokens that prove who this device belongs to. `onSignedOut` runs
 * if the server says the device is no longer signed in, and never just because it is
 * offline.
 */
export function createAuthenticator(onSignedOut: () => void): Authenticator {
  let token: string | null = null
  return {
    async resolveCredentials({ abort }) {
      if (token === null) {
        const response = await fetch('/api/session/token', { method: 'POST', signal: abort })
        if (response.status === 401) onSignedOut()
        if (!response.ok) throw new Error(`Could not get a token (${response.status})`)
        const body: { token: string } = await response.json()
        token = body.token
      }
      return token
    },
    invalidateCredentials() {
      token = null
    },
  }
}

let erasing: Promise<void> | null = null

/** Erases this person's data from the device, then shows the sign-in page. */
export function eraseDevice(account: Account, database: PowerSyncDatabase) {
  erasing ??= erase(account, database)
  return erasing
}

async function erase(account: Account, database: PowerSyncDatabase) {
  markEnded(account)
  await forgetPushAddress().catch((error) => console.warn('Could not stop notifications', error))
  await database.disconnectAndClear()
  // Clearing only marks the space as free. This removes the old contents too.
  await database.execute('VACUUM').catch((error) => console.warn('Could not compact the data', error))
  await database.close()
  forgetAccount(account)
  window.location.reload()
}
