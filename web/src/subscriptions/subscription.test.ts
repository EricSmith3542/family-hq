import { expect, test } from 'vitest'
import { type Frequency, formatCost, nextRenewal, today } from './subscription.ts'

function next(renewal_date: string | null, frequency: Frequency | null, day: string) {
  return nextRenewal({ renewal_date, frequency, renewal_estimated: 0 }, day)
}

test('a renewal still to come is shown as the email stated it', () => {
  expect(next('2027-01-15', 'MONTHLY', '2026-12-29')).toEqual({ date: '2027-01-15', estimated: false })
  expect(next('2026-12-29', 'MONTHLY', '2026-12-29')).toEqual({ date: '2026-12-29', estimated: false })
})

test('a renewal that has passed is counted on from, and marked as an estimate', () => {
  expect(next('2026-10-15', 'MONTHLY', '2026-12-29')).toEqual({ date: '2027-01-15', estimated: true })
  expect(next('2026-12-01', 'WEEKLY', '2026-12-29')).toEqual({ date: '2026-12-29', estimated: true })
  expect(next('2026-01-10', 'QUARTERLY', '2026-12-29')?.date).toBe('2027-01-10')
  expect(next('2026-01-10', 'HALF_YEARLY', '2026-12-29')?.date).toBe('2027-01-10')
  expect(next('2024-02-29', 'YEARLY', '2026-12-29')?.date).toBe('2027-02-28')
})

test('the end of the month is not lost after a short month', () => {
  expect(next('2027-01-31', 'MONTHLY', '2027-02-10')?.date).toBe('2027-02-28')
  expect(next('2027-01-31', 'MONTHLY', '2027-03-10')?.date).toBe('2027-03-31')
})

test('says nothing when it cannot be known', () => {
  expect(next(null, 'MONTHLY', '2026-12-29')).toBeNull()
  expect(next('2026-10-15', null, '2026-12-29')).toBeNull()
})

test('today is the date where the device is', () => {
  expect(today(new Date(2026, 11, 29, 23, 30))).toBe('2026-12-29')
})

test('an amount is never shown without its currency', () => {
  expect(formatCost('15.99', 'USD')).toContain('15.99')
  expect(formatCost('15.99', null)).toBeNull()
  expect(formatCost(null, null)).toBeNull()
})
