import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import { NotificationSetting } from '../notifications/NotificationSetting.tsx'
import { PrivateOption } from '../PrivateOption.tsx'
import type { FeatureProps } from '../shell/feature.ts'
import { openReminder, useOpenReminder } from './openReminder.ts'
import {
  describeRepeat,
  NO_DELAY,
  PRESETS,
  type Reminder,
  REPEAT_UNITS,
  type RepeatUnit,
  secondsIn,
  UNITS,
} from './reminder.ts'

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
            {reminder.repeatEvery && reminder.repeatUnit && (
              <>, {describeRepeat(reminder.repeatEvery, reminder.repeatUnit)}</>
            )}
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
  // 'none', 'custom', or the position of a preset.
  const [repeats, setRepeats] = useState('none')
  const [every, setEvery] = useState('1')
  const [unit, setUnit] = useState<RepeatUnit>('DAYS')
  const [startsAt, setStartsAt] = useState('')
  const [isPrivate, setPrivate] = useState(false)
  const [problem, setProblem] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!title.trim()) return
    let when: { inSeconds: number } | { repeat: object }
    if (repeats === 'none') {
      const inSeconds = secondsIn(delay)
      if (inSeconds === 0) {
        setProblem('Enter how long until the reminder.')
        return
      }
      when = { inSeconds }
    } else {
      const cadence = repeats === 'custom' ? { every: Number(every), unit } : PRESETS[Number(repeats)]
      if (!Number.isInteger(cadence.every) || cadence.every < 1 || cadence.every > 999) {
        setProblem('Enter a whole number from 1 to 999.')
        return
      }
      if (!startsAt) {
        setProblem('Enter when the first reminder is.')
        return
      }
      const year = 365 * 24 * 60 * 60 * 1000
      if (Math.abs(new Date(startsAt).getTime() - Date.now()) > year) {
        setProblem('Choose a first reminder within a year of today.')
        return
      }
      const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone
      when = { repeat: { ...cadence, startsAt, timeZone } }
    }
    try {
      await api.post('/api/reminders', { id: crypto.randomUUID(), title: title.trim(), ...when, isPrivate })
      setTitle('')
      setPrivate(false)
      setDelay(NO_DELAY)
      setRepeats('none')
      setEvery('1')
      setUnit('DAYS')
      setStartsAt('')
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
      <label className="field">
        Repeats
        <select value={repeats} onChange={(event) => setRepeats(event.target.value)}>
          <option value="none">Doesn't repeat</option>
          {PRESETS.map((preset, index) => (
            <option key={index} value={index}>
              {describeRepeat(preset.every, preset.unit)}
            </option>
          ))}
          <option value="custom">Custom</option>
        </select>
      </label>
      {repeats === 'custom' && (
        <div className="field">
          <label htmlFor="repeat-every">Every</label>
          <input
            id="repeat-every"
            type="number"
            inputMode="numeric"
            min={1}
            max={999}
            value={every}
            onChange={(event) => setEvery(event.target.value)}
          />
          <select
            aria-label="Unit of time"
            value={unit}
            onChange={(event) => setUnit(event.target.value as RepeatUnit)}
          >
            {REPEAT_UNITS.map(({ unit, label }) => (
              <option key={unit} value={unit}>
                {label}
              </option>
            ))}
          </select>
        </div>
      )}
      {repeats === 'none' ? (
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
      ) : (
        <label className="field">
          First reminder
          <input type="datetime-local" value={startsAt} onChange={(event) => setStartsAt(event.target.value)} />
        </label>
      )}
      <PrivateOption checked={isPrivate} onChange={setPrivate} />
      <button type="submit">Remind me</button>
      {problem && <p role="alert">{problem}</p>}
    </form>
  )
}
