import { PowerSyncContext } from '@powersync/react'
import type { PowerSyncDatabase } from '@powersync/web'
import { DeletedItems } from './list/DeletedItems.tsx'
import { Notices } from './list/Notices.tsx'
import { SharedList } from './list/SharedList.tsx'
import type { Person } from './sync/people.ts'
import { PrototypeControls } from './sync/PrototypeControls.tsx'
import { SyncStatus } from './sync/SyncStatus.tsx'
import { SystemStatus } from './SystemStatus.tsx'
import { UpdateNotice } from './UpdateNotice.tsx'

export default function App({ database, person }: { database: PowerSyncDatabase; person: Person }) {
  return (
    // Lets every component below reach the database with usePowerSync().
    <PowerSyncContext.Provider value={database}>
      <main>
        <h1>Family HQ</h1>
        <UpdateNotice />
        <PrototypeControls person={person} />
        <SyncStatus />
        <Notices />
        <DeletedItems />
        <SharedList />
        <SystemStatus />
      </main>
    </PowerSyncContext.Provider>
  )
}
