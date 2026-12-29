import type { AbstractPowerSyncDatabase } from '@powersync/web'

type Database = Pick<AbstractPowerSyncDatabase, 'execute' | 'writeTransaction'>

// Each action changes this device's copy, so it works offline. PowerSync queues the
// change and sends it when it can. `_metadata` becomes the Note in changes.ts.
//
// Reading `version` inside the same statement matters: it records exactly what the
// person had seen.

export async function addItem(database: Database, title: string) {
  await database.execute(
    `INSERT INTO list_item (id, title, done, version, _metadata)
     VALUES (?, ?, 0, 0, json_object('changeId', ?, 'seenVersion', 0))`,
    [crypto.randomUUID(), title, crypto.randomUUID()],
  )
}

export async function renameItem(database: Database, id: string, title: string) {
  await database.execute(
    `UPDATE list_item SET title = ?1, _metadata = json_object(
       'changeId', ?2, 'seenVersion', version, 'fullItem', json_object('title', ?1, 'done', done))
     WHERE id = ?3`,
    [title, crypto.randomUUID(), id],
  )
}

export async function setDone(database: Database, id: string, done: boolean) {
  await database.execute(
    `UPDATE list_item SET done = ?1, _metadata = json_object(
       'changeId', ?2, 'seenVersion', version, 'fullItem', json_object('title', title, 'done', ?1))
     WHERE id = ?3`,
    [done ? 1 : 0, crypto.randomUUID(), id],
  )
}

// Setting `_deleted` is PowerSync's way to delete a row and attach a note.
export async function deleteItem(database: Database, id: string) {
  await database.execute(
    `UPDATE list_item SET _deleted = TRUE,
       _metadata = json_object('changeId', ?, 'seenVersion', version)
     WHERE id = ?`,
    [crypto.randomUUID(), id],
  )
}

const DISMISS = `UPDATE notice SET _deleted = TRUE,
  _metadata = json_object('changeId', ?, 'seenVersion', 0) WHERE id = ?`

export async function dismissNotices(database: Database, ids: string[]) {
  await database.writeTransaction(async (tx) => {
    for (const id of ids) await tx.execute(DISMISS, [crypto.randomUUID(), id])
  })
}

/**
 * Keeps an item that someone else deleted. It returns to this device's list at once,
 * with the same id, so the server knows which item to bring back.
 *
 * Fails, and leaves the message in place, if the item's details have not arrived.
 */
export async function keepItem(database: Database, noticeId: string) {
  await database.writeTransaction(async (tx) => {
    const notice = await tx.getOptional<{ item_id: string | null }>(
      'SELECT item_id FROM notice WHERE id = ?',
      [noticeId],
    )
    if (!notice) return // Already dealt with, perhaps on another device.
    if (!notice.item_id) throw new Error('The details of this item have not arrived')
    await tx.execute(
      `INSERT INTO list_item (id, title, done, version, _metadata)
       SELECT item_id, item_title, item_done, item_version, json_object(
         'changeId', ?, 'seenVersion', item_version, 'restore', 1,
         'fullItem', json_object('title', item_title, 'done', item_done))
       FROM notice WHERE id = ? AND item_id NOT IN (SELECT id FROM list_item)`,
      [crypto.randomUUID(), noticeId],
    )
    await tx.execute(DISMISS, [crypto.randomUUID(), noticeId])
  })
}
