import { expect, test } from '@playwright/test'
import { Device, sql, unique } from './device.ts'

// The step 3 checks in docs/prototype-plan.md. The detailed rules are tested faster in
// the server's ChangeRulesTests. These confirm that real browsers follow them.

test('a change on one device appears on the other', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]

  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await sam.tick(milk)
  await expect(alex.item(milk)).toBeChecked()
})

test('offline changes on two devices both arrive', async ({ browser }) => {
  const [milk, eggs] = [unique('Milk'), unique('Eggs')]
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.goOffline()
  await sam.goOffline()

  await alex.add(milk)
  await sam.add(eggs)
  await expect(alex.sync).toContainText('1 change saved on this device')
  await alex.reconnect()
  await sam.reconnect()

  await expect(alex.item(eggs)).toBeVisible()
  await expect(sam.item(milk)).toBeVisible()
})

test('two people renaming one item offline get a copy each', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await alex.goOffline()
  await sam.goOffline()

  await alex.rename(milk, `Oat ${milk}`)
  await sam.rename(milk, `Soy ${milk}`)
  await sam.reconnect()
  await alex.reconnect()

  for (const device of [alex, sam]) {
    await expect(device.titles(milk)).toHaveText([`Oat ${milk} (Alex)`, `Soy ${milk} (Sam)`])
  }
})

test('different changes to one item are combined', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await alex.goOffline()
  await sam.goOffline()

  await alex.rename(milk, `Oat ${milk}`)
  await sam.tick(milk)
  await alex.reconnect()
  await sam.reconnect()

  for (const device of [alex, sam]) {
    await expect(device.titles(milk)).toHaveText([`Oat ${milk}`])
    await expect(device.item(`Oat ${milk}`)).toBeChecked()
  }
})

for (const first of ['deletion', 'edit']) {
  test(`an edited item is kept when the ${first} arrives first`, async ({ browser }) => {
    const milk = unique('Milk')
    const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
    await alex.add(milk)
    await expect(sam.item(milk)).toBeVisible()
    await alex.goOffline()
    await sam.goOffline()

    await alex.delete(milk)
    await sam.rename(milk, `Soy ${milk}`)
    for (const device of first === 'deletion' ? [alex, sam] : [sam, alex]) await device.reconnect()

    await expect(alex.item(`Soy ${milk}`)).toBeVisible()
    await expect(sam.item(`Soy ${milk}`)).toBeVisible()
    const notice = alex.notice(`“Soy ${milk}” was kept, because Sam still uses it`)
    await expect(notice).toBeVisible()
    await expect(sam.notice(milk)).toHaveCount(0)

    await notice.getByRole('button', { name: 'OK' }).click()
    await expect(notice).toHaveCount(0)
    await expect(alex.sync).toHaveText('Up to date.')
    await alex.page.reload()
    await expect(alex.item(`Soy ${milk}`)).toBeVisible()
    await expect(notice).toHaveCount(0)
  })
}

test('an item nobody else changed stays deleted', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await sam.goOffline()

  await alex.delete(milk)
  await expect(alex.sync).toHaveText('Up to date.')
  await sam.reconnect()

  await expect(sam.item(milk)).toBeHidden()
  expect(sql(`SELECT deleted_at IS NOT NULL FROM list_item WHERE title = '${milk}'`)).toBe('t')
})

test('someone returning online sees what was deleted and can keep it', async ({ browser }) => {
  const [milk, eggs] = [unique('Milk'), unique('Eggs')]
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await alex.add(eggs)
  await alex.tick(milk)
  await expect(sam.item(milk)).toBeChecked()
  await expect(sam.item(eggs)).toBeVisible()
  await sam.goOffline()
  await alex.delete(milk)
  await alex.delete(eggs)
  await expect(alex.sync).toHaveText('Up to date.')

  await sam.reconnect()
  const deleted = sam.page.getByRole('region', { name: 'Deleted items' })
  await expect(deleted.getByText(`“${milk}”, deleted by Alex`)).toBeVisible()
  await expect(deleted.getByText(`“${eggs}”, deleted by Alex`)).toBeVisible()
  await expect(sam.item(milk)).toBeHidden()

  // Choosing to keep it works offline too.
  await sam.goOffline()
  await deleted.getByRole('button', { name: `Keep ${milk}` }).click()
  await expect(sam.item(milk)).toBeChecked()
  await expect(deleted.getByText(milk)).toHaveCount(0)
  await sam.reconnect()
  await expect(alex.item(milk)).toBeChecked()
  await expect(alex.notice(`“${milk}” was kept, because Sam still uses it`)).toBeVisible()

  // OK accepts the rest, and they stay deleted.
  await deleted.getByRole('button', { name: 'OK' }).click()
  await expect(deleted.getByText(eggs)).toHaveCount(0)
  await expect(sam.sync).toHaveText('Up to date.')
  await sam.page.reload()
  await expect(sam.item(milk)).toBeChecked()
  await expect(sam.page.getByText(eggs)).toHaveCount(0)
})

