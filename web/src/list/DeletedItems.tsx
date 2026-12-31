import { usePowerSync, useQuery } from '@powersync/react'
import { useState } from 'react'
import type { Notice } from '../sync/schema.ts'
import { dismissNotices, keepItem } from './actions.ts'

/** Lists what other people deleted, so nothing disappears without a chance to keep it. */
export function DeletedItems({ me }: { me: string }) {
  const database = usePowerSync()
  const { data: deleted } = useQuery<Notice>(
    `SELECT id, item_title, other_name FROM notice WHERE kind = 'DELETED' ORDER BY created_at, id`,
  )
  const [failed, setFailed] = useState(false)

  async function keep(noticeId: string) {
    try {
      await keepItem(database, me, noticeId)
      setFailed(false)
    } catch (error) {
      console.error('Could not keep an item', error)
      setFailed(true)
    }
  }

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
              onClick={() => keep(notice.id)}
            >
              Keep
            </button>
          </li>
        ))}
      </ul>
      {failed && <p role="alert">That item could not be kept yet. Try again in a moment.</p>}
      {/* Only the ones on screen, in case another arrives at the same moment. */}
      <button type="button" onClick={() => dismissNotices(database, deleted.map(({ id }) => id))}>
        OK
      </button>
    </section>
  )
}
