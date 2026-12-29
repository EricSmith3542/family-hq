import { usePowerSync } from '@powersync/react'
import { useState } from 'react'
import { connect } from './database.ts'
import { PEOPLE, type Person } from './people.ts'
import type { PowerSyncDatabase } from '@powersync/web'

/** For trying out the prototype on one computer. Removed when real sign-in arrives. */
export function PrototypeControls({ person }: { person: Person }) {
  const database = usePowerSync() as PowerSyncDatabase
  const [offline, setOffline] = useState(false)

  async function toggle(goOffline: boolean) {
    setOffline(goOffline)
    await (goOffline ? database.disconnect() : connect(database, person))
  }

  return (
    <aside aria-label="Prototype controls">
      <span>
        You are <strong>{person}</strong>. Open as{' '}
        {PEOPLE.filter((other) => other !== person).map((other) => (
          <a key={other} href={`/?as=${other.toLowerCase()}`} target="_blank" rel="noreferrer">
            {other}
          </a>
        ))}
      </span>
      <label>
        <input type="checkbox" checked={offline} onChange={(event) => toggle(event.target.checked)} />
        Pretend to be offline
      </label>
    </aside>
  )
}
