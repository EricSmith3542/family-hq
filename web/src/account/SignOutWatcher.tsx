import { useQuery, useStatus } from '@powersync/react'
import type { Authenticator } from '@powersync/web'
import { useEffect } from 'react'

/**
 * Notices within seconds when someone else signs this device out: the server then stops
 * sending its own row. Asking for a new token gets the final word.
 */
export function SignOutWatcher({ authenticator }: { authenticator: Authenticator }) {
  const { hasSynced } = useStatus()
  const { data: rows, isLoading } = useQuery('SELECT id FROM device')
  const missing = hasSynced === true && !isLoading && rows.length === 0

  useEffect(() => {
    if (!missing) return
    authenticator.invalidateCredentials?.()
    authenticator.resolveCredentials({ abort: new AbortController().signal }).catch(() => {})
  }, [missing, authenticator])

  return null
}
