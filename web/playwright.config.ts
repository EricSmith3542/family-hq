import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: 'e2e',
  globalSetup: './e2e/accounts.ts',
  // Never point this at a copy of the app that holds data you want to keep.
  use: {
    baseURL: 'http://127.0.0.1:8001',
    channel: 'chrome', // the installed Google Chrome
    trace: 'retain-on-failure',
  },
  // Every test uses its own items, so they can run side by side.
  fullyParallel: true,
  workers: 4,
  timeout: 40_000,
  expect: { timeout: 15_000 },
  reporter: 'list',
})
