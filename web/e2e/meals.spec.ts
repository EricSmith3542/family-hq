import { expect, type Page, test } from '@playwright/test'
import { Device, unique } from './device.ts'

const section = (page: Page, name: 'Stock' | 'Recipes' | 'Ideas') =>
  page.getByRole('navigation', { name: 'Meals sections' }).getByRole('button', { name })

const food = (page: Page, name: string) => page.getByRole('list', { name: 'Stock' }).getByRole('listitem').filter({ hasText: name })

const recipe = (page: Page, title: string) =>
  page.getByRole('listitem').filter({ has: page.getByRole('heading', { name: title }) })

async function addFood(page: Page, name: string, isPrivate = false) {
  await page.getByLabel('Food').fill(name)
  if (isPrivate) await page.getByLabel('Private').check()
  await page.getByRole('button', { name: 'Add food' }).click()
  await expect(food(page, name)).toBeVisible()
}

async function addRecipe(page: Page, title: string, ingredients: string[], isPrivate = false) {
  await page.getByRole('button', { name: 'Add recipe' }).click()
  await page.getByLabel('Title').fill(title)
  for (const [index, name] of ingredients.entries()) {
    if (index > 0) await page.getByRole('button', { name: 'Add ingredient' }).click()
    await page.getByLabel(`Ingredient ${index + 1}`, { exact: true }).fill(name)
  }
  if (isPrivate) await page.getByLabel('Private').check()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(recipe(page, title)).toBeVisible()
}

test('a recipe shows what is missing, and private entries stay hidden', async ({ browser }) => {
  // Names of their own, which share no word with each other.
  const word = (start: string) => unique(start).replaceAll(' ', '')
  const [shared, secret, missing] = [word('flour'), word('saffron'), word('butter')]
  const [title, secretTitle] = [unique('Bake'), unique('Surprise')]

  const alex = await Device.open(browser, 'Alex', '/meals')
  await addFood(alex.page, shared)
  await addFood(alex.page, secret, true)
  await section(alex.page, 'Recipes').click()
  await addRecipe(alex.page, title, [shared, missing])
  await addRecipe(alex.page, secretTitle, [secret], true)
  await expect(recipe(alex.page, title)).toContainText(`You have: ${shared}`)
  await expect(recipe(alex.page, title)).toContainText(`Missing: ${missing}`)
  await expect(recipe(alex.page, secretTitle)).toContainText('Nothing is missing.')

  const sam = await Device.open(browser, 'Sam', '/meals')
  await expect(food(sam.page, shared)).toContainText('Added by Alex')
  await expect(food(sam.page, secret)).toHaveCount(0)
  await section(sam.page, 'Recipes').click()
  await expect(recipe(sam.page, title)).toBeVisible()
  await expect(recipe(sam.page, secretTitle)).toHaveCount(0)

  await section(sam.page, 'Stock').click()
  await sam.page.getByRole('button', { name: `Used up ${shared}` }).click()
  await expect(food(sam.page, shared)).toHaveCount(0)
  await section(sam.page, 'Recipes').click()
  await expect(recipe(sam.page, title)).toContainText(`Missing: ${shared}, ${missing}`)
})

test('without a key, receipts and ideas say they are not set up', async ({ browser }) => {
  const alex = await Device.open(browser, 'Alex', '/meals')
  await expect(alex.page.getByLabel('Add from receipt')).toBeDisabled()
  await expect(alex.page.getByText('Not set up on this server.')).toBeVisible()
  await section(alex.page, 'Ideas').click()
  await expect(alex.page.getByText('Ideas are not set up on this server.')).toBeVisible()
})
