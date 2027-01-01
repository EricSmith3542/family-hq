import { type ChangeEvent, type FormEvent, useState } from 'react'
import type { Api } from '../api.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import { describeAiProblem, type Food, type Row, rowOf } from './meals.ts'
import { shrinkPhoto } from './photo.ts'

type Props = { api: Api; isAiSetUp: boolean; onChanged: () => Promise<void> }

/** A line read from the receipt. Its key is also the id it is saved with. */
type Line = Row & { wanted: boolean }

/** Reads food from a photo of a receipt. Nothing is saved until the person presses Add. */
export function Receipt({ api, isAiSetUp, onChanged }: Props) {
  const [lines, setLines] = useState<Line[] | null>(null)
  const [isPrivate, setPrivate] = useState(false)
  const [busy, setBusy] = useState<'' | 'reading' | 'saving'>('')
  const [problem, setProblem] = useState('')

  async function read(event: ChangeEvent<HTMLInputElement>) {
    const input = event.target
    const file = input.files?.[0]
    if (!file) return
    // So that choosing the same photo again also counts.
    input.value = ''
    setProblem('')
    setBusy('reading')
    let image
    try {
      image = await shrinkPhoto(file)
    } catch {
      setProblem('That picture could not be opened. Try another, such as a JPEG.')
      setBusy('')
      return
    }
    try {
      const { items } = await api.ask<{ items: Food[] }>('/api/meals/receipt', { image })
      setLines(items.map((food) => ({ ...rowOf(food), wanted: true })))
      setPrivate(false)
    } catch (error) {
      setProblem(describeAiProblem(error))
    }
    setBusy('')
  }

  // A new id, so that a change made after a lost answer is not silently ignored.
  function change(index: number, changes: Partial<Line>) {
    setLines((before) =>
      before!.map((line, at) => (at === index ? { ...line, ...changes, key: crypto.randomUUID() } : line)),
    )
  }

  const wanted = lines?.filter((line) => line.wanted && line.name.trim()) ?? []

  async function add(event: FormEvent) {
    event.preventDefault()
    setBusy('saving')
    setProblem('')
    try {
      const items = wanted.map(({ key, name, quantity }) => ({ id: key, name, quantity }))
      await api.post('/api/meals/stock', { items, isPrivate })
      setLines(null)
    } catch {
      setProblem('Not added. Check your connection and try again.')
    }
    await onChanged()
    setBusy('')
  }

  return (
    <section className="section receipt" aria-label="Receipt">
      {lines === null ? (
        <>
          <label>
            Add from receipt
            <input type="file" accept="image/*" disabled={!isAiSetUp || busy !== ''} onChange={read} />
          </label>
          <small>
            {isAiSetUp
              ? 'The photo, including anything else printed on it, is sent to Anthropic to be read. It is not kept here.'
              : 'Not set up on this server. The README explains how.'}
          </small>
          {busy === 'reading' && <p role="status">Reading the receipt. This can take a minute or two.</p>}
        </>
      ) : (
        <form className="stacked" onSubmit={add}>
          <h2>From the receipt</h2>
          <p>{lines.length === 0 ? 'No food was found.' : 'Check each line. Untick what you do not want.'}</p>
          {lines.map((line, index) => (
            // By position, because the key changes while typing.
            <div key={index} className="food-row">
              <input
                type="checkbox"
                aria-label={`Add line ${index + 1}`}
                checked={line.wanted}
                onChange={(event) => change(index, { wanted: event.target.checked })}
              />
              <input
                aria-label={`Food ${index + 1}`}
                maxLength={100}
                value={line.name}
                onChange={(event) => change(index, { name: event.target.value })}
              />
              <input
                className="amount"
                aria-label={`Amount ${index + 1}`}
                placeholder="Amount"
                maxLength={50}
                value={line.quantity}
                onChange={(event) => change(index, { quantity: event.target.value })}
              />
            </div>
          ))}
          {lines.length > 0 && <PrivateOption checked={isPrivate} onChange={setPrivate} />}
          <div className="choices">
            {lines.length > 0 && (
              <button type="submit" disabled={busy !== '' || wanted.length === 0}>
                Add
              </button>
            )}
            <button type="button" onClick={() => setLines(null)}>
              Cancel
            </button>
          </div>
        </form>
      )}
      {problem && <p role="alert">{problem}</p>}
    </section>
  )
}
