import { useQuery } from '@powersync/react'
import { useState } from 'react'
import type { Account } from '../account/account.ts'
import type { Api } from '../api.ts'
import { EmailScan } from './EmailScan.tsx'
import {
  FREQUENCY_LABELS,
  formatCost,
  formatDate,
  nextRenewal,
  type Subscription,
  today,
} from './subscription.ts'

type Action = 'confirm' | 'remove' | 'restore' | 'share'

/**
 * What this person pays for, and what others have shared. The table comes from this
 * device's copy, so it can be seen offline. Changing it needs a connection.
 */
export function Subscriptions({ api, account }: { api: Api; account: Account }) {
  const { data, isLoading, error } = useQuery<Subscription>(
    `SELECT s.*, owner.name AS owner_name, remover.name AS removed_by_name
     FROM subscription s
     LEFT JOIN household_member owner ON owner.id = s.owner_id
     LEFT JOIN household_member remover ON remover.id = s.removed_by
     ORDER BY s.name COLLATE NOCASE, s.id`,
  )
  const [failed, setFailed] = useState(false)
  // The version each subscription had when this person last changed it.
  const [changed, setChanged] = useState<Record<string, number>>({})

  /**
   * True until this device receives the result of the last change. Until then, another one
   * would be refused, because it would be based on an old version.
   */
  function isWaiting({ id, version }: Subscription) {
    return changed[id] === version
  }

  async function act(subscription: Subscription, action: Action) {
    setChanged((before) => ({ ...before, [subscription.id]: subscription.version }))
    try {
      await api.post(`/api/subscriptions/${subscription.id}/${action}`, {
        version: subscription.version,
      })
      setFailed(false)
    } catch {
      setChanged((before) => ({ ...before, [subscription.id]: -1 })) // Matches no version.
      setFailed(true)
    }
  }

  function share(subscription: Subscription) {
    const question = `Share “${subscription.name}” with everyone? It cannot be made private again.`
    if (window.confirm(question)) void act(subscription, 'share')
  }

  const removed = data.filter((subscription) => subscription.removed_at)
  const ended = data.filter((subscription) => !subscription.removed_at && !subscription.active)
  const day = today()
  const active = data
    .filter((subscription) => !subscription.removed_at && subscription.active)
    .map((subscription) => ({ subscription, renewal: nextRenewal(subscription, day) }))
    // Soonest first, with unknown dates at the end.
    .sort((a, b) => (a.renewal?.date ?? '9999').localeCompare(b.renewal?.date ?? '9999'))

  return (
    <section aria-labelledby="subscriptions-heading">
      <h2 id="subscriptions-heading">Subscriptions</h2>
      <EmailScan api={api} />
      {error && <p role="alert">This device could not read the subscriptions.</p>}
      {failed && (
        <p role="alert">
          That did not work. Either there is no connection, or it changed a moment ago. Check it and
          try again.
        </p>
      )}
      {!isLoading && !error && active.length === 0 && <p>No subscriptions found yet.</p>}
      {active.length > 0 && (
        <div className="table">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Cost</th>
                <th>Renews</th>
                <th>Next renewal</th>
                <th>Last email</th>
                <th>
                  <span className="hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {active.map(({ subscription, renewal }) => {
                const isMine = subscription.owner_id === account.memberId
                return (
                  <tr key={subscription.id}>
                    <th scope="row">
                      {subscription.name}
                      {!isMine && <small>Shared by {subscription.owner_name}</small>}
                      {isMine && <small>{subscription.private_to ? 'Private' : 'Shared with everyone'}</small>}
                      {!subscription.confirmed_at && <small>Not checked yet</small>}
                    </th>
                    <td>{formatCost(subscription.cost, subscription.currency) ?? 'Unknown'}</td>
                    <td>{subscription.frequency ? FREQUENCY_LABELS[subscription.frequency] : 'Unknown'}</td>
                    <td>
                      {renewal ? formatDate(renewal.date) : 'Unknown'}
                      {renewal?.estimated && <small>Estimated</small>}
                    </td>
                    <td>{formatDate(subscription.last_email_at.slice(0, 10))}</td>
                    <td className="actions">
                      {!subscription.confirmed_at && (
                        <button
                          type="button"
                          aria-label={`${subscription.name} looks right`}
                          disabled={isWaiting(subscription)}
                          onClick={() => act(subscription, 'confirm')}
                        >
                          Looks right
                        </button>
                      )}
                      {subscription.private_to && (
                        <button
                          type="button"
                          aria-label={`Share ${subscription.name}`}
                          disabled={isWaiting(subscription)}
                          onClick={() => share(subscription)}
                        >
                          Share
                        </button>
                      )}
                      <button
                        type="button"
                        aria-label={`Remove ${subscription.name}`}
                        disabled={isWaiting(subscription)}
                        onClick={() => act(subscription, 'remove')}
                      >
                        Remove
                      </button>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
      {ended.length > 0 && (
        <details>
          <summary>Cancelled ({ended.length})</summary>
          <ul className="items">
            {ended.map((subscription) => (
              <li key={subscription.id}>
                {subscription.name}, last email {formatDate(subscription.last_email_at.slice(0, 10))}
              </li>
            ))}
          </ul>
        </details>
      )}
      {removed.length > 0 && (
        <details>
          <summary>Removed ({removed.length})</summary>
          <ul className="items">
            {removed.map((subscription) => (
              <li key={subscription.id}>
                <span>
                  {subscription.name}, removed by {subscription.removed_by_name}
                </span>
                <button
                  type="button"
                  aria-label={`Restore ${subscription.name}`}
                  disabled={isWaiting(subscription)}
                  onClick={() => act(subscription, 'restore')}
                >
                  Restore
                </button>
              </li>
            ))}
          </ul>
        </details>
      )}
    </section>
  )
}
