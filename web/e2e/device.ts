import { execFileSync } from 'node:child_process'
import { PASSWORD } from './accounts.ts'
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
    person: 'Alex' | 'Sam',
    /** An address in the app, such as `/list`. `/` is Home. */
    screen = '/list',
    prepare?: (context: BrowserContext) => Promise<void>,
  ) {
    const context = await browser.newContext()
    await prepare?.(context)
    const device = new Device(context, await context.newPage())
    await device.page.goto(screen)
    await device.signIn(person)
    await expect(device.sync).toHaveText('Up to date.')
    return device
  }

  /** A name of its own, to find it in the list of devices. */
  readonly name = unique('Test browser')

  async signIn(person: string, password = PASSWORD) {
    await this.page.getByLabel('Name', { exact: true }).fill(person)
    await this.page.getByLabel('Password').fill(password)
    await this.page.getByLabel('Name for this device').fill(this.name)
    await this.page.getByRole('button', { name: 'Sign in' }).click()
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
    return this.page.locator('.items li').filter({ hasText: text }).locator('.title')
  }

  async add(title: string, isPrivate = false) {
    await this.page.getByLabel('New item').fill(title)
    if (isPrivate) await this.page.locator('.add-item').getByLabel('Private').check()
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
    await this.page.evaluate(() => navigator.serviceWorker.ready)
    await this.context.setOffline(true)
    // Playwright blocks only new connections. Reloading closes the one already open.
    await this.page.reload()
    await expect(this.sync).toContainText('Offline')
  }

  async reconnect() {
    await this.context.setOffline(false)
    // The app tries again every few seconds, first to connect and then to send.
    await expect(this.sync).toHaveText('Up to date.', { timeout: 30_000 })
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

/** Everything in this browser's own copy of the data, as raw text. */
export async function storedOnDevice(page: Page) {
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

/** Collects everything the sync service sends for this token. */
export async function listenToSync(token: string) {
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

let count = 0

/** A title no other test uses. */
export function unique(title: string) {
  return `${title} ${Date.now().toString(36)}${process.pid}${count++}`
}
