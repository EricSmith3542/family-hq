import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test } from 'vitest'
import type { Account } from '../account/account.ts'
import type { Api } from '../api.ts'
import type { Feature } from './feature.ts'
import { Home } from './Home.tsx'
import { IconBadge } from './IconBadge.tsx'

const account: Account = { memberId: '1', name: 'Sam', deviceId: '2' }
const api: Api = { get: () => Promise.reject(new Error('Not used')), post: async () => {}, ask: () => Promise.reject(new Error('Not used')) }

const drawn: Feature = {
  id: 'drawn',
  name: 'Drawn',
  icon: { symbol: <path d="M4 4h16" />, color: '#123456' },
  Screen: () => null,
  Badge: () => <IconBadge text="2" meaning="2 messages" />,
}
const pictured: Feature = {
  id: 'pictured',
  name: 'Pictured',
  icon: { image: '/icons/pictured.png' },
  Screen: () => null,
}

beforeEach(() => window.history.replaceState(null, '', '/'))
afterEach(cleanup)

test('shows drawn icons, pictures and badges', () => {
  render(<Home features={[drawn, pictured]} api={api} account={account} />)

  const [first, second] = screen.getAllByRole('link')
  expect(first.textContent).toBe('Drawn2, 2 messages')
  expect(first.querySelector('svg path')).not.toBeNull()
  expect(second.textContent).toBe('Pictured')
  expect(second.querySelector('img')?.getAttribute('src')).toBe('/icons/pictured.png')
})

test('opens a feature, but leaves new tabs to the browser', () => {
  render(<Home features={[drawn]} api={api} account={account} />)
  const link = screen.getByRole('link')
  expect(link.getAttribute('href')).toBe('/drawn')

  // Stops the pretend browser from complaining that it cannot open tabs.
  const stop = (event: Event) => event.preventDefault()
  window.addEventListener('click', stop)
  fireEvent.click(link, { metaKey: true })
  window.removeEventListener('click', stop)
  expect(window.location.pathname).toBe('/')

  fireEvent.click(link)
  expect(window.location.pathname).toBe('/drawn')
})
