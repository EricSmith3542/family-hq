import { useEffect, useState } from 'react'
import { checkStatus, type Status, type SystemStatus } from './status.ts'

const REFRESH_MS = 5000

export default function App() {
  const [status, setStatus] = useState<SystemStatus>({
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
    <main>
      <h1>Family HQ</h1>
      <dl aria-live="polite">
        <StatusRow name="Server" status={status.server} />
        <StatusRow name="Database" status={status.database} />
      </dl>
    </main>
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
