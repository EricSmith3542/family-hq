import { type BrowserContext, expect, type Page, test, type Worker } from '@playwright/test'
import { Device, sql, unique } from './device.ts'

// Everything except the trip through Google, Apple or Mozilla. That needs a real device.

/** Pretends the browser gave this device a push address. The keys are RFC 8291's example. */
async function fakePushAddress(context: BrowserContext, address: string) {
  await context.grantPermissions(['notifications'])
  await context.addInitScript((endpoint) => {
    const subscription = (options: PushSubscriptionOptionsInit) => ({
      endpoint,
      options: { applicationServerKey: options.applicationServerKey },
      unsubscribe: async () => {
        sessionStorage.removeItem('fake-push')
        return true
      },
      toJSON: () => ({
        endpoint,
        keys: {
          p256dh:
            'BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4',
          auth: 'BTBZMqHH6r4Tts7J_aSIgg',
        },
      }),
    })
    PushManager.prototype.subscribe = async (options) => {
      sessionStorage.setItem('fake-push', 'on')
      return subscription(options ?? {}) as unknown as PushSubscription
    }
    PushManager.prototype.getSubscription = async () =>
      sessionStorage.getItem('fake-push')
        ? (subscription({}) as unknown as PushSubscription)
        : null
  }, address)
}

async function serviceWorkerOf(context: BrowserContext) {
  return context.serviceWorkers()[0] ?? (await context.waitForEvent('serviceworker'))
}

type Recorded = { shown: { title: string; data: string }[] }

/**
 * Notes each notification once Chrome has accepted it. Asking Chrome what is on screen
 * is not reliable on a Mac: it often answers "nothing" for one it has just accepted.
 */
async function recordShown(worker: Worker) {
  await worker.evaluate(() => {
    const scope = globalThis as unknown as Recorded & { registration: ServiceWorkerRegistration }
    const show = scope.registration.showNotification.bind(scope.registration)
    scope.shown = []
    scope.registration.showNotification = async (title, options) => {
      await show(title, options)
      scope.shown.push({ title, data: options?.data })
    }
  })
}

/** Hands the message to the browser, as a push service would. */
async function deliver(page: Page, content: string) {
  const session = await page.context().newCDPSession(page)
  const registration = new Promise<string>((resolve) =>
    session.on('ServiceWorker.workerRegistrationUpdated', ({ registrations }) => {
      if (registrations[0]) resolve(registrations[0].registrationId)
    }),
  )
  await session.send('ServiceWorker.enable')
  await session.send('ServiceWorker.deliverPushMessage', {
    origin: new URL(page.url()).origin,
    registrationId: await registration,
    data: content,
  })
}

test('a due reminder is shown, and tapping it opens the snooze screen', async ({ browser }) => {
  const title = unique('Bins')
  const address = `https://fcm.googleapis.com/fcm/send/${unique('test').replace(' ', '-')}`
  const alex = await Device.open(browser, 'Alex', '/reminders', (context) => fakePushAddress(context, address))
  const { page, context } = alex
  const worker = await serviceWorkerOf(context)
  await page.evaluate(() => navigator.serviceWorker.ready)
  await page.getByRole('button', { name: 'Turn on' }).click()
  await expect(page.getByText('Notifications on this device are on.')).toBeVisible()

  await page.getByLabel('New reminder').fill(title)
  await page.getByRole('button', { name: 'Remind me' }).click()
  await expect(page.getByText('Enter how long until the reminder.')).toBeVisible()
  await page.getByLabel('Hours').fill('1')
  await page.getByLabel('Minutes').fill('30')
  await page.getByLabel('Seconds').fill('5')
  await page.getByRole('button', { name: 'Remind me' }).click()
  await expect(page.getByRole('button', { name: `Open ${title}` })).toBeVisible()
  await expect(page.getByLabel('Hours')).toHaveValue('')
  const secondsLeft = sql(`SELECT extract(epoch FROM due_at - now()) FROM reminder WHERE title = '${title}'`)
  expect(Number(secondsLeft)).toBeGreaterThan(5375)
  expect(Number(secondsLeft)).toBeLessThanOrEqual(5405)
  await expect(page.getByText('You will not be notified on this device.')).toBeHidden()
  sql(`UPDATE reminder SET due_at = now() WHERE title = '${title}'`)

  const waiting = `SELECT content FROM push_message m JOIN push_subscription s ON s.id = m.subscription_id
    WHERE endpoint = '${address}' AND content LIKE '%${title}%'`
  await expect.poll(() => sql(waiting), { timeout: 15_000 }).not.toBe('')
  await recordShown(worker)
  await deliver(page, sql(waiting))
  const shown = () =>
    worker.evaluate(() => (globalThis as unknown as Recorded).shown.map((one) => one.title))
  await expect.poll(shown).toEqual([title])

  // Tapped while something is being typed on another screen.
  await alex.goHome()
  await alex.icon('List').click()
  await page.getByLabel('New item').fill('Half-typed')

  // Playwright cannot tap a real notification, so tell the service worker it happened.
  await worker.evaluate(() => {
    const scope = globalThis as unknown as Recorded & {
      ExtendableEvent: new (type: string) => Event
      WindowClient: { prototype: { focus: () => Promise<void> } }
    }
    // Only a real tap may bring a window to the front.
    scope.WindowClient.prototype.focus = async () => {}
    const tap = new scope.ExtendableEvent('notificationclick')
    Object.assign(tap, { notification: { data: scope.shown[0].data, close: () => {} } })
    globalThis.dispatchEvent(tap)
  })
  const screen = page.getByRole('dialog', { name: 'Reminder' })
  await expect(screen.getByRole('heading', { name: title })).toBeVisible()
  await screen.getByRole('button', { name: '1 hour' }).click()
  await expect(screen).toBeHidden()
  await expect(page.getByLabel('New item')).toHaveValue('Half-typed')

  const minutesLeft = sql(`SELECT round(extract(epoch FROM due_at - now()) / 60) FROM reminder
    WHERE title = '${title}' AND notified_at IS NULL`)
  expect(minutesLeft).toBe('60')
  await alex.goHome()
  await alex.icon('Reminders').click()
  await page.getByRole('button', { name: 'Turn off' }).click()
  await expect(page.getByText('Notifications on this device are off.')).toBeVisible()
  expect(sql(`SELECT count(*) FROM push_subscription WHERE endpoint = '${address}'`)).toBe('0')
})

