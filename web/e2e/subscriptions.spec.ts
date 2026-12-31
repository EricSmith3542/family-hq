import { expect, type Page, test } from '@playwright/test'
import { Device, sql, unique } from './device.ts'

/** A date some days from now, as YYYY-MM-DD, in this computer's time zone. */
function daysFromNow(days: number) {
  const date = new Date()
  date.setDate(date.getDate() + days)
  return date.toLocaleDateString('sv') // Sweden writes dates this way.
}

const row = (page: Page, name: string) => page.getByRole('row').filter({ hasText: name })

type Entry = { name: string; cost: string; often?: string; renewal?: string; daysBefore?: string; isPrivate?: boolean }

async function add(page: Page, { name, cost, often = 'Every month', renewal = daysFromNow(20), daysBefore, isPrivate }: Entry) {
  await page.getByRole('button', { name: 'Add subscription' }).click()
  await page.getByLabel('Name').fill(name)
  await page.getByLabel('Cost').fill(cost)
  await page.getByLabel('How often').selectOption(often)
  await page.getByLabel('Next renewal').fill(renewal)
  if (daysBefore) {
    await page.getByLabel(/^Remind/).check()
    await page.getByLabel('Days before').fill(daysBefore)
  }
  if (isPrivate) await page.getByLabel('Private').check()
  await page.getByRole('button', { name: 'Save' }).click()
  await expect(row(page, name)).toBeVisible()
}

/** The total on the stats screen, in cents. */
async function total(page: Page, period: 'Per month' | 'Per year') {
  const text = await page.locator('dl > div').filter({ hasText: period }).locator('dd').innerText()
  return Number(text.replace(/\D/g, ''))
}

test('a subscription is added, reminds everyone, is edited, and is cancelled', async ({ browser }) => {
  const name = unique('Streamly')
  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  await add(alex.page, { name, cost: '15.99', daysBefore: '5' })
  await expect(row(alex.page, name)).toContainText('$15.99')
  await expect(row(alex.page, name)).toContainText('Every month')
  await expect(row(alex.page, name)).toContainText('Reminder 5 days before')

  // At 9:00 in the browser's time zone, whatever the server's is.
  const dueAt = new Date(`${daysFromNow(15)}T09:00:00`).toISOString()
  expect(sql(`SELECT due_at = '${dueAt}' FROM reminder WHERE title LIKE '${name} renews on %'`)).toBe('t')

  const sam = await Device.open(browser, 'Sam', '/reminders')
  // In a section of its own, closed at first. A reminder someone typed stays outside it.
  const typed = unique('Bins')
  await sam.page.getByLabel('New reminder').fill(typed)
  await sam.page.getByLabel('Minutes').fill('30')
  await sam.page.getByLabel('Private').check()
  await sam.page.getByRole('button', { name: 'Remind me' }).click()
  const section = sam.page.getByRole('group').filter({ hasText: 'Subscription reminders' })
  const reminder = sam.page.getByText(`${name} renews on`)
  await expect(sam.page.getByText(typed)).toBeVisible()
  await expect(section).toBeVisible()
  await expect(reminder).toBeHidden()
  await section.getByText('Subscription reminders').click()
  await expect(reminder).toBeVisible()
  await expect(section.getByText(name)).toHaveCount(1)
  await expect(section.getByText(typed)).toHaveCount(0)
  await sam.page.getByRole('button', { name: `Open ${name}` }).click()
  await expect(sam.page.getByRole('dialog').getByRole('heading')).toContainText(name)
  await sam.page.getByRole('button', { name: 'Close' }).click()
  await expect(reminder).toBeVisible()
  await sam.goHome()
  await sam.icon('Subscriptions').click()
  await expect(row(sam.page, name)).toContainText('Added by Alex')

  await sam.page.getByRole('button', { name: `Edit ${name}` }).click()
  await expect(sam.page.getByLabel('Next renewal')).toHaveValue(daysFromNow(20))
  await sam.page.getByLabel('Cost').fill('17.99')
  await sam.page.getByRole('button', { name: 'Save' }).click()
  await expect(row(sam.page, name)).toContainText('$17.99')

  // Alex still sees the old cost, so is asked to look again rather than cancelling it.
  alex.page.on('dialog', (dialog) => dialog.accept())
  await alex.page.getByRole('button', { name: `Mark ${name} as cancelled` }).click()
  await expect(alex.page.getByRole('alert')).toContainText('Someone else just changed')
  await expect(row(alex.page, name)).toContainText('$17.99')
  await alex.page.getByRole('button', { name: `Mark ${name} as cancelled` }).click()
  await expect(row(alex.page, name)).toHaveCount(0)
  await alex.goHome()
  await alex.icon(/^Reminders/).click()
  await expect(alex.page.getByLabel('New reminder')).toBeVisible()
  await expect(alex.page.getByText(name)).toHaveCount(0)
})

