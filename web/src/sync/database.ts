import { type Authenticator, PowerSyncDatabase, WASQLiteVFS } from '@powersync/web'
import type { Account } from '../account/account.ts'
import { uploadWith } from './connection.ts'
import { schema } from './schema.ts'

/** Opens this device's own copy of the data. Works offline. */
export function openDatabase(account: Account) {
  // Ask the browser not to clear the data when space is short. It may say no.
  navigator.storage?.persist?.().catch(() => {})

  return new PowerSyncDatabase({
    schema,
    database: {
      // A separate file each, so one person's data can never appear under another.
      dbFilename: `family-hq-${account.memberId}.db`,
      // The storage PowerSync recommends for Safari. It works in the others too.
      vfs: WASQLiteVFS.OPFSCoopSyncVFS,
    },
  })
}

/** Starts sending and receiving changes, and keeps retrying when offline. */
export async function connect(database: PowerSyncDatabase, authenticator: Authenticator) {
  await database.connect({
    powerSyncEndpoint: window.location.origin,
    authenticator,
    upload: uploadWith(authenticator),
  })
}
