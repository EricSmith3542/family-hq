import type { Authenticator, MutationUploader } from '@powersync/web'
import { toChange } from './changes.ts'

const MAX_CHANGES_PER_REQUEST = 200

/** Signs in as a made-up person. Step 4 of the prototype replaces this. */
export function signInAs(person: string): Authenticator {
  let token: string | null = null
  return {
    async resolveCredentials({ abort }) {
      if (token === null) {
        const response = await fetch(`/api/made-up-people/token?name=${encodeURIComponent(person)}`, {
          method: 'POST',
          signal: abort,
        })
        if (!response.ok) throw new Error(`Sign-in failed (${response.status})`)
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

/**
 * Sends this device's changes to the server, oldest first. PowerSync calls this when
 * there is something to send. If it throws, the changes stay on the device and
 * PowerSync tries again a few seconds later.
 */
export function uploadWith(authenticator: Authenticator): MutationUploader {
  return async ({ database, abort }) => {
    const batch = await database.getCrudBatch(MAX_CHANGES_PER_REQUEST)
    if (!batch) return

    const token = await authenticator.resolveCredentials({ abort })
    const response = await fetch('/api/changes', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({
        deviceId: await database.getClientId(),
        changes: batch.crud.map(toChange),
      }),
      signal: abort,
    })
    if (response.status === 401) authenticator.invalidateCredentials?.()
    if (!response.ok) throw new Error(`Could not save changes (${response.status})`)

    // Only now is it safe to remove them from this device's queue.
    await batch.complete()
  }
}
