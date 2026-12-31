import { formatCost, type Overview, yearlyCost } from './subscription.ts'

/** What everything costs together, and which subscriptions cost the most. */
export function Stats({ overview, onClose }: { overview: Overview; onClose: () => void }) {
  const { currency, subscriptions } = overview
  const costs = subscriptions
    .map((subscription) => ({ ...subscription, yearly: yearlyCost(subscription) }))
    .sort((a, b) => b.yearly - a.yearly)
  const total = costs.reduce((sum, { yearly }) => sum + yearly, 0)

  return (
    <>
      <div className="choices">
        <button type="button" onClick={onClose}>
          Back
        </button>
      </div>
      <h2>Stats</h2>
      <dl>
        <div>
          <dt>Per month</dt>
          <dd>{formatCost(total / 12, currency)}</dd>
        </div>
        <div>
          <dt>Per year</dt>
          <dd>{formatCost(total, currency)}</dd>
        </div>
        <div>
          <dt>Subscriptions</dt>
          <dd>{costs.length}</dd>
        </div>
      </dl>
      {costs.some(({ isPrivate }) => isPrivate) && <p>Includes your private ones, which others do not see.</p>}
      <div className="table">
        <table>
          <thead>
            <tr>
              <th>Most expensive first</th>
              <th>Per month</th>
              <th>Per year</th>
            </tr>
          </thead>
          <tbody>
            {costs.map(({ id, name, yearly }) => (
              <tr key={id}>
                <th scope="row">{name}</th>
                <td>{formatCost(yearly / 12, currency)}</td>
                <td>{formatCost(yearly, currency)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  )
}
