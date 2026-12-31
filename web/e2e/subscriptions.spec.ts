import { type Browser, expect, test } from '@playwright/test'
import { Device, listenToSync, sql, storedOnDevice } from './device.ts'

// The AI is a stand-in, defined in compose.test.yaml. It answers for some of the emails in
// the server's made-up-emails.json. The detailed rules are tested faster in the server.

const ALEX = "(SELECT id FROM household_member WHERE name = 'Alex')"

// These all use Alex's email, so they take turns.
test.describe.configure({ mode: 'serial' })

test.beforeEach(() => {
  sql('DELETE FROM subscription; DELETE FROM scanned_email; DELETE FROM email_scan; DELETE FROM google_connection')
})

async function openAndScan(browser: Browser) {
  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  await alex.page.getByRole('button', { name: 'Scan now' }).click()
  await expect(row(alex, 'Streamly')).toBeVisible()
  await expect(alex.page.getByRole('status', { name: 'Email scan' })).toContainText('found 3 new subscriptions')
  return alex
}

function row(device: Device, name: string) {
  return device.page.getByRole('row').filter({ has: device.page.getByRole('rowheader', { name }) })
}

test('scanning adds subscriptions with their cost, frequency and renewal date', async ({ browser }) => {
  const alex = await openAndScan(browser)

  await expect(row(alex, 'Streamly')).toContainText('$15.99')
  await expect(row(alex, 'Streamly')).toContainText('Every month')
  await expect(row(alex, 'Streamly')).toContainText(/20\d\d.*Estimated/)
  await expect(row(alex, 'The Slow Gardener')).toContainText('£24.00')
  await expect(row(alex, 'The Slow Gardener')).toContainText('Every 3 months')
  await expect(alex.page.getByText('Cancelled (1)')).toBeVisible()
  await expect(row(alex, 'Iron Goose Gym')).toHaveCount(0)

  // Nothing is read, or found, a second time.
  await alex.page.getByRole('button', { name: 'Scan now' }).click()
  await expect(alex.page.getByRole('status', { name: 'Email scan' })).toContainText('Read 0 emails')
  await expect(alex.page.getByRole('row')).toHaveCount(3)

  // The table is still there with no connection at all.
  await alex.page.evaluate(() => navigator.serviceWorker.ready)
  await alex.context.setOffline(true)
  await alex.page.reload()
  await expect(row(alex, 'Streamly')).toContainText('$15.99')
})

test('unchecked subscriptions are counted on the icon', async ({ browser }) => {
  const alex = await openAndScan(browser)
  await alex.goHome()
  await alex.icon(/^Subscriptions.*2 to check$/).click()
  await alex.page.getByRole('button', { name: 'Streamly looks right' }).click()
  await expect(row(alex, 'Streamly')).not.toContainText('Not checked yet')
  await alex.goHome()
  await expect(alex.icon(/^Subscriptions.*1 to check$/)).toBeVisible()
})

test('a schedule is saved, and a scan starts by itself when it is due', async ({ browser }) => {
  const alex = await Device.open(browser, 'Alex', '/subscriptions')
  await alex.page.getByLabel('Scan email').selectOption('every week')
  await alex.page.getByLabel('Day', { exact: true }).selectOption('Saturday')
  await alex.page.getByLabel('Time', { exact: true }).fill('09:30')
  await alex.page.getByRole('button', { name: 'Set schedule' }).click()
  await expect(alex.page.getByText(/Next scan: .*9:30/)).toBeVisible()

  await alex.page.reload()
  await expect(alex.page.getByLabel('Scan email')).toHaveValue('WEEKLY')
  await expect(alex.page.getByLabel('Day', { exact: true })).toHaveValue('6')
  await expect(alex.page.getByLabel('Time', { exact: true })).toHaveValue('09:30')

  sql(`UPDATE email_scan SET next_scan_at = now() WHERE member_id = ${ALEX}`)
  await expect(row(alex, 'Streamly')).toBeVisible()
  expect(sql(`SELECT next_scan_at > now() FROM email_scan WHERE member_id = ${ALEX}`)).toBe('t')
})

/** Presses Share, and agrees that there is no way back. */
async function share(device: Device, name: string) {
  device.page.once('dialog', (dialog) => dialog.accept())
  await device.page.getByRole('button', { name: `Share ${name}` }).click()
}

test('a subscription never reaches the other person until it is shared', async ({ browser }) => {
  const alex = await openAndScan(browser)
  const sam = await Device.open(browser, 'Sam', '/subscriptions')
  await expect(row(alex, 'Streamly')).toContainText('Private')

  await share(alex, 'Streamly')
  await expect(row(sam, 'Streamly')).toContainText('Shared by Alex')
  await expect(alex.page.getByRole('button', { name: 'Share Streamly' })).toHaveCount(0)
  // Arrived with the shared one, so the others would have too.
  await expect(row(sam, 'The Slow Gardener')).toHaveCount(0)
  expect(await storedOnDevice(sam.page)).toContain('Streamly')
  expect(await storedOnDevice(sam.page)).not.toContain('The Slow Gardener')
  expect(await storedOnDevice(alex.page)).toContain('The Slow Gardener')
})

