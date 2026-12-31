import { useCallback, useEffect, useState } from 'react'
import { Refused } from '../api.ts'
import type { FeatureProps } from '../shell/feature.ts'
import { Stats } from './Stats.tsx'
import { SubscriptionForm } from './SubscriptionForm.tsx'
import { describeReminder, FREQUENCIES, formatCost, formatDate, type Overview, type Subscription } from './subscription.ts'

type View = { show: 'table' } | { show: 'stats' } | { show: 'form'; subscription?: Subscription }

/** What people pay for regularly, entered by hand. Like reminders, it needs a connection. */
export function Subscriptions({ api }: FeatureProps) {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [unreachable, setUnreachable] = useState(false)
  const [problem, setProblem] = useState('')
  const [view, setView] = useState<View>({ show: 'table' })

  const load = useCallback(
    () =>
      api.get<Overview>('/api/subscriptions').then(
        (latest) => {
          setOverview(latest)
          setUnreachable(false)
        },
        () => setUnreachable(true),
      ),
    [api],
  )

  useEffect(() => {
    void load()
    const whenVisible = () => {
      if (document.visibilityState === 'visible') void load()
    }
    document.addEventListener('visibilitychange', whenVisible)
    return () => document.removeEventListener('visibilitychange', whenVisible)
  }, [load])

  function showTable() {
    setProblem('')
    setView({ show: 'table' })
    void load()
  }

  async function cancel({ id, name, version }: Subscription) {
    const question = `Mark “${name}” as cancelled? This removes it and its reminder. It does not cancel it with the company.`
    if (!window.confirm(question)) return
    setProblem('')
    try {
      await api.post(`/api/subscriptions/${id}/cancel`, { version })
    } catch (error) {
      setProblem(
        error instanceof Refused && error.status === 409
          ? `Someone else just changed “${name}”, so it was kept. Check it and try again.`
          : 'That did not work. Check your connection and try again.',
      )
    }
    await load()
  }

  if (view.show === 'form') {
    return <SubscriptionForm api={api} subscription={view.subscription} onClose={showTable} />
  }
  if (!overview) {
    return unreachable ? <p role="alert">Subscriptions need a connection to the server.</p> : null
  }
  if (view.show === 'stats') return <Stats overview={overview} onClose={showTable} />

  const { currency, subscriptions } = overview
  return (
    <>
      <div className="choices">
        <button type="button" onClick={() => setView({ show: 'form' })}>
          Add subscription
        </button>
        {subscriptions.length > 0 && (
          <button type="button" onClick={() => setView({ show: 'stats' })}>
            Stats
          </button>
        )}
      </div>
      {unreachable && <p role="alert">The server cannot be reached, so this may be out of date.</p>}
      {problem && <p role="alert">{problem}</p>}
      {subscriptions.length === 0 ? (
        <p>No subscriptions yet.</p>
      ) : (
        <div className="table">
          <table>
            <thead>
              <tr>
                <th>Name</th>
                <th>Cost</th>
                <th>Next renewal</th>
                <th>
                  <span className="visually-hidden">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {subscriptions.map((subscription) => (
                <tr key={subscription.id}>
                  <th scope="row">
                    {subscription.name}
                    <small>{subscription.isPrivate ? 'Private' : `Added by ${subscription.addedBy}`}</small>
                  </th>
                  <td>
                    {formatCost(subscription.cost, currency)}
                    <small>{FREQUENCIES[subscription.frequency].label}</small>
                  </td>
                  <td>
                    {formatDate(subscription.nextRenewal)}
                    {subscription.remindDaysBefore !== null && (
                      <small>{describeReminder(subscription.remindDaysBefore)}</small>
                    )}
                  </td>
                  <td>
                    <div className="buttons">
                      <button
                        type="button"
                        aria-label={`Edit ${subscription.name}`}
                        onClick={() => setView({ show: 'form', subscription })}
                      >
                        Edit
                      </button>
                      <button
                        type="button"
                        aria-label={`Mark ${subscription.name} as cancelled`}
                        onClick={() => cancel(subscription)}
                      >
                        Mark cancelled
                      </button>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </>
  )
}