test('pressing Keep after coming back online restores the item for everyone', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await sam.goOffline()
  await alex.delete(milk)
  await expect(alex.sync).toHaveText('Up to date.')

  await sam.reconnect()
  await sam.page.getByRole('button', { name: `Keep ${milk}` }).click()

  await expect(sam.item(milk)).toBeVisible()
  await expect(alex.item(milk)).toBeVisible()
  await expect(sam.sync).toHaveText('Up to date.')
  // Still there once the server has had its say.
  await sam.page.reload()
  await expect(sam.item(milk)).toBeVisible()
  expect(sql(`SELECT deleted_at IS NULL FROM list_item WHERE title = '${milk}'`)).toBe('t')
})

test('editing then deleting offline deletes', async ({ browser }) => {
  const milk = unique('Milk')
  const alex = await Device.open(browser, 'Alex')
  await alex.add(milk)
  await expect(alex.sync).toHaveText('Up to date.')
  await alex.goOffline()

  await alex.rename(milk, `Oat ${milk}`)
  await alex.delete(`Oat ${milk}`)
  await alex.reconnect()

  expect(sql(`SELECT count(*) FROM list_item WHERE title LIKE '%${milk}' AND deleted_at IS NULL`)).toBe('0')
  await expect(alex.titles(milk)).toHaveCount(0)
})

test('an offline edit brings back a permanently removed item', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await sam.goOffline()
  await sam.tick(milk)

  sql(`DELETE FROM list_item WHERE title = '${milk}'`)
  await expect(alex.item(milk)).toBeHidden()
  await sam.reconnect()

  // Sam only ticked it off, so the title must come from Sam's copy.
  await expect(alex.item(milk)).toBeChecked()
})

test('a lost reply does not save a change twice', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'Alex'), await Device.open(browser, 'Sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await alex.goOffline()
  await alex.rename(milk, `Oat ${milk}`)
  await sam.rename(milk, `Soy ${milk}`)
  await expect(sam.sync).toHaveText('Up to date.')

  // The server saves the change, but the device never hears back and sends it again.
  let attempts = 0
  await alex.context.route('**/api/changes', async (route) => {
    attempts++
    if (attempts > 2) return route.continue()
    await route.fetch()
    await route.abort()
  })
  await alex.reconnect()

  expect(attempts).toBeGreaterThanOrEqual(3)
  await expect(alex.titles(milk)).toHaveText([`Oat ${milk} (Alex)`, `Soy ${milk} (Sam)`])
})

test('opens with its data and keeps unsent changes without a connection', async ({ browser }) => {
  const [milk, eggs] = [unique('Milk'), unique('Eggs')]
  const alex = await Device.open(browser, 'Alex')
  await alex.add(milk)
  await expect(alex.sync).toHaveText('Up to date.')
  await alex.page.evaluate(() => navigator.serviceWorker.ready)
  await alex.context.setOffline(true)
  await alex.add(eggs)

  // Closing and opening the app, twice, with no connection at all.
  for (let time = 0; time < 2; time++) {
    await alex.page.reload()
    await expect(alex.item(milk)).toBeVisible()
    await expect(alex.item(eggs)).toBeVisible()
    await expect(alex.sync).toContainText('waiting to be sent')
  }

  await alex.context.setOffline(false)
  await expect(alex.sync).toHaveText('Up to date.')
  expect(sql(`SELECT count(*) FROM list_item WHERE title = '${eggs}'`)).toBe('1')
})
