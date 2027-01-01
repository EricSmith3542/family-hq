import { expect, test } from 'vitest'
import { describeFailure, type FeatureRequest, isActive } from './request.ts'

const meals: FeatureRequest = {
  id: 'meals',
  request: 'Add meals',
  addedBy: 'Alex',
  createdAt: '2026-01-31T10:00:00Z',
  status: 'FAILED',
  title: null,
  plan: null,
  pullRequest: null,
  runUrl: null,
  failure: null,
  failureDetail: null,
  rounds: [],
}

test('says why a request stopped, and what the bot added', () => {
  expect(describeFailure({ ...meals, failure: 'no_changes' })).toMatch(/^Claude made no changes/)
  expect(describeFailure({ ...meals, failure: 'daily_limit', failureDetail: 'Try again after 9:00.' })).toBe(
    'The bot has done all it may do for one day. Try again after 9:00.',
  )
  // One that this version of the app does not know.
  expect(describeFailure({ ...meals, failure: 'new_reason' })).toBe('Something went wrong.')
})

test('checks for news only while the bot has something to do', () => {
  expect(isActive({ ...meals, status: 'STARTING' })).toBe(true)
  expect(isActive({ ...meals, status: 'RUNNING' })).toBe(true)
  expect(isActive({ ...meals, status: 'QUESTIONS' })).toBe(false)
  expect(isActive(meals)).toBe(false)
})
