import { expect, test } from 'vitest'
import { NO_DELAY, secondsIn } from './reminder.ts'

test('adds up hours, minutes and seconds', () => {
  expect(secondsIn({ hours: '1', minutes: '30', seconds: '5' })).toBe(5405)
  expect(secondsIn({ ...NO_DELAY, minutes: '90' })).toBe(5400)
  expect(secondsIn(NO_DELAY)).toBe(0)
})
