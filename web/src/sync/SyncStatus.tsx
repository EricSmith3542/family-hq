import { useQuery, useStatus } from '@powersync/react'

/** Says whether everyone else can see this person's changes yet. */
export function SyncStatus() {
  const status = useStatus()
  // ps_crud is PowerSync's own queue of changes that have not been sent.
  const { data } = useQuery<{ waiting: number }>('SELECT count(*) AS waiting FROM ps_crud')
  // Undefined until this device's database has opened.
  const waiting: number | undefined = data[0]?.waiting

  return (
    <p role="status" aria-label="Sync" data-connected={status.connected}>
      {message(status.connected, waiting, status.uploadError !== undefined)}
    </p>
  )
}

function message(connected: boolean, waiting: number | undefined, failed: boolean) {
  if (waiting === undefined) return 'Opening…'
  const changes = waiting === 1 ? '1 change' : `${waiting} changes`
  if (!connected) {
    return waiting === 0
      ? 'Offline. You can keep making changes.'
      : `Offline. ${changes} saved on this device, waiting to be sent.`
  }
  if (waiting === 0) return 'Up to date.'
  return failed ? `${changes} could not be sent yet. Trying again.` : `Sending ${changes}.`
}
