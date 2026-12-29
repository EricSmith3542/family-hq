import { signInAs } from './sync/connection.ts'
import type { Person } from './sync/people.ts'

/** Makes signed-in requests to the server. For features that need a connection. */
export type Api = {
  get<T>(path: string): Promise<T>
  post(path: string, body?: object): Promise<void>
}

export function apiFor(person: Person): Api {
  const authenticator = signInAs(person)

  async function send(path: string, init: RequestInit, canRetry = true): Promise<Response> {
    const token = await authenticator.resolveCredentials({})
    const response = await fetch(path, {
      ...init,
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    })
    if (response.status === 401 && canRetry) {
      // The token ran out, or the server restarted. Sign in again, once.
      authenticator.invalidateCredentials?.()
      return send(path, init, false)
    }
    if (!response.ok) throw new Error(`${path} answered ${response.status}`)
    return response
  }

  return {
    get: async (path) => (await send(path, {})).json(),
    post: async (path, body = {}) => {
      await send(path, { method: 'POST', body: JSON.stringify(body) })
    },
  }
}
