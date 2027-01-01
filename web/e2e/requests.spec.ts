import { expect, test } from '@playwright/test'
import { Device, sql, unique } from './device.ts'

// The test copy never talks to GitHub. These tests save what the bot would have answered.

test('a request is sent, its questions are answered, and it links to the pull request', async ({ browser }) => {
  const text = unique('Plan our meals')
  const alex = await Device.open(browser, 'Alex', '/requests')
  await expect(alex.page.getByText('This will be public.')).toBeVisible()
  await alex.page.getByLabel('What should the app do?').fill(text)
  await alex.page.getByRole('button', { name: 'Send', exact: true }).click()
  const card = (device: Device) => device.page.locator('.requests > li').filter({ hasText: text })
  await expect(card(alex)).toContainText('Waiting to start')
  await expect(alex.page.getByLabel('What should the app do?')).toHaveValue('')

  const id = sql(`SELECT id FROM feature_request WHERE request = '${text}' AND NOT skip_questions`)
  sql(`INSERT INTO feature_request_round (request_id, number, questions)
    VALUES ('${id}', 1, '[{"question": "Which meals?", "assumption": "Only dinner"}]')`)
  sql(`UPDATE feature_request SET status = 'QUESTIONS', title = 'Add a meal plan', plan = 'A new screen.', run_id = 5
    WHERE id = '${id}'`)

  // Appears without reloading.
  await expect(card(alex)).toContainText('Which meals?')
  await expect(card(alex)).toContainText('Without an answer: Only dinner')
  const sam = await Device.open(browser, 'Sam', '/requests')
  await expect(card(sam)).toContainText('Asked by Alex')
  await expect(card(sam).getByRole('button', { name: 'Send answer' })).toBeDisabled()
  await card(sam).getByLabel('Your answer').fill('Lunch too')
  await card(sam).getByRole('button', { name: 'Send answer' }).click()
  await expect(card(sam)).toContainText('Waiting to start')
  expect(sql(`SELECT answer FROM feature_request_round WHERE request_id = '${id}'`)).toBe('Lunch too')

  // Alex still sees the questions, and is too late.
  await card(alex).getByRole('button', { name: 'Start with what you have' }).click()
  await expect(card(alex)).toContainText('Someone else just did this.')
  await expect(card(alex)).toContainText('Waiting to start')

  const address = 'https://github.com/EricSmith3542/family-hq/pull/1'
  sql(`UPDATE feature_request SET status = 'PULL_REQUEST', pull_request = '${address}' WHERE id = '${id}'`)
  await expect(card(sam)).toContainText('Ready to review')
  await expect(card(sam).getByRole('link', { name: 'Review the change on GitHub' })).toHaveAttribute('href', address)
  await card(sam).getByText('Plan and earlier answers').click()
  await expect(card(sam)).toContainText('A new screen.')
  await expect(card(sam)).toContainText('Answer: Lunch too')
})

test('a failed request says why and can be tried again, without questions', async ({ browser }) => {
  const text = unique('Too big')
  const alex = await Device.open(browser, 'Alex', '/requests')
  await alex.page.getByLabel('What should the app do?').fill(text)
  await alex.page.getByLabel('Skip questions and start right away').check()
  await alex.page.getByRole('button', { name: 'Send', exact: true }).click()
  const card = alex.page.locator('.requests > li').filter({ hasText: text })
  await expect(card).toContainText('Waiting to start')
  sql(`UPDATE feature_request SET status = 'FAILED', failure = 'daily_limit', failure_detail = 'Try again after 9:00.'
    WHERE request = '${text}'`)

  await expect(card).toContainText('one day. Try again after 9:00.')
  await card.getByRole('button', { name: 'Try again' }).click()
  await expect(card).toContainText('Waiting to start')
  expect(sql(`SELECT skip_questions FROM feature_request WHERE request = '${text}'`)).toBe('t')
})

test('tapping its notification opens Requests, and offers no snooze', async ({ browser }) => {
  const alex = await Device.open(browser, 'Alex', '/')
  const { page, context } = alex
  await context.grantPermissions(['notifications'])
  const worker = context.serviceWorkers()[0] ?? (await context.waitForEvent('serviceworker'))
  await page.evaluate(() => navigator.serviceWorker.ready)
  const actions = await worker.evaluate(async () => {
    type Shown = { actions?: unknown[] }
    const scope = globalThis as unknown as {
      registration: { showNotification: (title: string, options: Shown) => Promise<void> }
      PushEvent: new (type: string, init: object) => Event
      ExtendableEvent: new (type: string) => Event
      WindowClient: { prototype: { focus: () => Promise<void> } }
    }
    const shown: Shown[] = []
    scope.registration.showNotification = async (_title, options) => void shown.push(options)
    const show = (url: string) =>
      globalThis.dispatchEvent(
        new scope.PushEvent('push', { data: JSON.stringify({ title: 'T', body: '', tag: 't', url }) }),
      )
    show('/requests')
    show('/?reminder=1')
    // Only a real tap may bring a window to the front.
    scope.WindowClient.prototype.focus = async () => {}
    const tap = new scope.ExtendableEvent('notificationclick')
    Object.assign(tap, { notification: { data: '/requests', close: () => {} } })
    globalThis.dispatchEvent(tap)
    return shown.map((one) => one.actions?.length ?? 0)
  })
  expect(actions).toEqual([0, 1])
  await expect(alex.heading('Requests')).toBeVisible()
})