test('opening the app from a notification can finish a reminder', async ({ browser }) => {
  const title = unique('Bins')
  const alex = await Device.open(browser, 'Alex', '/reminders')
  await alex.page.getByLabel('New reminder').fill(title)
  await alex.page.getByLabel('Minutes').fill('1')
  await alex.page.getByRole('button', { name: 'Remind me' }).click()
  await expect(alex.page.getByRole('button', { name: `Open ${title}` })).toBeVisible()
  const warning = alex.page.getByText('You will not be notified on this device.')
  await expect(warning).toBeVisible()
  // Home warns about it too.
  await alex.goHome()
  await expect(alex.icon(/^Reminders.*notifications are off on this device/)).toBeVisible()
  const id = sql(`SELECT id FROM reminder WHERE title = '${title}'`)

  await alex.page.goto(`/?reminder=${id}`)
  await alex.page.getByRole('dialog').getByRole('button', { name: 'Done' }).click()

  await expect(alex.page.getByRole('dialog')).toBeHidden()
  await alex.icon(/^Reminders/).click()
  await expect(alex.page.getByLabel('New reminder')).toBeVisible()
  await expect(alex.page.getByText(title)).toHaveCount(0)
  await alex.page.reload()
  await expect(alex.sync).toHaveText('Up to date.')
  await expect(alex.page.getByRole('dialog')).toBeHidden()

  // The same notification, tapped on another device later.
  await alex.page.goto(`/?reminder=${id}`)
  await expect(alex.page.getByText('This reminder is already finished.')).toBeVisible()
})

test('a custom repeating reminder moves on when done, until it is stopped', async ({ browser }) => {
  const title = unique('Plants')
  const { page } = await Device.open(browser, 'Alex', '/reminders')
  await page.getByLabel('New reminder').fill(title)
  await page.getByLabel('Repeats').selectOption('custom')
  await expect(page.getByLabel('Hours')).toBeHidden()
  await page.getByLabel('Every', { exact: true }).fill('3')
  await page.getByLabel('Unit of time').selectOption('DAYS')
  await page.getByRole('button', { name: 'Remind me' }).click()
  await expect(page.getByText('Enter when the first reminder is.')).toBeVisible()
  // Tomorrow, written as the picker expects.
  const tomorrow = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString().slice(0, 10)
  await page.getByLabel('First reminder').fill(`${tomorrow}T09:00`)
  await page.getByRole('button', { name: 'Remind me' }).click()

  const row = page.locator('.items li').filter({ hasText: title })
  await expect(row).toContainText('Every 3 days')
  const dueAt = () => Number(sql(`SELECT extract(epoch FROM due_at) FROM reminder WHERE title = '${title}'`))
  const first = dueAt()

  const screen = page.getByRole('dialog', { name: 'Reminder' })
  await page.getByRole('button', { name: `Open ${title}` }).click()
  await screen.getByRole('button', { name: 'Done' }).click()
  await expect(screen).toBeHidden()
  await expect(row).toContainText('Every 3 days')
  // Allows for the clocks changing in between.
  expect(Math.abs(dueAt() - first - 3 * 24 * 60 * 60)).toBeLessThanOrEqual(60 * 60)

  await page.getByRole('button', { name: `Open ${title}` }).click()
  await screen.getByRole('button', { name: 'Stop repeating' }).click()
  await expect(screen).toBeHidden()
  await expect(row).toHaveCount(0)
})

test('on a phone, the private option has a line of its own above the button', async ({ browser }) => {
  const { page } = await Device.open(browser, 'Alex', '/reminders')
  await page.setViewportSize({ width: 360, height: 800 })
  const option = await page.locator('.add-reminder .private-option').boundingBox()
  const checkbox = await page.getByLabel('Private, only I can see it').boundingBox()
  const button = await page.getByRole('button', { name: 'Remind me' }).boundingBox()
  expect(option!.y + option!.height).toBeLessThanOrEqual(button!.y)
  // On one line, with the checkbox at its start.
  expect(option!.height).toBeLessThan(40)
  expect(checkbox!.x).toBeLessThan(option!.x + 10)
})
