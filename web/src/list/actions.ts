import type { AbstractPowerSyncDatabase } from '@powersync/web'

type Database = Pick<AbstractPowerSyncDatabase, 'execute' | 'writeTransaction'>

// Each action changes this device's copy, so it works offline. PowerSync queues the
// change and sends it when it can. `_metadata` becomes the Note in changes.ts.
//
// `me` is the signed-in person's id. The server decides who really made a change, so
// setting changed_by here only makes the screen right until the server answers.
//
// Reading `version` inside the same statement matters: it records exactly what the
// person had seen.

const NOW = `strftime('%Y-%m-%dT%H:%M:%fZ', 'now')`

export async function addItem(database: Database, me: string, title: string, isPrivate: boolean) {
  await database.execute(
    `INSERT INTO list_item (id, title, done, version, private_to, added_by, changed_by, changed_at, _metadata)
     VALUES (?1, ?2, 0, 0, ?3, ?4, ?4, ${NOW}, json_object('changeId', ?5, 'seenVersion', 0))`,
    [crypto.randomUUID(), title, isPrivate ? me : null, me, crypto.randomUUID()],
  )
}

export async function renameItem(database: Database, me: string, id: string, title: string) {
  await database.execute(
    `UPDATE list_item SET title = ?1, changed_by = ?4, changed_at = ${NOW}, _metadata = json_object(
       'changeId', ?2, 'seenVersion', version, 'fullItem', json_object(
         'title', ?1, 'done', done, 'isPrivate', private_to IS NOT NULL))
     WHERE id = ?3`,
    [title, crypto.randomUUID(), id, me],
  )
}

export async function setDone(database: Database, me: string, id: string, done: boolean) {
  await database.execute(
    `UPDATE list_item SET done = ?1, changed_by = ?4, changed_at = ${NOW}, _metadata = json_object(
       'changeId', ?2, 'seenVersion', version, 'fullItem', json_object(
         'title', title, 'done', ?1, 'isPrivate', private_to IS NOT NULL))
     WHERE id = ?3`,
    [done ? 1 : 0, crypto.randomUUID(), id, me],
  )
}

/** Lets everyone see a private item. There is no way back: see decision 0005. */
export async function shareItem(database: Database, me: string, id: string) {
  await database.execute(
    `UPDATE list_item SET private_to = NULL, changed_by = ?3, changed_at = ${NOW}, _metadata = json_object(
       'changeId', ?1, 'seenVersion', version, 'fullItem', json_object(
         'title', title, 'done', done, 'isPrivate', 0))
     WHERE id = ?2`,
    [crypto.randomUUID(), id, me],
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
export async function keepItem(database: Database, me: string, noticeId: string) {
  await database.writeTransaction(async (tx) => {
    const notice = await tx.getOptional<{ item_id: string | null }>(
      'SELECT item_id FROM notice WHERE id = ?',
      [noticeId],
    )
    if (!notice) return // Already dealt with, perhaps on another device.
    if (!notice.item_id) throw new Error('The details of this item have not arrived')
    await tx.execute(
      `INSERT INTO list_item (id, title, done, version, changed_by, changed_at, _metadata)
       SELECT item_id, item_title, item_done, item_version, ?, ${NOW}, json_object(
         'changeId', ?, 'seenVersion', item_version, 'restore', 1,
         'fullItem', json_object('title', item_title, 'done', item_done, 'isPrivate', 0))
       FROM notice WHERE id = ? AND item_id NOT IN (SELECT id FROM list_item)`,
      [me, crypto.randomUUID(), noticeId],
    )
    await tx.execute(DISMISS, [crypto.randomUUID(), noticeId])
  })
}
