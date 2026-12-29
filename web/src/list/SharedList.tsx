import { usePowerSync, useQuery } from '@powersync/react'
import { type FormEvent, useState } from 'react'
import type { ListItem } from '../sync/schema.ts'
import { addItem, deleteItem, renameItem, setDone } from './actions.ts'

/** Matches MAX_TITLE_LENGTH in ListItem.java. */
const MAX_TITLE_LENGTH = 500

export function SharedList() {
  // Runs again by itself whenever the list changes on this device.
  const { data: items, isLoading, error } = useQuery<ListItem>(
    'SELECT id, title, done FROM list_item ORDER BY done, title COLLATE NOCASE, id',
  )

  return (
    <section aria-labelledby="list-heading">
      <h2 id="list-heading">Shared list</h2>
      <AddItem />
      {error && <p role="alert">This device could not read the list.</p>}
      {!isLoading && !error && items.length === 0 && <p>Nothing here yet.</p>}
      <ul className="items">
        {items.map((item) => (
          <Row key={item.id} item={item} />
        ))}
      </ul>
    </section>
  )
}

function AddItem() {
  const database = usePowerSync()
  const [title, setTitle] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!title.trim()) return
    await addItem(database, title.trim())
    setTitle('')
  }

  return (
    <form onSubmit={submit}>
      <input
        aria-label="New item"
        placeholder="New item"
        maxLength={MAX_TITLE_LENGTH}
        value={title}
        onChange={(event) => setTitle(event.target.value)}
      />
      <button type="submit">Add</button>
    </form>
  )
}

function Row({ item }: { item: ListItem }) {
  const database = usePowerSync()
  // The text being typed, or null when this item is not being renamed.
  const [draft, setDraft] = useState<string | null>(null)

  async function rename(event: FormEvent) {
    event.preventDefault()
    const title = draft?.trim()
    if (title && title !== item.title) await renameItem(database, item.id, title)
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
          onChange={(event) => setDone(database, item.id, event.target.checked)}
        />
        <span>{item.title}</span>
      </label>
      <button type="button" aria-label={`Rename ${item.title}`} onClick={() => setDraft(item.title)}>
        Rename
      </button>
      <button type="button" aria-label={`Delete ${item.title}`} onClick={() => deleteItem(database, item.id)}>
        Delete
      </button>
    </li>
  )
}
