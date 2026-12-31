import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import { NotificationSetting } from '../notifications/NotificationSetting.tsx'
import { PrivateOption } from '../PrivateOption.tsx'
import type { FeatureProps } from '../shell/feature.ts'
import { openReminder, useOpenReminder } from './openReminder.ts'
import { NO_DELAY, secondsIn, type Reminder, UNITS } from './reminder.ts'

/** Prototype reminders, for testing notifications. Unlike the list, they need a connection. */
export function Reminders({ api, account }: FeatureProps) {
  const [reminders, setReminders] = useState<Reminder[] | null>(null)
  const [failed, setFailed] = useState(false)
  const openId = useOpenReminder()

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

  // Again whenever the snooze screen closes, because it may have changed something.
  useEffect(() => {
    if (openId === null) void load()
  }, [load, openId])

  useEffect(() => {
    const whenVisible = () => {
      if (document.visibilityState === 'visible') void load()
    }
    document.addEventListener('visibilitychange', whenVisible)
    return () => document.removeEventListener('visibilitychange', whenVisible)
  }, [load])

  const typed = reminders?.filter(({ isForSubscription }) => !isForSubscription) ?? []
  const forSubscriptions = reminders?.filter(({ isForSubscription }) => isForSubscription) ?? []

  return (
    <>
      <NotificationSetting api={api} account={account} hasReminders={Boolean(reminders?.length)} />
      <AddReminder api={api} onAdded={load} />
      {failed && <p role="alert">Reminders need a connection to the server.</p>}
      <ReminderList reminders={typed} />
      {forSubscriptions.length > 0 && (
        <details className="section">
          <summary>Subscription reminders ({forSubscriptions.length})</summary>
          <ReminderList reminders={forSubscriptions} />
        </details>
      )}
    </>
  )
}

function ReminderList({ reminders }: { reminders: Reminder[] }) {
  return (
    <ul className="items">
      {reminders.map((reminder) => (
        <li key={reminder.id}>
          <span>
            {reminder.title}, {new Date(reminder.dueAt).toLocaleString()}
            <small>{reminder.isPrivate ? 'Private' : `Shared. Added by ${reminder.addedBy}`}</small>
          </span>
          <button type="button" aria-label={`Open ${reminder.title}`} onClick={() => openReminder(reminder.id)}>
            Open
          </button>
        </li>
      ))}
    </ul>
  )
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
