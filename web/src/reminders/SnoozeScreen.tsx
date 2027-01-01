import { useEffect, useRef, useState } from 'react'
import type { Api } from '../api.ts'
import { DELAYS, type Reminder } from './reminder.ts'

type Loaded = Reminder | 'loading' | 'gone' | 'failed'

/** Opens when someone taps a notification. */
export function SnoozeScreen({ api, id, onClose }: { api: Api; id: string; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [reminder, setReminder] = useState<Loaded>('loading')
  const [failed, setFailed] = useState(false)
  // Kept as text, so that the box can be cleared while typing.
  const [minutes, setMinutes] = useState('5')

  useEffect(() => {
    // A real dialog: the browser handles focus, the Escape key and the page behind it.
    if (!dialog.current?.open) dialog.current?.showModal()
    api
      .get<Reminder[]>('/api/reminders')
      .then((all) => setReminder(all.find((one) => one.id === id) ?? 'gone'))
      .catch(() => setReminder('failed'))
  }, [api, id])

  async function act(path: string, body?: object) {
    try {
      await api.post(`/api/reminders/${id}/${path}`, body)
      onClose()
    } catch {
      setFailed(true)
    }
  }

  return (
    <dialog ref={dialog} onClose={onClose} aria-label="Reminder">
      {reminder === 'loading' && <p>Opening…</p>}
      {reminder === 'gone' && <p>This reminder is already finished.</p>}
      {reminder === 'failed' && <p role="alert">Could not reach the server. Try again when connected.</p>}
      {typeof reminder === 'object' && (
        <>
          <h2>{reminder.title}</h2>
          {!reminder.isPrivate && <p>Shared: snoozing or finishing it does so for everyone.</p>}
          <p>Remind {reminder.isPrivate ? 'me' : 'us'} again in:</p>
          <div className="choices">
            {DELAYS.map(({ minutes, label }) => (
              <button key={minutes} type="button" onClick={() => act('snooze', { minutes })}>
                {label}
              </button>
            ))}
          </div>
          <form
            className="snooze-minutes"
            onSubmit={(event) => {
              event.preventDefault()
              act('snooze', { minutes: Number(minutes) })
            }}
          >
            <label htmlFor="snooze-minutes">Minutes (1 to 30)</label>
            <input
              id="snooze-minutes"
              type="number"
              inputMode="numeric"
              min={1}
              max={30}
              step={1}
              required
              value={minutes}
              onChange={(event) => setMinutes(event.target.value)}
            />
            <button type="submit">Snooze</button>
          </form>
          <button type="button" onClick={() => act('done')}>
            Done
          </button>
        </>
      )}
      {failed && <p role="alert">That did not work. Check your connection and try again.</p>}
      <button type="button" onClick={onClose}>
        Close
      </button>
    </dialog>
  )
}
