import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test, vi } from 'vitest'
import { type Api, Refused } from '../api.ts'
import { detailsFrom, draftOf } from './meals.ts'
import { RecipeForm } from './RecipeForm.tsx'

const post = vi.fn<Api['post']>()
const api: Api = { get: vi.fn(), post, ask: vi.fn() }
const onSaved = vi.fn()

afterEach(() => {
  cleanup()
  vi.resetAllMocks()
})

const type = (label: string, value: string) => fireEvent.change(screen.getByLabelText(label), { target: { value } })
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }))

test('leaves out empty rows and tidies what was typed', () => {
  const draft = draftOf()
  draft.title = ' Pancakes '
  draft.ingredients = [
    { key: '1', name: ' Flour ', quantity: ' ' },
    { key: '2', name: ' ', quantity: '2' },
  ]
  expect(detailsFrom(draft)).toEqual({
    title: 'Pancakes',
    ingredients: [{ name: 'Flour', quantity: null }],
    steps: '',
    isPrivate: false,
  })
})

test('fills in a suggestion, which can be changed before saving', async () => {
  const idea = { title: 'Fried rice', ingredients: [{ name: 'rice', quantity: '1 cup' }], steps: '1. Fry.' }
  render(<RecipeForm api={api} idea={idea} onSaved={onSaved} onClose={vi.fn()} />)
  press('Add ingredient')
  type('Ingredient 2', 'peas')
  press('Save')

  await vi.waitFor(() => expect(onSaved).toHaveBeenCalledOnce())
  expect(post).toHaveBeenCalledWith('/api/meals/recipes', {
    id: expect.any(String),
    details: { ...idea, ingredients: [...idea.ingredients, { name: 'peas', quantity: null }], isPrivate: false },
  })
})

test('keeps what was typed and its id when saving fails', async () => {
  post.mockRejectedValueOnce(new TypeError('Failed to fetch'))
  render(<RecipeForm api={api} onSaved={onSaved} onClose={vi.fn()} />)
  type('Title', 'Soup')
  press('Save')
  await screen.findByText(/Check your connection/)

  post.mockRejectedValueOnce(new Refused('/api/meals/recipes', new Response(null, { status: 409 })))
  press('Save')
  await screen.findByText(/An earlier try had saved this recipe/)
  expect(post.mock.calls[1][1]).toEqual(post.mock.calls[0][1])
  expect(screen.getByLabelText<HTMLInputElement>('Title').value).toBe('Soup')
  expect(onSaved).not.toHaveBeenCalled()
})
