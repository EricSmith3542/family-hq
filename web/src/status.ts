export type Status = 'checking' | 'working' | 'not working' | 'unknown'

export type SystemStatus = { server: Status; database: Status }

const TIMEOUT_MS = 5000

async function isUp(path: string): Promise<boolean> {
  try {
    const response = await fetch(path, {
      cache: 'no-store',
      signal: AbortSignal.timeout(TIMEOUT_MS),
    })
    if (!response.ok) return false
    const body = await response.json()
    return body.status === 'UP'
  } catch {
    return false
  }
}

export async function checkStatus(): Promise<SystemStatus> {
  const [server, database] = await Promise.all([
    isUp('/actuator/health/liveness'),
    isUp('/actuator/health/database'),
  ])
  // Without the server, there is no way to tell how the database is doing.
  if (!server) return { server: 'not working', database: 'unknown' }
  return { server: 'working', database: database ? 'working' : 'not working' }
}
