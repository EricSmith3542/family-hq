import { afterEach, expect, test } from 'vitest'
import { returnFromGoogle, takeGoogleAnswer } from './gmail.ts'

afterEach(() => window.history.replaceState(null, '', '/'))

test('coming back from Google takes the secret out of the address', () => {
  window.history.replaceState(null, '', '/gmail-connected?code=c1&state=s1')

  returnFromGoogle()

  expect(window.location.pathname + window.location.search).toBe('/subscriptions')
  expect(takeGoogleAnswer()).toEqual({ code: 'c1', state: 's1' })
  expect(takeGoogleAnswer()).toBeNull()
})

test('saying no at Google is not an answer to send', () => {
  window.history.replaceState(null, '', '/gmail-connected?error=access_denied&state=s1')
  returnFromGoogle()
  expect(takeGoogleAnswer()).toBe('REFUSED')
})

test('any other address is left alone', () => {
  window.history.replaceState(null, '', '/?code=c1&state=s1')
  returnFromGoogle()
  expect(window.location.search).toBe('?code=c1&state=s1')
  expect(takeGoogleAnswer()).toBeNull()
})
