import { execFileSync } from 'node:child_process'
import { type Browser, type BrowserContext, expect, type Page } from '@playwright/test'

/** One person's device: a browser with its own storage. */
export class Device {
  readonly context: BrowserContext
  readonly page: Page

  private constructor(context: BrowserContext, page: Page) {
    this.context = context
    this.page = page
  }

  static async open(
    browser: Browser,
    person: 'alex' | 'sam',
    /** An address in the app, such as `/list`. `/` is Home. */
    screen = '/list',
    prepare?: (context: BrowserContext) => Promise<void>,
  ) {
    const context = await browser.newContext()
    await prepare?.(context)
    const device = new Device(context, await context.newPage())
    await device.page.goto(`${screen}?as=${person}`)
    await expect(device.sync).toHaveText('Up to date.')
    return device
  }

  get sync() {
    return this.page.getByRole('status', { name: 'Sync' })
  }

  /** An icon on Home, and anything its badge says. */
  icon(name: string | RegExp) {
    return this.page.getByRole('navigation', { name: 'Features' }).getByRole('link', { name })
  }

  heading(name: string) {
    return this.page.getByRole('heading', { level: 1, name, exact: true })
  }

  async goHome() {
    await this.page.getByRole('link', { name: 'Home', exact: true }).click()
    await expect(this.heading('Family HQ')).toBeVisible()
  }

  notice(text: string) {
    return this.page.locator('.notice').filter({ hasText: text })
  }

  /** The row for an item, by its exact title. */
  item(title: string) {
    return this.page.getByRole('checkbox', { name: title, exact: true })
  }

  /** The titles of all items containing this text. */
  titles(text: string) {
    return this.page.locator('.items li').filter({ hasText: text }).locator('label')
  }

  async add(title: string) {
    await this.page.getByLabel('New item').fill(title)
    await this.page.getByRole('button', { name: 'Add' }).click()
    await expect(this.item(title)).toBeVisible()
  }

  async rename(from: string, to: string) {
    await this.page.getByRole('button', { name: `Rename ${from}`, exact: true }).click()
    await this.page.getByLabel(`New name for ${from}`).fill(to)
    await this.page.getByRole('button', { name: 'Save' }).click()
    await expect(this.item(to)).toBeVisible()
  }

  async tick(title: string) {
    await this.item(title).click()
    await expect(this.item(title)).toBeChecked()
  }

  async delete(title: string) {
    await this.page.getByRole('button', { name: `Delete ${title}`, exact: true }).click()
    await expect(this.item(title)).toBeHidden()
  }

  async goOffline() {
    await this.page.getByLabel('Pretend to be offline').check()
    await expect(this.sync).toContainText('Offline')
  }

  async reconnect() {
    await this.page.getByLabel('Pretend to be offline').uncheck()
    await expect(this.sync).toHaveText('Up to date.')
  }
}

/** Runs SQL in the test copy's database. */
export function sql(statement: string) {
  return execFileSync(
    'docker',
    ['exec', 'family-hq-test-database-1', 'psql', '-U', 'familyhq', '-Atc', statement],
    { encoding: 'utf8' },
  ).trim()
}

let count = 0

/** A title no other test uses. */
export function unique(title: string) {
  return `${title} ${Date.now().toString(36)}${process.pid}${count++}`
}
