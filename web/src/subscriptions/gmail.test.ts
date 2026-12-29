import { afterEach, expect, test } from 'vitest'
import { returnFromGoogle, takeGoogleAnswer } from './gmail.ts'

afterEach(() => {
  sessionStorage.clear()
  window.history.replaceState(null, '', '/')
})

test('coming back from Google restores who the person was, and hides the secret', () => {
  sessionStorage.setItem('before-google', '?as=sam')
  window.history.replaceState(null, '', '/gmail-connected?code=c1&state=s1')

  returnFromGoogle()

  expect(window.location.pathname + window.location.search).toBe('/?as=sam')
  expect(takeGoogleAnswer()).toEqual({ code: 'c1', state: 's1' })
  expect(takeGoogleAnswer()).toBeNull()
})

test('saying no at Google is not an answer to send', () => {
  window.history.replaceState(null, '', '/gmail-connected?error=access_denied&state=s1')
  returnFromGoogle()
  expect(takeGoogleAnswer()).toBe('REFUSED')
})

test('any other address is left alone', () => {
  window.history.replaceState(null, '', '/?as=sam&code=c1&state=s1')
  returnFromGoogle()
  expect(window.location.search).toBe('?as=sam&code=c1&state=s1')
  expect(takeGoogleAnswer()).toBeNull()
})
