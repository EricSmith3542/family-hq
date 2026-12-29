import { type Browser, expect, test } from '@playwright/test'
import { Device, sql } from './device.ts'

// The AI is a stand-in, defined in compose.test.yaml. It answers for some of the emails in
// the server's made-up-emails.json. The detailed rules are tested faster in the server.

const ALEX = "(SELECT id FROM household_member WHERE name = 'Alex')"

// These all use Alex's email, so they take turns.
test.describe.configure({ mode: 'serial' })

test.beforeEach(() => {
  sql('DELETE FROM subscription; DELETE FROM scanned_email; DELETE FROM email_scan')
})

async function openAndScan(browser: Browser) {
  const alex = await Device.open(browser, 'alex')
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

test('a schedule is saved, and a scan starts by itself when it is due', async ({ browser }) => {
  const alex = await Device.open(browser, 'alex')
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

test('a subscription is private until it is shared', async ({ browser }) => {
  const alex = await openAndScan(browser)
  const sam = await Device.open(browser, 'sam')

  await alex.page.getByRole('button', { name: 'Share Streamly' }).click()
  await expect(row(sam, 'Streamly')).toContainText('Shared by Alex')
  // Arrived with the shared one, so the others would have too.
  await expect(row(sam, 'The Slow Gardener')).toHaveCount(0)

  await alex.page.getByRole('button', { name: 'Stop sharing Streamly' }).click()
  await expect(row(sam, 'Streamly')).toHaveCount(0)
})

test('one that was removed says by whom, and can be restored', async ({ browser }) => {
  const alex = await openAndScan(browser)
  const sam = await Device.open(browser, 'sam')
  await alex.page.getByRole('button', { name: 'Share Streamly' }).click()
  await expect(row(sam, 'Streamly')).toBeVisible()

  // Sam's second change has to wait until the first has arrived back.
  await sam.goOffline()
  await sam.page.getByRole('button', { name: 'Streamly looks right' }).click()
  await expect(row(alex, 'Streamly')).not.toContainText('Not checked yet')
  await expect(sam.page.getByRole('button', { name: 'Remove Streamly' })).toBeDisabled()
  await sam.reconnect()

  await sam.page.getByRole('button', { name: 'Remove Streamly' }).click()
  await expect(row(alex, 'Streamly')).toHaveCount(0)
  await alex.page.getByText('Removed (1)').click()
  await expect(alex.page.getByText('Streamly, removed by Sam')).toBeVisible()

  await alex.page.getByRole('button', { name: 'Restore Streamly' }).click()
  await expect(row(alex, 'Streamly')).toBeVisible()
  await expect(row(sam, 'Streamly')).toBeVisible()
})
