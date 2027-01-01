import { type FormEvent, useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import { NotificationSetting } from '../notifications/NotificationSetting.tsx'
import type { FeatureProps } from '../shell/feature.ts'
import {
  describeFailure,
  describeProblem,
  type FeatureRequest,
  isActive,
  MAX_LENGTH,
  type Overview,
  STATUSES,
} from './request.ts'

const CHECK_EVERY = 10_000

/** Asks a bot to add something to the app. Like reminders, it needs a connection. */
export function Requests({ api, account }: FeatureProps) {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [unreachable, setUnreachable] = useState(false)

  const load = useCallback(
    () =>
      api.get<Overview>('/api/requests').then(
        (latest) => {
          setOverview(latest)
          setUnreachable(false)
        },
        () => setUnreachable(true),
      ),
    [api],
  )

  const active = overview?.requests.some(isActive) ?? false
  useEffect(() => {
    void load()
    const whenVisible = () => {
      if (document.visibilityState === 'visible') void load()
    }
    document.addEventListener('visibilitychange', whenVisible)
    const timer = active ? setInterval(whenVisible, CHECK_EVERY) : undefined
    return () => {
      document.removeEventListener('visibilitychange', whenVisible)
      clearInterval(timer)
    }
  }, [load, active])

  if (!overview) {
    return unreachable ? <p role="alert">Requests need a connection to the server.</p> : null
  }
  return (
    <>
      {overview.isSetUp ? (
        <NewRequest api={api} onSent={load} />
      ) : (
        <p role="alert">Requests are not set up on this server yet. The README explains how.</p>
      )}
      {unreachable && <p role="alert">The server cannot be reached, so this may be out of date.</p>}
      <NotificationSetting api={api} account={account} hasReminders={false} />
      <ul className="requests">
        {overview.requests.map((request) => (
          <li key={request.id} className="section">
            <Request api={api} request={request} onChanged={load} />
          </li>
        ))}
      </ul>
    </>
  )
}

function PublicWarning() {
  return (
    <p>
      <strong>This will be public.</strong> Your words are not published, but the feature, the plan and any
      questions made from them are. Leave out names, health, money, addresses and anything else private.
    </p>
  )
}

function NewRequest({ api, onSent }: { api: Api; onSent: () => Promise<void> }) {
  // Kept until it is sent, so that trying again cannot add it twice.
  const [id, setId] = useState(() => crypto.randomUUID())
  const [text, setText] = useState('')
  const [skipQuestions, setSkipQuestions] = useState(false)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!text.trim()) return
    setBusy(true)
    try {
      await api.post('/api/requests', { id, request: text.trim(), skipQuestions })
      setId(crypto.randomUUID())
      setText('')
      setSkipQuestions(false)
      setProblem('')
      await onSent()
    } catch (error) {
      setProblem(describeProblem(error)) // The text stays, so it can be sent again.
    }
    setBusy(false)
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <label>
        What should the app do?
        <textarea rows={5} maxLength={MAX_LENGTH} value={text} onChange={(event) => setText(event.target.value)} />
      </label>
      <label className="private-option">
        <input
          type="checkbox"
          checked={skipQuestions}
          onChange={(event) => setSkipQuestions(event.target.checked)}
        />
        Skip questions and start right away
      </label>
      <PublicWarning />
      <button type="submit" disabled={busy}>
        Send
      </button>
      {problem && <p role="alert">{problem}</p>}
    </form>
  )
}

type RequestProps = { api: Api; request: FeatureRequest; onChanged: () => Promise<void> }

function Request({ api, request, onChanged }: RequestProps) {
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState('')
  const { id, status, title, plan, pullRequest, runUrl, rounds } = request
  const answered = rounds.filter(({ number }) => status !== 'QUESTIONS' || number !== rounds.length)

  async function act(path: string, body?: object) {
    setBusy(true)
    setProblem('')
    try {
      await api.post(`/api/requests/${id}/${path}`, body)
    } catch (error) {
      setProblem(describeProblem(error))
    }
    await onChanged()
    setBusy(false)
  }

  return (
    <>
      <h2>{title ?? 'New request'}</h2>
      <p className="as-typed">{request.request}</p>
      <small>
        Asked by {request.addedBy}, {new Date(request.createdAt).toLocaleString()}
      </small>
      <p>
        <strong>{STATUSES[status]}</strong>
      </p>
      {status === 'FAILED' && <p>{describeFailure(request)}</p>}
      {status === 'QUESTIONS' && (
        <Questions key={rounds.length} round={rounds[rounds.length - 1]} busy={busy} onAnswer={(body) => act('answer', body)} />
      )}
      {(plan || answered.length > 0) && (
        <details>
          <summary>Plan and earlier answers</summary>
          {plan && <p className="as-typed">{plan}</p>}
          {answered.map(({ number, questions, answer }) => (
            <div key={number}>
              <ul>
                {questions.map(({ question }) => (
                  <li key={question}>{question}</li>
                ))}
              </ul>
              <p className="as-typed">{answer ? `Answer: ${answer}` : 'Started without an answer.'}</p>
            </div>
          ))}
        </details>
      )}
      <div className="choices">
        {status === 'FAILED' && (
          <button type="button" disabled={busy} onClick={() => act('retry')}>
            Try again
          </button>
        )}
        {pullRequest && (
          <a href={pullRequest} target="_blank" rel="noreferrer">
            Review the change on GitHub
          </a>
        )}
        {runUrl && !pullRequest && (
          <a href={runUrl} target="_blank" rel="noreferrer">
            See the run on GitHub
          </a>
        )}
      </div>
      {problem && <p role="alert">{problem}</p>}
    </>
  )
}

type QuestionsProps = {
  round: FeatureRequest['rounds'][number]
  busy: boolean
  onAnswer: (body: { round: number; answer?: string; startNow: boolean }) => void
}

function Questions({ round: { number, questions }, busy, onAnswer }: QuestionsProps) {
  const [answer, setAnswer] = useState('')
  const text = answer.trim()

  function submit(event: FormEvent) {
    event.preventDefault()
    if (text) onAnswer({ round: number, answer: text, startNow: false })
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <ol>
        {questions.map(({ question, assumption }) => (
          <li key={question}>
            {question}
            <small>Without an answer: {assumption}</small>
          </li>
        ))}
      </ol>
      <label>
        Your answer
        <textarea rows={4} maxLength={MAX_LENGTH} value={answer} onChange={(event) => setAnswer(event.target.value)} />
      </label>
      <PublicWarning />
      <div className="choices">
        <button type="submit" disabled={busy || !text}>
          Send answer
        </button>
        <button
          type="button"
          disabled={busy}
          onClick={() => onAnswer({ round: number, startNow: true, ...(text && { answer: text }) })}
        >
          Start with what you have
        </button>
      </div>
    </form>
  )
}
