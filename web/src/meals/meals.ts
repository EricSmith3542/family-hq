import { Refused } from '../api.ts'

/** Matches Ai.Food. */
export type Food = { name: string; quantity: string | null }

/** Matches MealsController.ListedStock. */
export type StockItem = Food & { id: string; isPrivate: boolean; addedBy: string; version: number }

/** Matches Ai.RecipeIdea. */
export type Idea = { title: string; ingredients: Food[]; steps: string }

/** Matches MealsController.ListedRecipe. */
export type Recipe = Idea & { id: string; isPrivate: boolean; addedBy: string; version: number }

export type Overview = { isAiSetUp: boolean; stock: StockItem[]; recipes: Recipe[] }

/** What is typed about one food. The key tells the rows of a form apart. */
export type Row = { key: string; name: string; quantity: string }

export function rowOf(food?: Food): Row {
  return { key: crypto.randomUUID(), name: food?.name ?? '', quantity: food?.quantity ?? '' }
}

export type RecipeDraft = { title: string; ingredients: Row[]; steps: string; isPrivate: boolean }

/** Starts from a saved recipe, an idea, or nothing. */
export function draftOf(recipe?: Idea & { isPrivate?: boolean }): RecipeDraft {
  return {
    title: recipe?.title ?? '',
    ingredients: recipe?.ingredients.length ? recipe.ingredients.map(rowOf) : [rowOf()],
    steps: recipe?.steps ?? '',
    isPrivate: recipe?.isPrivate ?? false,
  }
}

/** What the server expects. Matches MealsController.RecipeDetails. Empty rows are left out. */
export function detailsFrom(draft: RecipeDraft) {
  return {
    title: draft.title.trim(),
    ingredients: draft.ingredients
      .filter(({ name }) => name.trim())
      .map(({ name, quantity }) => ({ name: name.trim(), quantity: quantity.trim() || null })),
    steps: draft.steps.trim(),
    isPrivate: draft.isPrivate,
  }
}

export const describeFood = ({ name, quantity }: Food) => (quantity ? `${name} (${quantity})` : name)

export const askToShare = (name: string) => `Share “${name}” with everyone? It cannot be made private again.`

/** Why saving or removing something did not work. */
export function describeSaveProblem(error: unknown) {
  if (error instanceof Refused && error.status === 409) {
    return 'Not done, because someone else just changed this. Go back to see their version first.'
  }
  return 'That did not work. Check your connection and try again.'
}

/** Why Claude gave no answer. */
export function describeAiProblem(error: unknown) {
  const status = error instanceof Refused ? error.status : 0
  if (status === 429) return 'You have reached the limit of 30 requests in 24 hours. Try again later.'
  if (status === 502) return 'Claude could not answer. Try again.'
  if (status === 503) return 'This is not set up on this server. The README explains how.'
  return 'That did not work. Check your connection and try again.'
}
