import { type FormEvent, useState } from 'react'
import { type Api, Refused } from '../api.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import { type Draft, detailsFrom, draftOf, FREQUENCIES, type Frequency, type Subscription } from './subscription.ts'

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
  const [newId] = useState(() => crypto.randomUUID())

  function change(changes: Partial<Draft>) {
    setDraft((before) => ({ ...before, ...changes }))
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
      // What was typed stays, so it can be sent again.
      setProblem(
        error instanceof Refused && error.status === 409
          ? 'Not saved, because someone else just changed this. Go back to see their version first.'
          : 'Not saved. Check your connection and try again.',
      )
      setSaving(false)
    }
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
