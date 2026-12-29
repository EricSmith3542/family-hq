import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import { goToGoogle, takeGoogleAnswer } from './gmail.ts'

type Schedule = {
  repeats: 'OFF' | 'DAILY' | 'WEEKLY'
  /** Monday is 1. */
  dayOfWeek: number
  timeOfDay: string
  timeZone: string
}

/** Matches EmailScanController.Status. */
type Scan = {
  aiSetUp: boolean
  schedule: Schedule
  nextScanAt: string | null
  running: boolean
  finishedAt: string | null
  lastResult: {
    emailsRead: number
    skipped: number
    found: number
    moreWaiting: boolean
    problem: keyof typeof PROBLEMS | null
  }
}

/** Matches MailboxController.MailboxStatus. */
type Mailbox = { kind: 'GMAIL' | 'MADE_UP' | 'NONE'; address: string | null; canConnect: boolean }

/** Matches EmailScans.Problem. */
const PROBLEMS = {
  AI_NOT_SET_UP: 'No AI is set up to read emails.',
  AI_KEY_REJECTED: 'The AI service did not accept the key.',
  AI_LIMIT_REACHED: 'The AI service’s limit was reached. The rest will be read next time.',
  AI_UNREACHABLE: 'The AI service could not be used. The rest will be read next time.',
  EMAIL_NOT_CONNECTED: 'No email is connected.',
  EMAIL_MUST_RECONNECT: 'Gmail needs your permission again. Connect it again below.',
  EMAIL_UNREACHABLE: 'Your email could not be reached. The rest will be read next time.',
  INTERRUPTED: 'The server stopped during the scan. The rest will be read next time.',
  UNEXPECTED: 'Something went wrong. The server’s log says more.',
}

const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday']

const WHILE_SCANNING_MS = 2_000
const OTHERWISE_MS = 30_000

/** When this person's email is scanned for subscriptions, and how it is going. */
export function EmailScan({ api }: { api: Api }) {
  const [scan, setScan] = useState<Scan | null>(null)
  const [mailbox, setMailbox] = useState<Mailbox | null>(null)
  const [unreachable, setUnreachable] = useState(false)
  const [message, setMessage] = useState<string | null>(null)

  const load = useCallback(
    () =>
      Promise.all([api.get<Scan>('/api/email-scan'), api.get<Mailbox>('/api/email/mailbox')]).then(
        ([latestScan, latestMailbox]) => {
          setScan(latestScan)
          setMailbox(latestMailbox)
          setUnreachable(false)
        },
        () => setUnreachable(true),
      ),
    [api],
  )

  // "Scan now" plans a scan for this moment, so one that is due is about to start.
  const scanning = scan !== null && (scan.running || isDue(scan.nextScanAt))

  useEffect(() => {
    void load()
    const timer = setInterval(load, scanning ? WHILE_SCANNING_MS : OTHERWISE_MS)
    return () => clearInterval(timer)
  }, [load, scanning])

  // Someone has just come back from Google's page.
  useEffect(() => {
    const answer = takeGoogleAnswer()
    if (!answer) return
    const connected =
      answer === 'REFUSED' ? Promise.reject(new Error('Refused')) : api.post('/api/email/google/connect', answer)
    connected.then(load, () =>
      setMessage('Gmail was not connected. Try again, and allow the app to read your email.'),
    )
  }, [api, load])

  /** Runs something the person asked for, then shows the result. */
  async function run(task: () => Promise<void>, failure: string) {
    setMessage(null)
    try {
      await task()
      await load()
    } catch {
      setMessage(failure)
    }
  }

  if (!scan || !mailbox) {
    return unreachable ? <p>Scanning email needs a connection to the server.</p> : null
  }

  return (
    <div className="email-scan">
      <p>
        <span>{describe(mailbox)}</span>
        {mailbox.kind === 'GMAIL' && (
          <button
            type="button"
            onClick={() => run(() => api.post('/api/email/google/disconnect'), 'Gmail is still connected. Try again.')}
          >
            Disconnect
          </button>
        )}
        {mailbox.canConnect && (mailbox.kind !== 'GMAIL' || scan.lastResult.problem === 'EMAIL_MUST_RECONNECT') && (
          <button type="button" onClick={() => run(() => goToGoogle(api), 'Google could not be opened. Try again.')}>
            Connect Gmail
          </button>
        )}
      </p>
      {mailbox.canConnect && mailbox.kind !== 'GMAIL' && (
        <p>There is no real sign-in yet, so connect only a test account.</p>
      )}
      <ScheduleForm
        // Starts again from what was saved, such as from another device.
        key={JSON.stringify(scan.schedule)}
        schedule={scan.schedule}
        onSave={(schedule) => run(() => api.post('/api/email-scan/schedule', schedule), 'The schedule was not saved. Try again.')}
      />
      <p>
        <span role="status" aria-label="Email scan">
          {scanning ? 'Scanning your email…' : lastScan(scan)}
        </span>
        <button
          type="button"
          disabled={scanning || !scan.aiSetUp}
          onClick={() => run(() => api.post('/api/email-scan/start'), 'The scan did not start. Try again.')}
        >
          Scan now
        </button>
      </p>
      {!scanning && scan.nextScanAt && <p>Next scan: {formatTime(scan.nextScanAt)}</p>}
      {!scan.aiSetUp && <p>Scanning needs an AI key. The README says how to add one.</p>}
      {unreachable && <p role="alert">The server cannot be reached, so this may be out of date.</p>}
      {message && <p role="alert">{message}</p>}
    </div>
  )
}

