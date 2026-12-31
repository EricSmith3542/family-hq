import { get } from 'node:http'
import { expect, type Page, test } from '@playwright/test'
import { PASSWORD } from './accounts.ts'
import { Device, sql, unique } from './device.ts'

// The step 4 checks in docs/prototype-plan.md, and the rules in decision 0005.

/** Everything in this browser's own copy of the data, as raw text. */
async function storedOnDevice(page: Page) {
  return page.evaluate(async () => {
    let text = ''
    async function read(folder: FileSystemDirectoryHandle) {
      for await (const entry of folder.values()) {
        if (entry.kind === 'directory') await read(entry as FileSystemDirectoryHandle)
        else text += await (await (entry as FileSystemFileHandle).getFile()).text()
      }
    }
    await read(await navigator.storage.getDirectory())
    return text
  })
}

/** The account menu is on Home. */
async function openMenu(device: Device) {
  await device.goHome()
  await device.page.locator('.account summary').click()
}

test('a wrong password does not sign in', async ({ browser }) => {
  const context = await browser.newContext()
  const page = await context.newPage()
  await page.goto('/')
  await expect(page.getByLabel('New item')).toHaveCount(0)
  await page.getByLabel('Name', { exact: true }).fill('Alex')
  await page.getByLabel('Password').fill('not the password')
  await page.getByRole('button', { name: 'Sign in' }).click()

  await expect(page.getByRole('alert')).toHaveText('That name and password do not match.')
})

test('a device stays signed in, and its key is hidden from the page', async ({ browser }) => {
  const alex = await Device.open(browser, 'Alex')
  await alex.page.reload()
  await expect(alex.sync).toHaveText('Up to date.')
  await alex.goHome()
  await expect(alex.page.getByText('Signed in as Alex')).toBeVisible()

  const cookies = await alex.context.cookies('http://127.0.0.1:8001/api/session/token')
  expect(cookies).toMatchObject([{ name: 'family-hq-device', httpOnly: true, sameSite: 'Strict' }])
  expect(cookies[0].expires).toBeGreaterThan(Date.now() / 1000 + 390 * 24 * 60 * 60)
  expect(await alex.page.evaluate(() => document.cookie)).toBe('')
})

test('a private item never reaches the other person, until it is shared', async ({ browser }) => {
  const [gift, milk] = [unique('Gift'), unique('Milk')]
  const [alex, phone, sam] = await Promise.all([
    Device.open(browser, 'Alex'),
    Device.open(browser, 'Alex'),
    Device.open(browser, 'Sam'),
  ])
  await alex.add(gift, true)
  await alex.add(milk)

  await expect(phone.item(gift)).toBeVisible()
  // The shared one was added later, so by now a private one would have arrived too.
  await expect(sam.item(milk)).toBeVisible()
  await expect(sam.item(gift)).toHaveCount(0)
  expect(await storedOnDevice(alex.page)).toContain(gift)
  expect(await storedOnDevice(sam.page)).toContain(milk)
  expect(await storedOnDevice(sam.page)).not.toContain(gift)

  alex.page.on('dialog', (dialog) => dialog.accept())
  await alex.page.getByRole('button', { name: `Share ${gift}` }).click()
  await expect(sam.item(gift)).toBeVisible()
  await expect(alex.page.getByRole('button', { name: `Share ${gift}` })).toHaveCount(0)
})

test('shows who added and who last changed an item', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  const row = (device: Device) => device.page.locator('.items li').filter({ hasText: milk })
  await expect(row(sam)).toContainText('Added by Alex')
  await sam.tick(milk)
  await expect(row(alex)).toContainText('Changed by Sam')
})

