import { useState } from 'react'
import type { Api } from '../api.ts'
import { byFewestMissing, compare } from './match.ts'
import { describeSaveProblem, type Overview, type Recipe } from './meals.ts'
import { RecipeText } from './RecipeText.tsx'

type Props = {
  api: Api
  overview: Overview
  onChanged: () => Promise<void>
  onAdd: () => void
  onEdit: (recipe: Recipe) => void
}

/** Saved recipes, those needing the least shopping first. */
export function Recipes({ api, overview: { recipes, stock }, onChanged, onAdd, onEdit }: Props) {
  const [problem, setProblem] = useState('')
  const names = stock.map(({ name }) => name)

  async function remove({ id, title, version }: Recipe) {
    if (!window.confirm(`Delete “${title}”?`)) return
    setProblem('')
    try {
      await api.post(`/api/meals/recipes/${id}/delete`, { version })
    } catch (error) {
      setProblem(describeSaveProblem(error))
    }
    await onChanged()
  }

  return (
    <>
      <div className="choices">
        <button type="button" onClick={onAdd}>
          Add recipe
        </button>
      </div>
      {problem && <p role="alert">{problem}</p>}
      {recipes.length === 0 && <p>No recipes yet.</p>}
      <ul className="recipes">
        {byFewestMissing(recipes, names).map((recipe) => (
          <li key={recipe.id} className="section">
            <h2>{recipe.title}</h2>
            <small>{recipe.isPrivate ? 'Private' : `Added by ${recipe.addedBy}`}</small>
            <RecipeText recipe={recipe} {...compare(recipe.ingredients, names)} />
            <div className="choices">
              <button type="button" aria-label={`Edit ${recipe.title}`} onClick={() => onEdit(recipe)}>
                Edit
              </button>
              <button type="button" aria-label={`Delete ${recipe.title}`} onClick={() => remove(recipe)}>
                Delete
              </button>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
