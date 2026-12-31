import { expect, test } from 'vitest'
import { describeReminder, detailsFrom, draftOf, type Subscription, yearlyCost } from './subscription.ts'

const rent: Subscription = {
  id: 'rent',
  name: 'Storage',
  cost: 40,
  frequency: 'MONTHLY',
  renewalDate: '2026-01-31',
  nextRenewal: '2026-02-28',
  remindDaysBefore: null,
  isPrivate: false,
  addedBy: 'Alex',
  version: 1,
}

test('works out what each costs in a year', () => {
  expect(yearlyCost({ cost: 5, frequency: 'WEEKLY' })).toBe(260)
  expect(yearlyCost({ cost: 10, frequency: 'MONTHLY' })).toBe(120)
  expect(yearlyCost({ cost: 10, frequency: 'QUARTERLY' })).toBe(40)
  expect(yearlyCost({ cost: 10, frequency: 'HALF_YEARLY' })).toBe(20)
  expect(yearlyCost({ cost: 10, frequency: 'YEARLY' })).toBe(10)
})

test('editing something else keeps the date that was first entered', () => {
  const draft = { ...draftOf(rent), cost: '45.50' }
  expect(detailsFrom(draft, rent)).toMatchObject({ cost: 45.5, renewalDate: '2026-01-31' })
  expect(detailsFrom({ ...draft, renewal: '2026-03-05' }, rent)).toMatchObject({ renewalDate: '2026-03-05' })
})

test('a reminder is optional, and can be on the day itself', () => {
  expect(detailsFrom(draftOf(rent), rent).remindDaysBefore).toBeNull()
  const onTheDay = { ...rent, remindDaysBefore: 0 }
  expect(draftOf(onTheDay).remind).toBe(true)
  expect(detailsFrom(draftOf(onTheDay), onTheDay).remindDaysBefore).toBe(0)
  expect([0, 1, 3].map(describeReminder)).toEqual([
    'Reminder on the day',
    'Reminder 1 day before',
    'Reminder 3 days before',
  ])
})
