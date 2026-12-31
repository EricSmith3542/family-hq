import { usePowerSync } from '@powersync/react'
import { type SyntheticEvent, useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import type { Account } from './account.ts'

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

  async function signOutOther(device: Device) {
    const question = `Sign out “${device.name}”, used by ${device.personName}? Its copy of the data is erased, including changes it has not sent.`
    if (!window.confirm(question)) return
    try {
      await api.post(`/api/devices/${device.id}/sign-out`)
      setProblem('')
      await load()
    } catch {
      setProblem('That device was not signed out. Check your connection and try again.')
    }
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
              <button
                type="button"
                aria-label={`Sign out ${device.name}`}
                onClick={() => signOutOther(device)}
              >
                Sign out
              </button>
            )}
          </li>
        ))}
      </ul>
    </details>
  )
}
