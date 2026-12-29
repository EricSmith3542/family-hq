import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { SystemStatus } from './SystemStatus.tsx'

afterEach(() => {
  cleanup()
  vi.unstubAllGlobals()
})

function respond(responses: { server: number; database: number }) {
  vi.stubGlobal(
    'fetch',
    vi.fn(async (path: string) => {
      const code = path.endsWith('/database') ? responses.database : responses.server
      return Response.json({ status: code === 200 ? 'UP' : 'DOWN' }, { status: code })
    }),
  )
}

function statusOf(name: string) {
  return screen.getByText(name).nextElementSibling?.textContent
}

test('shows that everything is working', async () => {
  respond({ server: 200, database: 200 })
  render(<SystemStatus />)
  await vi.waitFor(() => expect(statusOf('Server')).toBe('working'))
  expect(statusOf('Database')).toBe('working')
})

test('shows a database problem while the server is working', async () => {
  respond({ server: 200, database: 503 })
  render(<SystemStatus />)
  await vi.waitFor(() => expect(statusOf('Database')).toBe('not working'))
  expect(statusOf('Server')).toBe('working')
})

test('does not guess about the database when the server cannot be reached', async () => {
  vi.stubGlobal('fetch', vi.fn().mockRejectedValue(new TypeError('Failed to fetch')))
  render(<SystemStatus />)
  await vi.waitFor(() => expect(statusOf('Server')).toBe('not working'))
  expect(statusOf('Database')).toBe('unknown')
})