test('a private one stays hidden when it is removed and restored', async ({ browser }) => {
  const alex = await openAndScan(browser)
  const sam = await Device.open(browser, 'Sam', '/subscriptions')
  await share(alex, 'The Slow Gardener')
  await expect(row(sam, 'The Slow Gardener')).toBeVisible()

  await alex.page.getByRole('button', { name: 'Remove Streamly' }).click()
  await alex.page.getByText('Removed (1)').click()
  await alex.page.getByRole('button', { name: 'Restore Streamly' }).click()
  await expect(row(alex, 'Streamly')).toBeVisible()
  await alex.page.getByRole('button', { name: 'Remove The Slow Gardener' }).click()
  await expect(sam.page.getByText('Removed (1)')).toBeVisible()

  expect(await storedOnDevice(sam.page)).not.toContain('Streamly')
})

test('a signed-out device is erased and gets no more subscriptions', async ({ browser }) => {
  const alex = await openAndScan(browser)
  const lost = await Device.open(browser, 'Alex', '/subscriptions')
  await expect(row(lost, 'Streamly')).toBeVisible()
  expect(await storedOnDevice(lost.page)).toContain('Streamly')
  const token = await lost.page.evaluate(async () => {
    const response = await fetch('/api/session/token', { method: 'POST' })
    return (await response.json()).token as string
  })

  sql(`DELETE FROM device WHERE name = '${lost.name}'`)
  await expect(lost.page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  await expect(lost.page.getByText('Streamly')).toHaveCount(0)
  expect(await storedOnDevice(lost.page)).not.toContain('Streamly')

  // Nor by talking to the sync service directly, with a token that lasts minutes.
  await share(alex, 'Streamly')
  await expect(row(alex, 'Streamly')).toContainText('Shared with everyone')
  const reopened = await listenToSync(token)
  await expect.poll(reopened.received).toContain('checkpoint_complete')
  expect(reopened.received()).not.toContain('Streamly')
  expect(reopened.received()).not.toContain('The Slow Gardener')
  reopened.stop()
})

test('Gmail can be connected, and the person comes back still signed in', async ({ browser }) => {
  // Stands in for Google's page, on another website as the real one is.
  let asked = new URL('https://google.example')
  const alex = await Device.open(browser, 'Alex', '/subscriptions', async (context) => {
    await context.route('https://google.example/**', (route) => {
      asked = new URL(route.request().url())
      const back = `${asked.searchParams.get('redirect_uri')}?code=c1&state=${asked.searchParams.get('state')}`
      return route.fulfill({ contentType: 'text/html', body: `<a href="${back}">Allow</a>` })
    })
  })
  await expect(alex.page.getByText('Reads made-up emails')).toBeVisible()
  await alex.page.getByRole('button', { name: 'Connect Gmail' }).click()
  await alex.page.getByRole('link', { name: 'Allow' }).click()

  await expect(alex.page.getByText('Reads alex@example.com.')).toBeVisible()
  expect(asked.searchParams.get('redirect_uri')).toBe('http://127.0.0.1:8001/gmail-connected')
  await expect(alex.heading('Subscriptions')).toBeVisible()
  // Google's answer is a secret, so going back must not find it either.
  await expect(alex.page).toHaveURL('/subscriptions')
  await alex.goHome()
  await alex.page.goBack()
  await expect(alex.page).toHaveURL('/subscriptions')
  await expect(alex.page.getByText('Reads alex@example.com.')).toBeVisible()
  await alex.page.goBack()
  await expect(alex.page).toHaveURL(/^https:\/\/google\.example\//)
  await alex.page.goForward()
  await expect(alex.sync).toHaveText('Up to date.')

  await alex.page.getByRole('button', { name: 'Disconnect' }).click()
  await expect(alex.page.getByText('Reads made-up emails')).toBeVisible()
})

test('one that was removed says by whom, and can be restored', async ({ browser }) => {
  const alex = await openAndScan(browser)
  // Without shared workers, syncing happens in the page, where this test can stop it.
  const sam = await Device.open(browser, 'Sam', '/subscriptions', (context) =>
    context.addInitScript(() => Reflect.deleteProperty(window, 'SharedWorker')).then(() => {}),
  )
  await share(alex, 'Streamly')
  await expect(row(sam, 'Streamly')).toBeVisible()

  // Sam's second change has to wait until the first has arrived back. Only syncing stops
  // here. Reloading closes the connection that is already open.
  await sam.context.route('**/sync/stream*', (route) => route.abort())
  await sam.page.reload()
  await expect(sam.sync).toContainText('Offline')
  await sam.page.getByRole('button', { name: 'Streamly looks right' }).click()
  await expect(row(alex, 'Streamly')).not.toContainText('Not checked yet')
  await expect(sam.page.getByRole('button', { name: 'Remove Streamly' })).toBeDisabled()
  await sam.context.unroute('**/sync/stream*')
  await sam.reconnect()

  await sam.page.getByRole('button', { name: 'Remove Streamly' }).click()
  await expect(row(alex, 'Streamly')).toHaveCount(0)
  await alex.page.getByText('Removed (1)').click()
  await expect(alex.page.getByText('Streamly, removed by Sam')).toBeVisible()

  await alex.page.getByRole('button', { name: 'Restore Streamly' }).click()
  await expect(row(alex, 'Streamly')).toBeVisible()
  await expect(row(sam, 'Streamly')).toBeVisible()
})
