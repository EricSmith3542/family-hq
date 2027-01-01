import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { type Api, Refused } from '../api.ts'
import { SubscriptionForm } from './SubscriptionForm.tsx'
import type { Subscription } from './subscription.ts'

type Sent = { id: string; details: { cost: number; isPrivate: boolean } }

const post = vi.fn<Api['post']>()
const get = vi.fn()
const onClose = vi.fn()

const lost = new TypeError('Failed to fetch')
const conflict = new Refused('/api/subscriptions', new Response(null, { status: 409 }))

beforeEach(() => vi.stubGlobal('confirm', vi.fn(() => true)))
afterEach(() => {
  cleanup()
  vi.resetAllMocks()
  vi.unstubAllGlobals()
})

/** What was sent the nth time, counting from 0. */
const sent = (time: number) => post.mock.calls[time][1] as Sent

const button = (name: string) => screen.getByRole<HTMLButtonElement>('button', { name })

/** Fills in the form and saves it, but the answer is lost. */
async function addWithLostAnswer({ isPrivate = false } = {}) {
  post.mockRejectedValueOnce(lost)
  render(<SubscriptionForm api={{ get, post, ask: vi.fn() }} onClose={onClose} />)
  fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'Netflix' } })
  fireEvent.change(screen.getByLabelText('Cost'), { target: { value: '5' } })
  fireEvent.change(screen.getByLabelText('Next renewal'), { target: { value: '2026-03-05' } })
  if (isPrivate) fireEvent.click(screen.getByLabelText(/^Private/))
  fireEvent.click(button('Save'))
  await screen.findByText('Not saved. Check your connection and try again.')
}

/** What the server has after the first try. */
function serverHas(changes: Partial<Subscription> = {}) {
  const { id } = sent(0)
  const saved = { id, name: 'Netflix', cost: 5, frequency: 'MONTHLY', renewalDate: '2026-03-05' }
  const rest = { nextRenewal: '2026-03-05', remindDaysBefore: null, isPrivate: false, addedBy: 'Alex', version: 1 }
  get.mockResolvedValueOnce({ currency: 'USD', subscriptions: [{ ...saved, ...rest, ...changes }] })
}

test('sending the same details again closes the form', async () => {
  await addWithLostAnswer()
  fireEvent.click(button('Save'))
  await vi.waitFor(() => expect(onClose).toHaveBeenCalledOnce())
  expect(sent(1)).toEqual(sent(0))
})

test('says that the first save was shared, and lets it be cancelled and added again as private', async () => {
  await addWithLostAnswer()
  fireEvent.click(screen.getByLabelText(/^Private/))
  post.mockRejectedValueOnce(conflict)
  serverHas()
  fireEvent.click(button('Save'))

  await screen.findByText(/The first save had worked/)
  screen.getByText('Shared with everyone')
  screen.getByText(/cannot be made private again/)
  expect(onClose).not.toHaveBeenCalled()
  // Nothing is changed until the person chooses to.
  expect(post).toHaveBeenCalledTimes(2)

  fireEvent.click(button('Mark cancelled and add again'))
  await screen.findByText(/is marked as cancelled/)
  expect(post).toHaveBeenLastCalledWith(`/api/subscriptions/${sent(0).id}/cancel`, { version: 1 })
  expect(post).toHaveBeenCalledTimes(3)

  fireEvent.click(button('Save'))
  await vi.waitFor(() => expect(onClose).toHaveBeenCalledOnce())
  expect(sent(3).details.isPrivate).toBe(true)
  expect(sent(3).id).not.toBe(sent(0).id)
})

test('says that the first save was private, and does not share it', async () => {
  await addWithLostAnswer({ isPrivate: true })
  fireEvent.click(screen.getByLabelText(/^Private/))
  post.mockRejectedValueOnce(conflict)
  serverHas({ isPrivate: true })
  fireEvent.click(button('Save'))

  await screen.findByText('Private, only you')
  expect(screen.queryByRole('button', { name: 'Mark cancelled and add again' })).toBeNull()
  expect(post).toHaveBeenCalledTimes(2)
  expect(onClose).not.toHaveBeenCalled()
})

test('shows the saved cost rather than the one typed later', async () => {
  await addWithLostAnswer()
  fireEvent.change(screen.getByLabelText('Cost'), { target: { value: '7' } })
  post.mockRejectedValueOnce(conflict)
  serverHas()
  fireEvent.click(button('Save'))

  await screen.findByText('$5.00')
  expect(screen.queryByText('$7.00')).toBeNull()
})

test('keeps it when someone else changed it before it was cancelled', async () => {
  await addWithLostAnswer()
  fireEvent.click(screen.getByLabelText(/^Private/))
  post.mockRejectedValueOnce(conflict)
  serverHas()
  fireEvent.click(button('Save'))
  await screen.findByText('$5.00')

  post.mockRejectedValueOnce(conflict)
  serverHas({ cost: 6, version: 2 })
  fireEvent.click(button('Mark cancelled and add again'))
  await screen.findByText('$6.00')
  screen.getByText(/Someone else just changed/)
})

test('without a connection to load it, still says that the first save had worked', async () => {
  await addWithLostAnswer()
  fireEvent.change(screen.getByLabelText('Cost'), { target: { value: '7' } })
  post.mockRejectedValueOnce(conflict)
  get.mockRejectedValueOnce(lost)
  fireEvent.click(button('Save'))

  await screen.findByText(/The first save had worked/)
  expect(screen.getByLabelText<HTMLInputElement>('Cost').value).toBe('7')
  expect(onClose).not.toHaveBeenCalled()
})

test('says when the first save is no longer in the list, and adds it as a new one', async () => {
  await addWithLostAnswer()
  post.mockRejectedValueOnce(conflict)
  get.mockResolvedValueOnce({ currency: 'USD', subscriptions: [] })
  fireEvent.click(button('Save'))

  await screen.findByText(/no longer in the list/)
  fireEvent.click(button('Save'))
  await vi.waitFor(() => expect(onClose).toHaveBeenCalledOnce())
  expect(sent(2).id).not.toBe(sent(0).id)
})
