import { usePowerSync, useQuery } from '@powersync/react'
import type { Notice } from '../sync/schema.ts'
import { dismissNotice } from './actions.ts'

/** Tells this person when their change did not turn out as they expected. */
export function Notices() {
  const database = usePowerSync()
  const { data: notices } = useQuery<Notice>(
    'SELECT id, kind, item_title, other_name FROM notice ORDER BY created_at, id',
  )

  return (
    <div role="status">
      {notices.map((notice) => (
        <p key={notice.id} className="notice">
          <span>{messageFor(notice)}</span>
          <button type="button" onClick={() => dismissNotice(database, notice.id)}>
            OK
          </button>
        </p>
      ))}
    </div>
  )
}

function messageFor({ kind, item_title, other_name }: Notice) {
  return kind === 'KEPT'
    ? `“${item_title}” was kept, because ${other_name} changed it. You can delete it again.`
    : `A change to “${item_title}” could not be saved.`
}
