import { PowerSyncContext } from '@powersync/react'
import type { PowerSyncDatabase } from '@powersync/web'
import type { Api } from './api.ts'
import { DeletedItems } from './list/DeletedItems.tsx'
import { Notices } from './list/Notices.tsx'
import { SharedList } from './list/SharedList.tsx'
import { Subscriptions } from './subscriptions/Subscriptions.tsx'
import type { Person } from './sync/people.ts'
import { PrototypeControls } from './sync/PrototypeControls.tsx'
import { SyncStatus } from './sync/SyncStatus.tsx'
import { SystemStatus } from './SystemStatus.tsx'
import { UpdateNotice } from './UpdateNotice.tsx'

type Props = { database: PowerSyncDatabase; api: Api; person: Person }

export default function App({ database, api, person }: Props) {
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
        <Subscriptions api={api} person={person} />
        <SystemStatus />
      </main>
    </PowerSyncContext.Provider>
  )
}
