import { column, Schema, Table } from '@powersync/web'

// The tables kept on this device. The server decides which rows arrive, in
// sync/streams.yaml. Every table also has an `id`.
//
// trackMetadata lets each change carry a note to the server. See changes.ts.
const list_item = new Table(
  {
    title: column.text,
    done: column.integer, // SQLite has no true or false, only 1 or 0
    version: column.integer,
  },
  { trackMetadata: true },
)

const notice = new Table(
  {
    kind: column.text,
    item_title: column.text,
    other_name: column.text,
    created_at: column.text,
    // Only for DELETED: what is needed to bring the item back.
    item_id: column.text,
    item_done: column.integer,
    item_version: column.integer,
  },
  { trackMetadata: true },
)

export const schema = new Schema({ list_item, notice })

export type ListItem = { id: string; title: string; done: number }

export type Notice = {
  id: string
  kind: 'KEPT' | 'REJECTED' | 'DELETED'
  item_title: string
  other_name: string | null
}
