import { type FormEvent, useState } from 'react'
import type { Api } from '../api.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import { askToShare, describeSaveProblem, type Overview, type StockItem } from './meals.ts'
import { Receipt } from './Receipt.tsx'

type Props = { api: Api; overview: Overview; onChanged: () => Promise<void> }

/** The food in the house. */
export function Stock({ api, overview: { isAiSetUp, stock }, onChanged }: Props) {
  const [editing, setEditing] = useState<StockItem | null>(null)
  const [problem, setProblem] = useState('')

  async function markUsedUp({ id, version }: StockItem) {
    setProblem('')
    try {
      await api.post(`/api/meals/stock/${id}/remove`, { version })
    } catch (error) {
      setProblem(describeSaveProblem(error))
    }
    await onChanged()
  }

  if (editing) {
    return (
      <EditStock
        api={api}
        item={editing}
        onClose={() => {
          setEditing(null)
          void onChanged()
        }}
      />
    )
  }
  return (
    <>
      <AddStock api={api} onChanged={onChanged} />
      <Receipt api={api} isAiSetUp={isAiSetUp} onChanged={onChanged} />
      {problem && <p role="alert">{problem}</p>}
      {stock.length === 0 ? (
        <p>Nothing in stock yet.</p>
      ) : (
        <ul className="items" aria-label="Stock">
          {stock.map((item) => (
            <li key={item.id}>
              <span>
                {item.name}
                {item.quantity && ` (${item.quantity})`}
                <small>{item.isPrivate ? 'Private' : `Added by ${item.addedBy}`}</small>
              </span>
              <div className="buttons">
                <button type="button" aria-label={`Edit ${item.name}`} onClick={() => setEditing(item)}>
                  Edit
                </button>
                <button type="button" aria-label={`Used up ${item.name}`} onClick={() => markUsedUp(item)}>
                  Used up
                </button>
              </div>
            </li>
          ))}
        </ul>
      )}
    </>
  )
}

function AddStock({ api, onChanged }: { api: Api; onChanged: () => Promise<void> }) {
  // A new id once anything is typed. Sending the same thing again keeps it, so that a lost
  // answer cannot add it twice, and a change after one is not silently ignored.
  const [draft, setDraft] = useState(() => ({ id: crypto.randomUUID(), name: '', quantity: '', isPrivate: false }))
  const [saving, setSaving] = useState(false)
  const [problem, setProblem] = useState('')

  function change(changes: Partial<typeof draft>) {
    setDraft((before) => ({ ...before, ...changes, id: crypto.randomUUID() }))
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const { id, name, quantity, isPrivate } = draft
    if (!name.trim()) return
    setSaving(true)
    try {
      await api.post('/api/meals/stock', { items: [{ id, name, quantity }], isPrivate })
      setDraft({ id: crypto.randomUUID(), name: '', quantity: '', isPrivate: false })
      setProblem('')
    } catch {
      setProblem('Not added. Check your connection and try again.')
    }
    await onChanged()
    setSaving(false)
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <label>
        Food
        <input required maxLength={100} value={draft.name} onChange={(event) => change({ name: event.target.value })} />
      </label>
      <label>
        Amount (optional)
        <input maxLength={50} value={draft.quantity} onChange={(event) => change({ quantity: event.target.value })} />
      </label>
      <PrivateOption checked={draft.isPrivate} onChange={(isPrivate) => change({ isPrivate })} />
      <button type="submit" disabled={saving}>
        Add food
      </button>
      {problem && <p role="alert">{problem}</p>}
    </form>
  )
}

function EditStock({ api, item, onClose }: { api: Api; item: StockItem; onClose: () => void }) {
  const [name, setName] = useState(item.name)
  const [quantity, setQuantity] = useState(item.quantity ?? '')
  const [isPrivate, setPrivate] = useState(item.isPrivate)
  const [saving, setSaving] = useState(false)
  const [problem, setProblem] = useState('')

  async function submit(event: FormEvent) {
    event.preventDefault()
    if (!name.trim()) return
    if (item.isPrivate && !isPrivate && !window.confirm(askToShare(name.trim()))) return
    setSaving(true)
    try {
      await api.post(`/api/meals/stock/${item.id}`, {
        version: item.version,
        details: { name, quantity, isPrivate },
      })
      onClose()
    } catch (error) {
      setProblem(describeSaveProblem(error))
      setSaving(false)
    }
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <h2>Edit {item.name}</h2>
      <label>
        Food
        <input autoFocus required maxLength={100} value={name} onChange={(event) => setName(event.target.value)} />
      </label>
      <label>
        Amount (optional)
        <input maxLength={50} value={quantity} onChange={(event) => setQuantity(event.target.value)} />
      </label>
      {/* Something shared cannot be made private again. */}
      {item.isPrivate && <PrivateOption checked={isPrivate} onChange={setPrivate} />}
      {problem && <p role="alert">{problem}</p>}
      <div className="choices">
        <button type="submit" disabled={saving}>
          Save
        </button>
        <button type="button" onClick={onClose}>
          Back
        </button>
      </div>
    </form>
  )
}
