import { expect, test } from 'vitest'
import { personFrom } from './people.ts'

test('chooses the person named in the address, or Alex', () => {
  expect(personFrom('?as=sam')).toBe('Sam')
  expect(personFrom('')).toBe('Alex')
  expect(personFrom('?as=someone-else')).toBe('Alex')
})
