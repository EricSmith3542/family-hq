import { expect, test } from 'vitest'
import { byFewestMissing, compare, isInStock, isSameFood } from './match.ts'

test.each([
  ['Eggs', 'egg'],
  ['tomatoes', 'Tomato'],
  ['strawberries', 'strawberry'],
  ['cookies', 'cookie'],
  ['peaches', 'peach'],
  ['rice', 'Basmati rice'],
  ['chopped tomatoes', 'tomatoes'],
  ['red onion', 'onions, red'],
])('%s and %s are the same food', (first, second) => {
  expect(isSameFood(first, second)).toBe(true)
  expect(isSameFood(second, first)).toBe(true)
})

test.each([
  ['rice', 'ice'],
  ['green beans', 'green peas'],
  ['plan', 'planes'],
  ['milk', ''],
])('%s and %s are not', (first, second) => {
  expect(isSameFood(first, second)).toBe(false)
})

test('water, salt and pepper are assumed to be there', () => {
  for (const name of ['Water', 'salt', 'Salt and black pepper']) expect(isInStock(name, [])).toBe(true)
  expect(isInStock('red pepper', [])).toBe(false)
  expect(isInStock('salted butter', [])).toBe(false)
})

test('splits ingredients into those in stock and those missing', () => {
  const { have, missing } = compare([{ name: 'flour' }, { name: 'eggs' }, { name: 'water' }], ['Egg'])
  expect(have.map(({ name }) => name)).toEqual(['eggs', 'water'])
  expect(missing.map(({ name }) => name)).toEqual(['flour'])
})

test('puts the recipes missing the least first, then by title', () => {
  const recipe = (title: string, ...names: string[]) => ({ title, ingredients: names.map((name) => ({ name })) })
  const recipes = [recipe('Cake', 'flour', 'sugar'), recipe('Toast', 'bread'), recipe('Omelette', 'eggs')]
  expect(byFewestMissing(recipes, ['bread', 'eggs']).map(({ title }) => title)).toEqual(['Omelette', 'Toast', 'Cake'])
})
