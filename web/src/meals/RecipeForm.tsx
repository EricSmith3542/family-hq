import { type FormEvent, useState } from 'react'
import { type Api, Refused } from '../api.ts'
import { PrivateOption } from '../PrivateOption.tsx'
import {
  askToShare,
  describeSaveProblem,
  detailsFrom,
  draftOf,
  type Idea,
  type Recipe,
  type RecipeDraft,
  type Row,
  rowOf,
} from './meals.ts'

type Props = {
  api: Api
  /** Missing when adding a new one. */
  recipe?: Recipe
  /** A suggestion to fill the form with. */
  idea?: Idea
  onSaved: () => void
  onClose: () => void
}

/** Adds or edits a recipe. */
export function RecipeForm({ api, recipe, idea, onSaved, onClose }: Props) {
  const [draft, setDraft] = useState(() => draftOf(recipe ?? idea))
  // Stays the same when trying again, so that a lost answer cannot add it twice.
  const [newId] = useState(() => crypto.randomUUID())
  const [saving, setSaving] = useState(false)
  const [problem, setProblem] = useState('')

  function change(changes: Partial<RecipeDraft>) {
    setDraft((before) => ({ ...before, ...changes }))
  }

  function changeRow(key: string, changes: Partial<Row>) {
    change({ ingredients: draft.ingredients.map((row) => (row.key === key ? { ...row, ...changes } : row)) })
  }

  async function submit(event: FormEvent) {
    event.preventDefault()
    const details = detailsFrom(draft)
    if (!details.title) {
      setProblem('Enter a title.')
      return
    }
    if (recipe?.isPrivate && !details.isPrivate && !window.confirm(askToShare(details.title))) return
    setSaving(true)
    try {
      await (recipe
        ? api.post(`/api/meals/recipes/${recipe.id}`, { version: recipe.version, details })
        : api.post('/api/meals/recipes', { id: newId, details }))
      onSaved()
    } catch (error) {
      // Adding is only refused when an earlier try did save it.
      setProblem(
        !recipe && error instanceof Refused && error.status === 409
          ? 'An earlier try had saved this recipe. What you changed since was not saved. Go back and edit it there.'
          : describeSaveProblem(error),
      )
      setSaving(false)
    }
  }

  return (
    <form className="stacked" onSubmit={submit}>
      <h2>{recipe ? `Edit ${recipe.title}` : 'Add recipe'}</h2>
      <label>
        Title
        <input autoFocus required maxLength={100} value={draft.title} onChange={(event) => change({ title: event.target.value })} />
      </label>
      <fieldset>
        <legend>Ingredients</legend>
        {draft.ingredients.map((row, index) => (
          <div key={row.key} className="food-row">
            <input
              aria-label={`Ingredient ${index + 1}`}
              placeholder="Ingredient"
              maxLength={100}
              value={row.name}
              onChange={(event) => changeRow(row.key, { name: event.target.value })}
            />
            <input
              className="amount"
              aria-label={`Amount ${index + 1}`}
              placeholder="Amount"
              maxLength={50}
              value={row.quantity}
              onChange={(event) => changeRow(row.key, { quantity: event.target.value })}
            />
            <button
              type="button"
              aria-label={`Remove ingredient ${index + 1}`}
              onClick={() => change({ ingredients: draft.ingredients.filter(({ key }) => key !== row.key) })}
            >
              ×
            </button>
          </div>
        ))}
        <button
          type="button"
          disabled={draft.ingredients.length >= 40}
          onClick={() => change({ ingredients: [...draft.ingredients, rowOf()] })}
        >
          Add ingredient
        </button>
      </fieldset>
      <label>
        Steps
        <textarea rows={8} maxLength={10_000} value={draft.steps} onChange={(event) => change({ steps: event.target.value })} />
      </label>
      {/* Something shared cannot be made private again. */}
      {(!recipe || recipe.isPrivate) && (
        <PrivateOption checked={draft.isPrivate} onChange={(isPrivate) => change({ isPrivate })} />
      )}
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
