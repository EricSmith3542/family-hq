import { PowerSyncContext } from '@powersync/react'
import type { Authenticator, PowerSyncDatabase } from '@powersync/web'
import type { Account } from './account/account.ts'
import { AccountMenu } from './account/AccountMenu.tsx'
import { SignOutWatcher } from './account/SignOutWatcher.tsx'
import type { Api } from './api.ts'
import { DeletedItems } from './list/DeletedItems.tsx'
import { List } from './list/List.tsx'
import { Notices } from './list/Notices.tsx'
import { Reminders } from './reminders/Reminders.tsx'
import { Subscriptions } from './subscriptions/Subscriptions.tsx'
import { SyncStatus } from './sync/SyncStatus.tsx'
import { SystemStatus } from './SystemStatus.tsx'
import { UpdateNotice } from './UpdateNotice.tsx'

type Props = {
  database: PowerSyncDatabase
  api: Api
  account: Account
  authenticator: Authenticator
  onSignedOut: () => void
}

export default function App({ database, api, account, authenticator, onSignedOut }: Props) {
  return (
    // Lets every component below reach the database with usePowerSync().
    <PowerSyncContext.Provider value={database}>
      <SignOutWatcher authenticator={authenticator} />
      <main>
        <h1>Family HQ</h1>
        <UpdateNotice />
        <AccountMenu api={api} account={account} onSignedOut={onSignedOut} />
        <SyncStatus />
        <Notices />
        <DeletedItems me={account.memberId} />
        <List me={account.memberId} />
        <Reminders api={api} account={account} />
        <Subscriptions api={api} account={account} />
        <SystemStatus />
      </main>
    </PowerSyncContext.Provider>
  )
}
