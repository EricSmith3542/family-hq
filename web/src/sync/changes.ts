import type { CrudEntry } from '@powersync/web'

/** Sent with every change, so the server can tell what the person had seen. */
export type Note = {
  changeId: string
  seenVersion: number
  /** The whole item after an edit, in case the server no longer has it. */
  fullItem?: { title: string; done: number; isPrivate: number }
  /** Set when an added row is really a deleted item being kept. */
  restore?: 1
}

/** What the server's `POST /api/changes` expects. Matches Change.java. */
export type Change = {
  id: string
  type: 'CREATE' | 'EDIT' | 'DELETE' | 'RESTORE' | 'DISMISS_NOTICE'
  targetId: string
  seenVersion: number
  title?: string
  done?: boolean
  isPrivate?: boolean
  share?: true
  fullItem?: { title: string; done: boolean; isPrivate: boolean }
}

/** Turns one entry from the device's queue into a change for the server. */
export function toChange(entry: CrudEntry): Change {
  if (!entry.metadata) throw new Error(`Change to ${entry.table} has no note`)
  const note: Note = JSON.parse(entry.metadata)
  const base = { id: note.changeId, targetId: entry.id, seenVersion: note.seenVersion }
  const { title, done, private_to } = entry.opData ?? {}
  const fullItem = note.fullItem && {
    title: note.fullItem.title,
    done: note.fullItem.done === 1,
    isPrivate: note.fullItem.isPrivate === 1,
  }
  const fields = {
    ...(title !== undefined && { title }),
    ...(done !== undefined && { done: done === 1 }),
  }

  if (entry.table === 'notice' && entry.op === 'DELETE') return { ...base, type: 'DISMISS_NOTICE' }
  if (entry.table === 'list_item') {
    switch (entry.op) {
      case 'PUT':
        if (note.restore) return { ...base, type: 'RESTORE', fullItem }
        return { ...base, type: 'CREATE', ...fields, isPrivate: Boolean(private_to) }
      case 'PATCH':
        // Items can become shared, but never private.
        return { ...base, type: 'EDIT', ...fields, ...(private_to === null && { share: true }), fullItem }
      case 'DELETE':
        return { ...base, type: 'DELETE' }
    }
  }
  throw new Error(`Cannot send ${entry.op} for ${entry.table}`)
}
