import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Account } from '../account/account.ts'
import type { Api } from '../api.ts'
import { NotificationSetting } from '../notifications/NotificationSetting.tsx'
import { PrivateOption } from '../PrivateOption.tsx'
import { NO_DELAY, secondsIn, type Reminder, UNITS } from './reminder.ts'
import { SnoozeScreen } from './SnoozeScreen.tsx'

/** Prototype reminders, for testing notifications. Unlike the list, they need a connection. */
export function Reminders({ api, account }: { api: Api; account: Account }) {
  const [reminders, setReminders] = useState<Reminder[] | null>(null)
  const [failed, setFailed] = useState(false)
  const [openId, setOpenId] = useOpenReminder()

  const load = useCallback(
    () =>
      api.get<Reminder[]>('/api/reminders').then(
        (latest) => {
          setReminders(latest)
          setFailed(false)
        },
        () => setFailed(true),
      ),
    [api],
  )

  useEffect(() => {
    void load()
    const whenVisible = () => {
      if (document.visibilityState === 'visible') void load()
    }
    document.addEventListener('visibilitychange', whenVisible)
    return () => document.removeEventListener('visibilitychange', whenVisible)
  }, [load])

  function close() {
    setOpenId(null)
    void load()
  }

  return (
    <section aria-labelledby="reminders-heading">
      {openId && <SnoozeScreen key={openId} api={api} id={openId} onClose={close} />}
      <h2 id="reminders-heading">Reminders</h2>
      <NotificationSetting api={api} account={account} hasReminders={Boolean(reminders?.length)} />
      <AddReminder api={api} onAdded={load} />
      {failed && <p role="alert">Reminders need a connection to the server.</p>}
      <ul className="items">
        {reminders?.map((reminder) => (
          <li key={reminder.id}>
            <span>
              {reminder.title}, {new Date(reminder.dueAt).toLocaleString()}
              <small>{reminder.isPrivate ? 'Private' : `Shared. Added by ${reminder.addedBy}`}</small>
            </span>
            <button type="button" aria-label={`Open ${reminder.title}`} onClick={() => setOpenId(reminder.id)}>
              Open
            </button>
          </li>
        ))}
      </ul>
    </section>
  )
}

/** The reminder whose notification was tapped, from the address or a message. */
function useOpenReminder() {
  const [id, setId] = useState(() => new URLSearchParams(window.location.search).get('reminder'))

  useEffect(() => {
    // Sent by sw.ts when the app was already open.
    const receive = (event: MessageEvent) => {
      if (event.data?.type === 'OPEN_REMINDER') setId(event.data.id)
    }
    navigator.serviceWorker?.addEventListener('message', receive)
    return () => navigator.serviceWorker?.removeEventListener('message', receive)
  }, [])

  function change(next: string | null) {
    setId(next)
    // Otherwise reloading the page would open a finished reminder again.
    const url = new URL(window.location.href)
    url.searchParams.delete('reminder')
    window.history.replaceState(null, '', url)
  }
  return [id, change] as const
}

function AddReminder({ api, onAdded }: { api: Api; onAdded: () => void }) {
  const [title, setTitle] = useState('')
  const [delay, setDelay] = useState(NO_DELAY)
  const [isPrivate, setPrivate] = useState(false)
  const [problem, setProblem] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!title.trim()) return
    const inSeconds = secondsIn(delay)
    if (inSeconds === 0) {
      setProblem('Enter how long until the reminder.')
      return
    }
    try {
      await api.post('/api/reminders', { id: crypto.randomUUID(), title: title.trim(), inSeconds, isPrivate })
      setTitle('')
      setPrivate(false)
      setDelay(NO_DELAY)
      setProblem('')
      onAdded()
    } catch {
      setProblem('Not saved. Try again.') // The text stays, so it can be sent again.
    }
  }

  return (
    <form className="add-reminder" onSubmit={submit}>
      <input
        aria-label="New reminder"
        placeholder="New reminder"
        maxLength={200}
        value={title}
        onChange={(event) => setTitle(event.target.value)}
      />
      <fieldset>
        <legend>Remind me in</legend>
        {UNITS.map(({ unit, label, max }) => (
          <label key={unit}>
            <input
              type="number"
              inputMode="numeric"
              min={0}
              max={max}
              placeholder="0"
              value={delay[unit]}
              onChange={(event) => setDelay({ ...delay, [unit]: event.target.value })}
            />
            {label}
          </label>
        ))}
      </fieldset>
      <PrivateOption checked={isPrivate} onChange={setPrivate} />
      <button type="submit">Remind me</button>
      {problem && <p role="alert">{problem}</p>}
    </form>
  )
}