function ScheduleForm({ schedule, onSave }: { schedule: Schedule; onSave: (schedule: Schedule) => void }) {
  const [repeats, setRepeats] = useState(schedule.repeats)
  const [dayOfWeek, setDayOfWeek] = useState(schedule.dayOfWeek)
  const [timeOfDay, setTimeOfDay] = useState(schedule.timeOfDay.slice(0, 5))

  function submit(event: FormEvent) {
    event.preventDefault()
    const { timeZone } = Intl.DateTimeFormat().resolvedOptions()
    onSave({ repeats, dayOfWeek, timeOfDay, timeZone })
  }

  return (
    <form onSubmit={submit}>
      <label>
        Scan email{' '}
        <select value={repeats} onChange={(event) => setRepeats(event.target.value as Schedule['repeats'])}>
          <option value="OFF">only when I ask</option>
          <option value="DAILY">every day</option>
          <option value="WEEKLY">every week</option>
        </select>
      </label>
      {repeats === 'WEEKLY' && (
        <select aria-label="Day" value={dayOfWeek} onChange={(event) => setDayOfWeek(Number(event.target.value))}>
          {DAYS.map((day, index) => (
            <option key={day} value={index + 1}>
              {day}
            </option>
          ))}
        </select>
      )}
      {repeats !== 'OFF' && (
        <input
          type="time"
          aria-label="Time"
          required
          value={timeOfDay}
          onChange={(event) => setTimeOfDay(event.target.value)}
        />
      )}
      <button type="submit">Set schedule</button>
    </form>
  )
}

function isDue(time: string | null) {
  return time !== null && new Date(time).getTime() <= Date.now()
}

function describe({ kind, address }: Mailbox) {
  switch (kind) {
    case 'GMAIL':
      return `Reads ${address}.`
    case 'MADE_UP':
      return 'Reads made-up emails, for trying this out.'
    case 'NONE':
      return 'No email is connected.'
  }
}

function lastScan({ finishedAt, lastResult }: Scan) {
  if (!finishedAt) return 'Not scanned yet.'
  const { emailsRead, skipped, found, moreWaiting, problem } = lastResult
  return [
    `Last scan: ${formatTime(finishedAt)}. Read ${count(emailsRead, 'email')} and found ${count(found, 'new subscription')}.`,
    skipped > 0 && `Could not understand ${count(skipped, 'email')}.`,
    problem && PROBLEMS[problem],
    moreWaiting && !problem && 'There are more emails to read. Scan again to continue.',
  ]
    .filter(Boolean)
    .join(' ')
}

function count(number: number, thing: string) {
  return `${number} ${thing}${number === 1 ? '' : 's'}`
}

function formatTime(time: string) {
  return new Date(time).toLocaleString(undefined, { dateStyle: 'medium', timeStyle: 'short' })
}
