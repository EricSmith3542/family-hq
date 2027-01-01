import { useEffect, useRef, useState } from 'react'
import type { Api } from '../api.ts'
import { DELAYS, describeRepeat, type Reminder } from './reminder.ts'

type Loaded = Reminder | 'loading' | 'gone' | 'failed'

/** Opens when someone taps a notification. */
export function SnoozeScreen({ api, id, onClose }: { api: Api; id: string; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [reminder, setReminder] = useState<Loaded>('loading')
  const [failed, setFailed] = useState(false)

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
          {reminder.repeatEvery && reminder.repeatUnit && (
            <p>
              {describeRepeat(reminder.repeatEvery, reminder.repeatUnit)}. Due{' '}
              {new Date(reminder.dueAt).toLocaleString()}. Done moves it to the next time, and Snooze delays only
              this one.
            </p>
          )}
          {!reminder.isPrivate && (
            <p>Shared: snoozing{reminder.repeatEvery ? ', finishing or stopping' : ' or finishing'} it does so for everyone.</p>
          )}
          <p>Remind {reminder.isPrivate ? 'me' : 'us'} again in:</p>
          <div className="choices">
            {DELAYS.map(({ minutes, label }) => (
              <button key={minutes} type="button" onClick={() => act('snooze', { minutes })}>
                {label}
              </button>
            ))}
          </div>
          <button type="button" onClick={() => act('done', { seenNextAt: reminder.nextAt })}>
            Done
          </button>
          {reminder.repeatEvery && (
            <button type="button" onClick={() => act('stop')}>
              Stop repeating
            </button>
          )}
        </>
      )}
      {failed && <p role="alert">That did not work. Check your connection and try again.</p>}
      <button type="button" onClick={onClose}>
        Close
      </button>
    </dialog>
  )
}
