import { usePowerSync } from '@powersync/react'
import { useCallback, useState } from 'react'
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

type Props = { api: Api; account: Account; onSignedOut: () => void }

/** Who is signed in, and every device in the household that is. */
export function AccountMenu({ api, account, onSignedOut }: Props) {
  const database = usePowerSync()
  const [devices, setDevices] = useState<Device[] | null>(null)
  const [problem, setProblem] = useState('')

  const load = useCallback(async () => {
    try {
      setDevices(await api.get<Device[]>('/api/devices'))
      setProblem('')
    } catch {
      setProblem('The list of devices needs a connection.')
    }
  }, [api])

  async function signOutOther(device: Device) {
    const question = `Sign out “${device.name}”, used by ${device.personName}? Its copy of the data is erased, including changes it has not sent.`
    if (!window.confirm(question)) return
    try {
      await api.post(`/api/devices/${device.id}/sign-out`)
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
    <details className="account" onToggle={(event) => event.currentTarget.open && load()}>
      <summary>
        Signed in as <strong>{account.name}</strong>
      </summary>
      <button type="button" onClick={signOutThis}>
        Sign out of this device
      </button>
      <h2>Signed-in devices</h2>
      <p>If a device is lost or stolen, sign it out here.</p>
      {problem && <p role="alert">{problem}</p>}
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
