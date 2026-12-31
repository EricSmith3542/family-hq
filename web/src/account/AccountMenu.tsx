import { usePowerSync } from '@powersync/react'
import { type FormEvent, type SyntheticEvent, useCallback, useEffect, useState } from 'react'
import { type Api, Refused } from '../api.ts'
import { type Account, waitMessage } from './account.ts'

/** Matches Devices.java. */
type Device = {
  id: string
  name: string
  personName: string
  signedInAt: string
  lastUsedAt: string
}

const REFRESH_EVERY_MS = 5_000

type Props = { api: Api; account: Account; onSignedOut: () => void }

/** Who is signed in, and every device in the household that is. */
export function AccountMenu({ api, account, onSignedOut }: Props) {
  const database = usePowerSync()
  const [open, setOpen] = useState(false)
  const [devices, setDevices] = useState<Device[] | null>(null)
  const [listFailed, setListFailed] = useState(false)
  const [problem, setProblem] = useState('')

  const load = useCallback(async () => {
    try {
      setDevices(await api.get<Device[]>('/api/devices'))
      setListFailed(false)
    } catch {
      setListFailed(true)
    }
  }, [api])

  // Devices can come and go while the menu is open. This list is not synced like the
  // rest of the data, so ask for it again.
  useEffect(() => {
    if (!open) return
    const timer = setInterval(() => {
      if (document.visibilityState === 'visible') void load()
    }, REFRESH_EVERY_MS)
    return () => clearInterval(timer)
  }, [open, load])

  function toggle(event: SyntheticEvent<HTMLDetailsElement>) {
    setOpen(event.currentTarget.open)
    setProblem('')
    if (event.currentTarget.open) void load()
  }

  async function signOutThis() {
    const { waiting } = await database.get<{ waiting: number }>(
      'SELECT count(*) AS waiting FROM ps_crud',
    )
    const question =
      waiting === 0
        ? 'Sign out of this device?'
        : 'Some changes on this device have not been sent. Signing out loses them. Sign out anyway?'
    if (!window.confirm(question)) return
    try {
      await api.post('/api/session/sign-out')
    } catch {
      setProblem('Not signed out. This needs a connection.')
      return
    }
    onSignedOut()
  }

  return (
    <details className="account" onToggle={toggle}>
      <summary>
        Signed in as <strong>{account.name}</strong>
      </summary>
      <button type="button" onClick={signOutThis}>
        Sign out of this device
      </button>
      <h2>Signed-in devices</h2>
      <p>If a device is lost or stolen, sign it out here.</p>
      {problem && <p role="alert">{problem}</p>}
      {listFailed && <p role="alert">The list of devices needs a connection.</p>}
      <ul className="items">
        {devices?.map((device) => (
          <li key={device.id}>
            <span>
              {device.name}
              <small>
                {device.personName}, last used {new Date(device.lastUsedAt).toLocaleString()}
              </small>
            </span>
            {device.id === account.deviceId ? (
              <em>This device</em>
            ) : (
              <SignOutOther api={api} device={device} onDone={load} />
            )}
          </li>
        ))}
      </ul>
    </details>
  )
}

/** Asks for the password first, so a stolen device cannot be used to sign out the others. */
function SignOutOther({ api, device, onDone }: { api: Api; device: Device; onDone: () => void }) {
  // What is being typed, or null when nobody has pressed Sign out.
  const [password, setPassword] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState('')

  function close() {
    setPassword(null)
    setProblem('')
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    setBusy(true)
    try {
      await api.post(`/api/devices/${device.id}/sign-out`, { password })
      close()
      onDone()
    } catch (error) {
      setPassword('')
      setProblem(problemFrom(error))
    }
    setBusy(false)
  }

  if (password === null) {
    return (
      <button type="button" aria-label={`Sign out ${device.name}`} onClick={() => setPassword('')}>
        Sign out
      </button>
    )
  }

  return (
    <form className="confirm" aria-label={`Sign out ${device.name}`} onSubmit={submit}>
      <p>Its copy of the data is erased, including changes it has not sent.</p>
      <label>
        Your password
        <input
          autoFocus
          type="password"
          autoComplete="current-password"
          required
          maxLength={200}
          value={password}
          onChange={(event) => setPassword(event.target.value)}
        />
      </label>
      <button type="submit" disabled={busy}>
        Sign out
      </button>
      <button type="button" onClick={close}>
        Cancel
      </button>
      {problem && <p role="alert">{problem}</p>}
    </form>
  )
}

function problemFrom(error: unknown) {
  if (error instanceof Refused && error.status === 403) return 'That is not your password.'
  if (error instanceof Refused && error.status === 429) return waitMessage(error.retryAfterSeconds)
  return 'That device was not signed out. Check your connection and try again.'
}
