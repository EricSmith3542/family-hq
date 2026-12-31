import { usePowerSync, useQuery } from '@powersync/react'
import { type FormEvent, useState } from 'react'
import type { ListItem } from '../sync/schema.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import { addItem, deleteItem, renameItem, setDone, shareItem } from './actions.ts'

/** Matches MAX_TITLE_LENGTH in ListItem.java. */
const MAX_TITLE_LENGTH = 500

type Entry = ListItem & {
  changed_at: string | null
  adder: string | null
  changer: string | null
  /** Nobody has changed it since it was added. */
  untouched: number
}

/** Shared items, and this person's private ones. */
export function List({ me }: { me: string }) {
  // Runs again by itself whenever the list changes on this device.
  const { data: items, isLoading, error } = useQuery<Entry>(
    `SELECT item.id, title, done, private_to, changed_at, adder.name AS adder, changer.name AS changer,
       version <= 1 AS untouched
     FROM list_item item
     LEFT JOIN household_member adder ON adder.id = added_by
     LEFT JOIN household_member changer ON changer.id = changed_by
     ORDER BY done, title COLLATE NOCASE, item.id`,
  )

  return (
    <section aria-labelledby="list-heading">
      <h2 id="list-heading">List</h2>
      <AddItem me={me} />
      {error && <p role="alert">This device could not read the list.</p>}
      {!isLoading && !error && items.length === 0 && <p>Nothing here yet.</p>}
      <ul className="items">
        {items.map((item) => (
          <Row key={item.id} me={me} item={item} />
        ))}
      </ul>
    </section>
  )
}

function AddItem({ me }: { me: string }) {
  const database = usePowerSync()
  const [title, setTitle] = useState('')
  const [isPrivate, setPrivate] = useState(false)

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!title.trim()) return
    await addItem(database, me, title.trim(), isPrivate)
    setTitle('')
    setPrivate(false)
  }

  return (
    <form className="add-item" onSubmit={submit}>
      <input
        aria-label="New item"
        placeholder="New item"
        maxLength={MAX_TITLE_LENGTH}
        value={title}
        onChange={(event) => setTitle(event.target.value)}
      />
      <button type="submit">Add</button>
      <PrivateOption checked={isPrivate} onChange={setPrivate} />
    </form>
  )
}

function Row({ me, item }: { me: string; item: Entry }) {
  const database = usePowerSync()
  // The text being typed, or null when this item is not being renamed.
  const [draft, setDraft] = useState<string | null>(null)

  async function rename(event: FormEvent) {
    event.preventDefault()
    const title = draft?.trim()
    if (title && title !== item.title) await renameItem(database, me, item.id, title)
    setDraft(null)
  }

  if (draft !== null) {
    return (
      <li>
        <form onSubmit={rename}>
          <input
            autoFocus
            aria-label={`New name for ${item.title}`}
            maxLength={MAX_TITLE_LENGTH}
            value={draft}
            onChange={(event) => setDraft(event.target.value)}
          />
          <button type="submit">Save</button>
          <button type="button" onClick={() => setDraft(null)}>
            Cancel
          </button>
        </form>
      </li>
    )
  }

  return (
    <li>
      <label>
        <input
          type="checkbox"
          checked={item.done === 1}
          aria-label={item.title}
          onChange={(event) => setDone(database, me, item.id, event.target.checked)}
        />
        <span>
          <span className="title">{item.title}</span>
          <small>{historyOf(item)}</small>
        </span>
      </label>
      {item.private_to !== null && (
        <button
          type="button"
          aria-label={`Share ${item.title}`}
          onClick={() => {
            const question = `Share “${item.title}” with everyone? It cannot be made private again.`
            if (window.confirm(question)) void shareItem(database, me, item.id)
          }}
        >
          Share
        </button>
      )}
      <button type="button" aria-label={`Rename ${item.title}`} onClick={() => setDraft(item.title)}>
        Rename
      </button>
      <button type="button" aria-label={`Delete ${item.title}`} onClick={() => deleteItem(database, item.id)}>
        Delete
      </button>
    </li>
  )
}

/** Such as "Private. Added by Alex, 30/12/2026, 10:15". */
function historyOf({ private_to, untouched, adder, changer, changed_at }: Entry) {
  const parts = private_to === null ? [] : ['Private.']
  if (changer) parts.push(untouched && changer === adder ? 'Added by' : 'Changed by', changer)
  const when = changed_at && new Date(changed_at.replace(' ', 'T')).toLocaleString()
  return parts.join(' ') + (changer && when ? `, ${when}` : '')
}
