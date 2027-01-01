import { expect, test } from 'vitest'
import { describeRepeat, NO_DELAY, secondsIn } from './reminder.ts'

test('adds up hours, minutes and seconds', () => {
  expect(secondsIn({ hours: '1', minutes: '30', seconds: '5' })).toBe(5405)
  expect(secondsIn({ ...NO_DELAY, minutes: '90' })).toBe(5400)
  expect(secondsIn(NO_DELAY)).toBe(0)
})

test('describes how often a reminder repeats', () => {
  expect(describeRepeat(1, 'DAYS')).toBe('Every day')
  expect(describeRepeat(2, 'WEEKS')).toBe('Every 2 weeks')
  expect(describeRepeat(1, 'MONTHS')).toBe('Every month')
  expect(describeRepeat(3, 'YEARS')).toBe('Every 3 years')
})
