import { PowerSyncDatabase, WASQLiteVFS } from '@powersync/web'
import { signInAs, uploadWith } from './connection.ts'
import { schema } from './schema.ts'

/** Opens this device's own copy of the data. Works offline. */
export function openDatabase(person: string) {
  // Ask the browser not to clear the data when space is short. It may say no.
  navigator.storage?.persist?.().catch(() => {})

  return new PowerSyncDatabase({
    schema,
    database: {
      // A separate file each, so one browser can stand in for both people.
      dbFilename: `family-hq-${person.toLowerCase()}.db`,
      // The storage PowerSync recommends for Safari. It works in the others too.
      vfs: WASQLiteVFS.OPFSCoopSyncVFS,
    },
  })
}

/** Starts sending and receiving changes, and keeps retrying when offline. */
export async function connect(database: PowerSyncDatabase, person: string) {
  const authenticator = signInAs(person)
  await database.connect({
    powerSyncEndpoint: window.location.origin,
    authenticator,
    upload: uploadWith(authenticator),
  })
}
