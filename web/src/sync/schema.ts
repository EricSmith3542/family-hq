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
    private_to: column.text, // the only person who can see it, or null when shared
    added_by: column.text,
    changed_by: column.text,
    changed_at: column.text,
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

/** Everyone's names. */
const household_member = new Table({ name: column.text })

/** Never changed on the device. Changes to these need a connection. */
const subscription = new Table({
  owner_id: column.text,
  private_to: column.text, // as in list_item
  name: column.text,
  cost: column.text, // Kept as text, because SQLite would round it
  currency: column.text,
  frequency: column.text,
  renewal_date: column.text,
  renewal_estimated: column.integer,
  active: column.integer,
  last_email_at: column.text,
  confirmed_at: column.text,
  removed_at: column.text,
  removed_by: column.text,
  version: column.integer,
})

/** Only this device, and only while it is signed in. See SignOutWatcher.tsx. */
const device = new Table({})

export const schema = new Schema({ list_item, notice, household_member, device, subscription })

export type ListItem = { id: string; title: string; done: number; private_to: string | null }

export type Notice = {
  id: string
  kind: 'KEPT' | 'REJECTED' | 'DELETED'
  item_title: string
  other_name: string | null
}
