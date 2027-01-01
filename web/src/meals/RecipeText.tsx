import { describeFood, type Food, type Idea } from './meals.ts'

type Props = { recipe: Idea; have: Food[]; missing: Food[] }

/** What you have and lack for a recipe, and how to make it. */
export function RecipeText({ recipe: { ingredients, steps }, have, missing }: Props) {
  const list = (foods: Food[]) => foods.map(describeFood).join(', ')
  return (
    <>
      {ingredients.length === 0 ? (
        <p>No ingredients listed.</p>
      ) : (
        <>
          {have.length > 0 && <p>You have: {list(have)}</p>}
          <p>{missing.length === 0 ? 'Nothing is missing.' : `Missing: ${list(missing)}`}</p>
        </>
      )}
      {steps && (
        <details>
          <summary>Steps</summary>
          <p className="as-typed">{steps}</p>
        </details>
      )}
    </>
  )
}
