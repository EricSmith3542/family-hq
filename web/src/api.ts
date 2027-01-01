import type { Authenticator } from '@powersync/web'

/** Makes signed-in requests to the server. For features that need a connection. */
export type Api = {
  get<T>(path: string): Promise<T>
  post(path: string, body?: object): Promise<void>
  /** A POST whose reply is needed. */
  ask<T>(path: string, body: object): Promise<T>
}

/** The server answered, but refused. */
export class Refused extends Error {
  readonly status: number
  /** How long to wait before trying again, when there is a limit. */
  readonly retryAfterSeconds: number

  constructor(path: string, response: Response) {
    super(`${path} answered ${response.status}`)
    this.status = response.status
    this.retryAfterSeconds = Number(response.headers.get('Retry-After'))
  }
}

export function apiFor(authenticator: Authenticator): Api {
  async function send(path: string, init: RequestInit, canRetry = true): Promise<Response> {
    const token = await authenticator.resolveCredentials({ abort: new AbortController().signal })
    const response = await fetch(path, {
      ...init,
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    })
    if (response.status === 401 && canRetry) {
      // The token ran out, or the server restarted. Sign in again, once.
      authenticator.invalidateCredentials?.()
      return send(path, init, false)
    }
    if (!response.ok) throw new Refused(path, response)
    return response
  }

  return {
    get: async (path) => (await send(path, {})).json(),
    post: async (path, body = {}) => {
      await send(path, { method: 'POST', body: JSON.stringify(body) })
    },
    ask: async (path, body) => (await send(path, { method: 'POST', body: JSON.stringify(body) })).json(),
  }
}
