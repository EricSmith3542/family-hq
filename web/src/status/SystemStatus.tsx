import { useEffect, useState } from 'react'
import { checkStatus, type Status, type SystemStatus as Statuses } from './systemStatus.ts'

const REFRESH_MS = 5000

/** Whether the server and database are working. */
export function SystemStatus() {
  const [status, setStatus] = useState<Statuses>({
    server: 'checking',
    database: 'checking',
  })

  useEffect(() => {
    let stopped = false
    let timer: ReturnType<typeof setTimeout>

    async function refresh() {
      const latest = await checkStatus()
      if (stopped) return
      setStatus(latest)
      timer = setTimeout(refresh, REFRESH_MS)
    }

    refresh()
    return () => {
      stopped = true
      clearTimeout(timer)
    }
  }, [])

  return (
    <dl aria-live="polite">
      <StatusRow name="Server" status={status.server} />
      <StatusRow name="Database" status={status.database} />
    </dl>
  )
}

function StatusRow({ name, status }: { name: string; status: Status }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd data-status={status}>{status}</dd>
    </div>
  )
}
