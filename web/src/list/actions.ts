import type { AbstractPowerSyncDatabase } from '@powersync/web'

type Database = Pick<AbstractPowerSyncDatabase, 'execute'>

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

export async function dismissNotice(database: Database, id: string) {
  await database.execute(
    `UPDATE notice SET _deleted = TRUE, _metadata = json_object('changeId', ?, 'seenVersion', 0)
     WHERE id = ?`,
    [crypto.randomUUID(), id],
  )
}
