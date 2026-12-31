import { expect, test } from '@playwright/test'
import { Device, unique } from './device.ts'

test('every feature opens from Home and leads back to it', async ({ browser }) => {
  const sam = await Device.open(browser, 'sam', '/')
  // Both must outlast moving between screens.
  await sam.goOffline()

  for (const name of ['List', 'Reminders', 'Status']) {
    await sam.icon(new RegExp(`^${name}`)).click()
    await expect(sam.heading(name)).toBeFocused()
    await expect(sam.page).toHaveURL(`/${name.toLowerCase()}?as=sam`)
    await sam.goHome()
    await sam.icon(new RegExp(`^${name}`)).click()
    await expect(sam.heading(name)).toBeVisible()
    await sam.page.goBack()
    await expect(sam.heading('Family HQ')).toBeVisible()
  }

  await expect(sam.page).toHaveURL('/?as=sam')
  await expect(sam.sync).toContainText('Offline')
  await expect(sam.page.getByLabel('Pretend to be offline')).toBeChecked()
})

test('a screen opened from a link leads to Home, and an unknown address shows it', async ({ browser }) => {
  const alex = await Device.open(browser, 'alex', '/status')
  await expect(alex.page.getByText('Database')).toBeVisible()
  await alex.goHome()

  await alex.page.goto('/no-such-feature?as=alex')
  await expect(alex.heading('Family HQ')).toBeVisible()
  await alex.icon('List').click()
  await expect(alex.heading('List')).toBeVisible()
})

test('messages about the list are counted on its icon', async ({ browser }) => {
  const milk = unique('Milk')
  const [alex, sam] = [await Device.open(browser, 'alex'), await Device.open(browser, 'sam')]
  await alex.add(milk)
  await expect(sam.item(milk)).toBeVisible()
  await sam.goHome()
  await alex.delete(milk)

  // Other tests delete things too, so the number itself is not certain.
  await expect(sam.icon(/^List.*\d+ messages?$/)).toBeVisible()
  await sam.icon(/^List/).click()
  await expect(sam.page.getByText(`“${milk}”, deleted by Alex`)).toBeVisible()
})

test('a theme changes the look everywhere and is remembered', async ({ browser }) => {
  const alex = await Device.open(browser, 'alex', '/')
  const { page } = alex
  const background = () =>
    page.evaluate(() => getComputedStyle(document.documentElement).backgroundColor)
  const picker = page.getByLabel('Theme')
  const looks = new Set<string>()

  for (const name of await picker.getByRole('option').allTextContents()) {
    await picker.selectOption(name)
    looks.add(await background())
    await expect(page.locator('meta[name="theme-color"]')).toHaveAttribute('content', await background())
  }
  expect(looks.size).toBe(5)

  await picker.selectOption('Midnight')
  const midnight = await background()
  await alex.icon('Status').click()
  await page.reload()
  await expect(picker).toHaveValue('midnight')
  expect(await background()).toBe(midnight)
})
