import { useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import type { Account } from '../account/account.ts'
import { isOn, isSupported, NotAllowed, refresh, turnOff, turnOn } from './push.ts'

type Props = { api: Api; account: Account; hasReminders: boolean }

/** Turns notifications on or off for this device. */
export function NotificationSetting({ api, account, hasReminders }: Props) {
  const [on, setOn] = useState<boolean | null>(null)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState('')

  useEffect(() => {
    if (!isSupported()) return
    isOn(account).then(setOn, () => setOn(false))
    refresh(api, account).catch((error) => console.warn('Could not refresh notifications', error))
  }, [api, account])

  if (!isSupported()) {
    return (
      <p>
        This browser cannot show notifications. On iPhone, use Share, then Add to Home Screen, and
        open the app from there.
      </p>
    )
  }

  async function change() {
    setProblem('')
    setBusy(true)
    try {
      await (on ? turnOff(api) : turnOn(api, account))
    } catch (error) {
      console.error('Could not change notifications', error)
      setProblem(
        error instanceof NotAllowed
          ? 'Notifications are blocked for this app. Allow them in your browser or phone settings.'
          : 'That did not work. Check your connection and try again.',
      )
    }
    setOn(await isOn(account))
    setBusy(false)
  }

  return (
    <div>
      <p className="setting">
        <span>Notifications on this device are {on ? 'on' : 'off'}.</span>
        <button type="button" disabled={on === null || busy} onClick={change}>
          {on ? 'Turn off' : 'Turn on'}
        </button>
      </p>
      {on === false && !busy && hasReminders && (
        <p role="alert" className="warning">
          You will not be notified on this device. Press Turn on, then Allow if your browser asks.
        </p>
      )}
      {busy && <p role="status">One moment. The first time can take up to a minute.</p>}
      {problem && <p role="alert">{problem}</p>}
    </div>
  )
}
