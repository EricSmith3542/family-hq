// Decides which ingredients are in stock. Only words are compared, so it is approximate.

/** Taken to be in every kitchen. */
const ASSUMED = ['water', 'salt', 'pepper', 'black', 'and']

function wordsOf(name: string) {
  return name.toLowerCase().match(/[\p{L}\p{N}]+/gu) ?? []
}

/** The word, and what it may be the plural of. */
function forms(word: string) {
  const all = [word]
  if (word.length > 2 && word.endsWith('s') && !word.endsWith('ss')) all.push(word.slice(0, -1))
  if (/(o|ch|sh|ss|x)es$/.test(word)) all.push(word.slice(0, -2))
  if (word.length > 4 && word.endsWith('ies')) all.push(`${word.slice(0, -3)}y`)
  return all
}

const sameWord = (a: string, b: string) => forms(a).some((form) => forms(b).includes(form))

const allIn = (words: string[], others: string[]) => words.every((word) => others.some((other) => sameWord(word, other)))

/** Whether all the words of either name are in the other, such as `rice` and `basmati rice`. */
export function isSameFood(a: string, b: string) {
  const [first, second] = [wordsOf(a), wordsOf(b)]
  return first.length > 0 && second.length > 0 && (allIn(first, second) || allIn(second, first))
}

export function isInStock(ingredient: string, stock: string[]) {
  const words = wordsOf(ingredient)
  const assumed = words.length > 0 && words.every((word) => ASSUMED.includes(word))
  return assumed || stock.some((name) => isSameFood(ingredient, name))
}

export function compare<T extends { name: string }>(ingredients: T[], stock: string[]) {
  return {
    have: ingredients.filter(({ name }) => isInStock(name, stock)),
    missing: ingredients.filter(({ name }) => !isInStock(name, stock)),
  }
}

/** Fewest missing ingredients first, then by title. */
export function byFewestMissing<T extends { title: string; ingredients: { name: string }[] }>(
  recipes: T[],
  stock: string[],
) {
  const missing = (recipe: T) => compare(recipe.ingredients, stock).missing.length
  return [...recipes].sort((a, b) => missing(a) - missing(b) || a.title.localeCompare(b.title))
}