test('stats add everything up, and private ones stay private', async ({ browser }) => {
  const [weekly, yearly] = [unique('Papers'), unique('Domain')]
  const sam = await Device.open(browser, 'Sam', '/subscriptions')
  // Sam's own private ones, so that other tests cannot change the difference they make.
  await add(sam.page, { name: weekly, cost: '10', often: 'Every week', isPrivate: true })
  await add(sam.page, { name: yearly, cost: '120', often: 'Every year', isPrivate: true })
  await sam.page.getByRole('button', { name: 'Stats' }).click()

  await expect(row(sam.page, weekly)).toContainText('$43.33')
  await expect(row(sam.page, weekly)).toContainText('$520.00')
  await expect(row(sam.page, yearly)).toContainText('$10.00')
  await expect(sam.page.getByText('Includes your private ones')).toBeVisible()
  // Per month is a twelfth of per year, to the nearest cent.
  const perYear = await total(sam.page, 'Per year')
  expect(perYear).toBeGreaterThanOrEqual(64_000)
  expect(Math.abs((await total(sam.page, 'Per month')) - perYear / 12)).toBeLessThanOrEqual(0.51)

  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  await expect(alex.page.getByRole('button', { name: 'Add subscription' })).toBeVisible()
  await expect(row(alex.page, weekly)).toHaveCount(0)

  sam.page.on('dialog', (dialog) => dialog.accept())
  await sam.page.getByRole('button', { name: 'Back' }).click()
  await sam.page.getByRole('button', { name: `Edit ${weekly}` }).click()
  await sam.page.getByLabel('Private').uncheck()
  await sam.page.getByRole('button', { name: 'Save' }).click()
  await expect(row(sam.page, weekly)).toContainText('Added by Sam')
  await alex.page.reload()
  await expect(row(alex.page, weekly)).toBeVisible()
  await expect(row(alex.page, yearly)).toHaveCount(0)
})

test('without a connection, what was typed stays', async ({ browser }) => {
  const name = unique('Offline')
  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  await alex.page.getByRole('button', { name: 'Add subscription' }).click()
  await alex.page.getByLabel('Name').fill(name)
  await alex.page.getByLabel('Cost').fill('5')
  await alex.page.getByLabel('Next renewal').fill(daysFromNow(3))
  await alex.context.setOffline(true)
  await alex.page.getByRole('button', { name: 'Save' }).click()
  await expect(alex.page.getByRole('alert')).toContainText('Not saved')
  await expect(alex.page.getByLabel('Name')).toHaveValue(name)

  await alex.context.setOffline(false)
  await alex.page.getByRole('button', { name: 'Save' }).click()
  await expect(row(alex.page, name)).toBeVisible()
})

test('after a lost reply, says what was saved instead of ignoring a change', async ({ browser }) => {
  const name = unique('Lost')
  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  // The server saves the first try, but the page never hears back.
  let tries = 0
  await alex.context.route('**/api/subscriptions', async (route) => {
    if (route.request().method() !== 'POST' || ++tries > 1) return route.continue()
    await route.fetch()
    await route.abort()
  })
  await alex.page.getByRole('button', { name: 'Add subscription' }).click()
  await alex.page.getByLabel('Name').fill(name)
  await alex.page.getByLabel('Cost').fill('5')
  await alex.page.getByLabel('Next renewal').fill(daysFromNow(20))
  await alex.page.getByRole('button', { name: 'Save' }).click()
  await expect(alex.page.getByRole('alert')).toContainText('Not saved')

  await alex.page.getByLabel('Private').check()
  await alex.page.getByRole('button', { name: 'Save' }).click()
  await expect(alex.page.getByRole('alert')).toContainText('The first save had worked')
  await expect(alex.page.getByText('Shared with everyone')).toBeVisible()

  alex.page.on('dialog', (dialog) => dialog.accept())
  await alex.page.getByRole('button', { name: 'Mark cancelled and add again' }).click()
  await expect(alex.page.getByRole('alert')).toContainText('is marked as cancelled')
  await alex.page.getByRole('button', { name: 'Save' }).click()
  await expect(row(alex.page, name)).toHaveCount(1)
  await expect(row(alex.page, name)).toContainText('Private')

  const sam = await Device.open(browser, 'Sam', '/subscriptions')
  await expect(sam.page.getByRole('button', { name: 'Add subscription' })).toBeVisible()
  await expect(row(sam.page, name)).toHaveCount(0)
})