test('signing out a lost device erases it within seconds', async ({ browser }) => {
  const milk = unique('Milk')
  const lost = await Device.open(browser, 'Alex')
  const sam = await Device.open(browser, 'Sam')
  await lost.add(milk)
  await expect(sam.item(milk)).toBeVisible()

  await openMenu(sam)
  await sam.page.getByRole('button', { name: `Sign out ${lost.name}` }).click()
  const confirm = sam.page.getByRole('form', { name: `Sign out ${lost.name}` })
  await confirm.getByLabel('Your password').fill('not the password')
  await confirm.getByRole('button', { name: 'Sign out' }).click()
  await expect(confirm.getByRole('alert')).toHaveText('That is not your password.')
  await expect(sam.sync).toHaveText('Up to date.')
  await expect(lost.item(milk)).toBeVisible()

  await confirm.getByLabel('Your password').fill(PASSWORD)
  await confirm.getByRole('button', { name: 'Sign out' }).click()

  await expect(lost.page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  await expect(lost.page.getByText(milk)).toHaveCount(0)
  expect(await storedOnDevice(lost.page)).not.toContain(milk)
  await expect(sam.page.getByRole('button', { name: `Sign out ${lost.name}` })).toHaveCount(0)
  await expect(sam.sync).toHaveText('Up to date.')

  // Reloading does not bring it back, but the password does.
  await lost.page.reload()
  await lost.signIn('Alex')
  await expect(lost.item(milk)).toBeVisible()
})

test('a lost device that was offline is erased when it reconnects', async ({ browser }) => {
  const [milk, eggs] = [unique('Milk'), unique('Eggs')]
  const lost = await Device.open(browser, 'Alex')
  await lost.add(milk)
  await expect(lost.sync).toHaveText('Up to date.')
  await lost.page.evaluate(() => navigator.serviceWorker.ready)
  await lost.goOffline()
  await lost.add(eggs)
  sql(`DELETE FROM device WHERE name = '${lost.name}'`)

  // Being offline alone never signs anyone out.
  await lost.page.reload()
  await expect(lost.item(eggs)).toBeVisible()

  await lost.context.setOffline(false)
  await expect(lost.page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  expect(await storedOnDevice(lost.page)).not.toContain(milk)
  expect(sql(`SELECT count(*) FROM list_item WHERE title = '${eggs}'`)).toBe('0')
})

test('signing out here clears the device for the next person', async ({ browser }) => {
  const gift = unique('Gift')
  const device = await Device.open(browser, 'Alex')
  await device.add(gift, true)
  await expect(device.sync).toHaveText('Up to date.')

  device.page.on('dialog', (dialog) => dialog.accept())
  await openMenu(device)
  await device.page.getByRole('button', { name: 'Sign out of this device' }).click()
  await expect(device.page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  expect(sql(`SELECT count(*) FROM device WHERE name = '${device.name}'`)).toBe('0')

  await device.signIn('Sam', PASSWORD)
  await expect(device.sync).toHaveText('Up to date.')
  await expect(device.item(gift)).toHaveCount(0)
  expect(await storedOnDevice(device.page)).not.toContain(gift)
})

test('signing out in one tab signs out the others', async ({ browser }) => {
  const device = await Device.open(browser, 'Alex')
  const second = await device.context.newPage()
  await second.goto('/')
  await expect(second.getByRole('status', { name: 'Sync' })).toHaveText('Up to date.')

  device.page.on('dialog', (dialog) => dialog.accept())
  await openMenu(device)
  await device.page.getByRole('button', { name: 'Sign out of this device' }).click()

  await expect(device.page.getByRole('button', { name: 'Sign in' })).toBeVisible()
  await expect(second.getByRole('button', { name: 'Sign in' })).toBeVisible()
})

test('a private reminder is hidden, and a shared one can be finished by anyone', async ({ browser }) => {
  const [gift, bins] = [unique('Gift'), unique('Bins')]
  const [alex, sam] = [
    await Device.open(browser, 'Alex', '/reminders'),
    await Device.open(browser, 'Sam', '/reminders'),
  ]
  for (const title of [gift, bins]) {
    await alex.page.getByLabel('New reminder').fill(title)
    await alex.page.getByLabel('Hours').fill('1')
    if (title === gift) await alex.page.locator('.add-reminder').getByLabel('Private').check()
    await alex.page.getByRole('button', { name: 'Remind me' }).click()
    await expect(alex.page.getByRole('button', { name: `Open ${title}` })).toBeVisible()
  }

  await sam.page.reload()
  await sam.page.getByRole('button', { name: `Open ${bins}` }).click()
  await expect(sam.page.getByText(gift)).toHaveCount(0)
  await sam.page.getByRole('dialog').getByRole('button', { name: 'Done' }).click()
  await alex.page.reload()
  await expect(alex.page.getByRole('button', { name: `Open ${gift}` })).toBeVisible()
  await expect(alex.page.getByText(bins)).toHaveCount(0)
})

test('a signed-out device gets nothing more, even if it ignores being signed out', async ({ browser }) => {
  const [gift, milk, eggs] = [unique('Gift'), unique('Milk'), unique('Eggs')]
  const alex = await Device.open(browser, 'Alex')
  await alex.add(gift, true)
  await alex.add(milk)
  await expect(alex.sync).toHaveText('Up to date.')
  const thief = await Device.open(browser, 'Alex')
  // Talks to the servers directly, as a modified app could. The token lasts minutes.
  const token = await thief.page.evaluate(async () => {
    const response = await fetch('/api/session/token', { method: 'POST' })
    return (await response.json()).token as string
  })
  const open = await listenToSync(token)
  await expect.poll(open.received).toContain(milk)
  expect(open.received()).toContain(gift)

  sql(`DELETE FROM device WHERE name = '${thief.name}'`)
  await expect.poll(open.received).toContain('removed_buckets')
  await alex.add(eggs)
  await expect(alex.sync).toHaveText('Up to date.')
  const reopened = await listenToSync(token)
  await expect.poll(reopened.received).toContain('checkpoint_complete')

  expect(open.received()).not.toContain(eggs)
  for (const title of [gift, milk, eggs]) expect(reopened.received()).not.toContain(title)
  const save = await fetch('http://127.0.0.1:8001/api/changes', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: '{"changes":[]}',
  })
  expect(save.status).toBe(401)
  open.stop()
  reopened.stop()
})

/** Collects everything the sync service sends for this token. */
async function listenToSync(token: string) {
  const abort = new AbortController()
  const response = await fetch('http://127.0.0.1:8001/sync/stream', {
    method: 'POST',
    signal: abort.signal,
    headers: { 'Content-Type': 'application/json', Authorization: `Token ${token}` },
    body: JSON.stringify({ buckets: [], include_checksum: true, raw_data: true }),
  })
  let text = ''
  const decoder = new TextDecoder()
  void (async () => {
    for await (const part of response.body!) text += decoder.decode(part, { stream: true })
  })().catch(() => {}) // Ends when stopped.
  return { received: () => text, stop: () => abort.abort() }
}

test('a new device appears in the open list by itself', async ({ browser }) => {
  const first = await Device.open(browser, 'Alex')
  await openMenu(first)
  await expect(first.page.getByText('This device', { exact: true })).toBeVisible()

  const second = await Device.open(browser, 'Alex')
  await expect(first.page.getByText(second.name)).toBeVisible()
})

test('the app answers only to its own name', async () => {
  const page = (host: string) =>
    new Promise<string>((resolve, reject) => {
      get('http://127.0.0.1:8001/', { headers: { Host: host } }, (response) => {
        let text = ''
        response.on('data', (part) => (text += part)).on('end', () => resolve(text))
      }).on('error', reject)
    })
  expect(await page('127.0.0.1:8001')).toContain('Family HQ')
  expect(await page('other.example:8001')).toBe('')
})
