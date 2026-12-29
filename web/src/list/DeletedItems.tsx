import { usePowerSync, useQuery } from '@powersync/react'
import type { Notice } from '../sync/schema.ts'
import { dismissNotices, keepItem } from './actions.ts'

/** Lists what other people deleted, so nothing disappears without a chance to keep it. */
export function DeletedItems() {
  const database = usePowerSync()
  const { data: deleted } = useQuery<Notice>(
    `SELECT id, item_title, other_name FROM notice WHERE kind = 'DELETED' ORDER BY created_at, id`,
  )
  if (deleted.length === 0) return null

  return (
    <section aria-label="Deleted items" className="deleted">
      <p role="status">
        {deleted.length === 1 ? '1 item was deleted.' : `${deleted.length} items were deleted.`} Keep
        any you still need.
      </p>
      <ul>
        {deleted.map((notice) => (
          <li key={notice.id}>
            <span>
              “{notice.item_title}”, deleted by {notice.other_name}
            </span>
            <button
              type="button"
              aria-label={`Keep ${notice.item_title}`}
              onClick={() => keepItem(database, notice.id)}
            >
              Keep
            </button>
          </li>
        ))}
      </ul>
      {/* Only the ones on screen, in case another arrives at the same moment. */}
      <button type="button" onClick={() => dismissNotices(database, deleted.map(({ id }) => id))}>
        OK
      </button>
    </section>
  )
}
