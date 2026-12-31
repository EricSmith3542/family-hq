import { expect, test } from 'vitest'
import { deviceNameFrom, waitMessage } from './account.ts'

test('suggests a name for the device', () => {
  const chrome = 'AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.0.0 Safari/537.36'
  expect(deviceNameFrom('Mozilla/5.0 (iPhone; CPU iPhone OS 26_0 like Mac OS X) Safari/604.1')).toBe('iPhone')
  expect(deviceNameFrom(`Mozilla/5.0 (Linux; Android 10; K) ${chrome}`)).toBe('Android phone')
  expect(deviceNameFrom(`Mozilla/5.0 (Windows NT 10.0; Win64; x64) ${chrome} Edg/159.0`)).toBe('Edge on Windows')
  expect(deviceNameFrom(`Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) ${chrome}`)).toBe('Chrome on Mac')
  expect(deviceNameFrom('')).toBe('Browser')
})

test('rounds the wait up to whole minutes', () => {
  expect(waitMessage(3)).toContain('in 1 minute.')
  expect(waitMessage(61)).toContain('in 2 minutes.')
})
