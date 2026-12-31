import { type FormEvent, useState } from 'react'
import { type Api, Refused } from '../api.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import { AlreadySaved } from './AlreadySaved.tsx'
import {
  type Draft,
  detailsFrom,
  draftOf,
  FREQUENCIES,
  type Frequency,
  type Overview,
  type Subscription,
} from './subscription.ts'

type Props = {
  api: Api
  /** Missing when adding a new one. */
  subscription?: Subscription
  onClose: () => void
}

/** Adds or edits a subscription. */
export function SubscriptionForm({ api, subscription, onClose }: Props) {
  const [draft, setDraft] = useState(() => draftOf(subscription))
  const [problem, setProblem] = useState('')
  const [saving, setSaving] = useState(false)
  // Stays the same when trying again, so that a lost answer cannot add it twice.
  const [newId, setNewId] = useState(() => crypto.randomUUID())
  const [alreadySaved, setAlreadySaved] = useState<{ currency: string; subscription: Subscription } | null>(null)

  function change(changes: Partial<Draft>) {
    setDraft((before) => ({ ...before, ...changes }))
  }

  /** Shows what an earlier try saved, when its answer was lost and the details were then changed. */
  async function showAlreadySaved() {
    try {
      const { currency, subscriptions } = await api.get<Overview>('/api/subscriptions')
      const saved = subscriptions.find(({ id }) => id === newId)
      if (saved) return setAlreadySaved({ currency, subscription: saved })
      startAgain('The first save had worked, but it is no longer in the list. Press Save to add it again.')
    } catch {
      setAlreadySaved(null)
      setProblem(
        'The first save had worked. What you changed after that was not saved. ' +
          'Check your connection, then press Save to see what is saved.',
      )
    }
  }

  /** Back to what was typed, to add it as a new one. */
  function startAgain(message: string) {
    setNewId(crypto.randomUUID())
    setAlreadySaved(null)
    setProblem(message)
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!draft.name.trim()) {
      setProblem('Enter a name.')
      return
    }
    const question = `Share “${draft.name.trim()}” with everyone? It cannot be made private again.`
    if (subscription?.isPrivate && !draft.isPrivate && !window.confirm(question)) return
    const details = detailsFrom(draft, subscription)
    setSaving(true)
    try {
      await (subscription
        ? api.post(`/api/subscriptions/${subscription.id}`, { version: subscription.version, details })
        : api.post('/api/subscriptions', { id: newId, details }))
      onClose()
    } catch (error) {
      const refused = error instanceof Refused && error.status === 409
      if (refused && !subscription) {
        await showAlreadySaved()
      } else {
        // What was typed stays, so it can be sent again.
        setProblem(
          refused
            ? 'Not saved, because someone else just changed this. Go back to see their version first.'
            : 'Not saved. Check your connection and try again.',
        )
      }
      setSaving(false)
    }
  }

  if (alreadySaved) {
    const { name } = alreadySaved.subscription
    return (
      <AlreadySaved
        api={api}
        {...alreadySaved}
        onChanged={showAlreadySaved}
        onCancelled={() => startAgain(`“${name}” is marked as cancelled. Check the details, then press Save to add it again.`)}
        onClose={onClose}
      />
    )
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <h2>{subscription ? `Edit ${subscription.name}` : 'Add subscription'}</h2>
      <label>
        Name
        <input autoFocus required maxLength={100} value={draft.name} onChange={(event) => change({ name: event.target.value })} />
      </label>
      <label>
        Cost
        <input
          type="number"
          inputMode="decimal"
          required
          min={0}
          max={99_999_999}
          step={0.01}
          value={draft.cost}
          onChange={(event) => change({ cost: event.target.value })}
        />
      </label>
      <label>
        How often
        <select value={draft.frequency} onChange={(event) => change({ frequency: event.target.value as Frequency })}>
          {Object.entries(FREQUENCIES).map(([frequency, { label }]) => (
            <option key={frequency} value={frequency}>
              {label}
            </option>
          ))}
        </select>
      </label>
      <label>
        Next renewal
        <input
          type="date"
          required
          min="2000-01-01"
          max="2100-12-31"
          value={draft.renewal}
          onChange={(event) => change({ renewal: event.target.value })}
        />
      </label>
      <label className="private-option">
        <input type="checkbox" checked={draft.remind} onChange={(event) => change({ remind: event.target.checked })} />
        Remind {draft.isPrivate ? 'me' : 'everyone'} before each renewal
      </label>
      {draft.remind && (
        <label>
          Days before
          <input
            type="number"
            inputMode="numeric"
            required
            min={0}
            max={365}
            value={draft.daysBefore}
            onChange={(event) => change({ daysBefore: event.target.value })}
          />
          <small>Sent at 9:00, or right away if that has passed. It also appears in Reminders.</small>
        </label>
      )}
      {/* Something shared cannot be made private again. */}
      {(!subscription || subscription.isPrivate) && (
        <PrivateOption checked={draft.isPrivate} onChange={(isPrivate) => change({ isPrivate })} />
      )}
      {problem && <p role="alert">{problem}</p>}
      <div className="choices">
        <button type="submit" disabled={saving}>
          Save
        </button>
        <button type="button" onClick={onClose}>
          Back
        </button>
      </div>
    </form>
  )
}
