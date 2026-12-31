import { useState } from 'react'
import { type Api, Refused } from '../api.ts'
import { describeReminder, FREQUENCIES, formatCost, formatDate, type Subscription } from './subscription.ts'

type Props = {
  api: Api
  currency: string
  /** What the server has. */
  subscription: Subscription
  /** Loads it again, after someone else changed it. */
  onChanged: () => Promise<void>
  onCancelled: () => void
  onClose: () => void
}

/**
 * Shown when an earlier try to add a subscription had worked, although its answer was
 * lost, and the details were changed before trying again. Changes nothing by itself.
 */
export function AlreadySaved({ api, currency, subscription, onChanged, onCancelled, onClose }: Props) {
  const { id, name, version, isPrivate, remindDaysBefore } = subscription
  const [problem, setProblem] = useState('')
  const [busy, setBusy] = useState(false)

  async function cancel() {
    const question = `Mark “${name}” as cancelled? This removes it and its reminder for everyone. You can then add it again.`
    if (!window.confirm(question)) return
    setBusy(true)
    try {
      await api.post(`/api/subscriptions/${id}/cancel`, { version })
      onCancelled()
    } catch (error) {
      if (error instanceof Refused && error.status === 409) {
        setProblem(`Someone else just changed “${name}”, so it was kept. Check it and try again.`)
        await onChanged()
      } else {
        setProblem('That did not work. Check your connection and try again.')
      }
      setBusy(false)
    }
  }

  return (
    <>
      <h2>Already added</h2>
      <p role="alert">
        The first save had worked. What you changed after that was not saved. This is what is saved now:
      </p>
      <dl>
        <div>
          <dt>Name</dt>
          <dd>{name}</dd>
        </div>
        <div>
          <dt>Cost</dt>
          <dd>
            {formatCost(subscription.cost, currency)}
            <small>{FREQUENCIES[subscription.frequency].label}</small>
          </dd>
        </div>
        <div>
          <dt>Next renewal</dt>
          <dd>
            {formatDate(subscription.nextRenewal)}
            <small>{remindDaysBefore === null ? 'No reminder' : describeReminder(remindDaysBefore)}</small>
          </dd>
        </div>
        <div>
          <dt>Who can see it</dt>
          <dd>{isPrivate ? 'Private, only you' : 'Shared with everyone'}</dd>
        </div>
      </dl>
      <p>To change it, go back to the list and edit it there.</p>
      {!isPrivate && (
        <p>
          It is shared, and cannot be made private again. If it should be private, mark it as cancelled and add it again.
        </p>
      )}
      {problem && <p role="alert">{problem}</p>}
      <div className="choices">
        <button type="button" onClick={onClose}>
          Back
        </button>
        {!isPrivate && (
          <button type="button" disabled={busy} onClick={cancel}>
            Mark cancelled and add again
          </button>
        )}
      </div>
    </>
  )
}
