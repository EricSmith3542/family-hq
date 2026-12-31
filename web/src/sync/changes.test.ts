import type { CrudEntry } from '@powersync/web'
import { expect, test } from 'vitest'
import { toChange } from './changes.ts'

const note = { changeId: 'change-1', seenVersion: 3 }

function entry(fields: Partial<Record<keyof CrudEntry, unknown>>) {
  return { table: 'list_item', id: 'item-1', metadata: JSON.stringify(note), ...fields } as CrudEntry
}

test('a new item is sent with all of its fields', () => {
  expect(toChange(entry({ op: 'PUT', opData: { title: 'Milk', done: 0, version: 0 } }))).toEqual({
    id: 'change-1',
    type: 'CREATE',
    targetId: 'item-1',
    seenVersion: 3,
    title: 'Milk',
    done: false,
    isPrivate: false,
  })
})

test('a new private item says so', () => {
  const opData = { title: 'Gift', done: 0, version: 0, private_to: 'alex' }
  expect(toChange(entry({ op: 'PUT', opData })).isPrivate).toBe(true)
})

test('sharing an item is different from other edits', () => {
  expect(toChange(entry({ op: 'PATCH', opData: { private_to: null } })).share).toBe(true)
  expect(toChange(entry({ op: 'PATCH', opData: { title: 'Gift' } })).share).toBeUndefined()
})

test('an edit is sent with only what changed, plus the whole item as a backup', () => {
  const metadata = JSON.stringify({ ...note, fullItem: { title: 'Milk', done: 1, isPrivate: 1 } })
  expect(toChange(entry({ op: 'PATCH', opData: { done: 1 }, metadata }))).toEqual({
    id: 'change-1',
    type: 'EDIT',
    targetId: 'item-1',
    seenVersion: 3,
    done: true,
    fullItem: { title: 'Milk', done: true, isPrivate: true },
  })
})

test('keeping a deleted item is not mistaken for adding a new one', () => {
  const metadata = JSON.stringify({ ...note, restore: 1, fullItem: { title: 'Milk', done: 1, isPrivate: 1 } })
  const opData = { title: 'Milk', done: 1, version: 3 }
  expect(toChange(entry({ op: 'PUT', opData, metadata }))).toEqual({
    id: 'change-1',
    type: 'RESTORE',
    targetId: 'item-1',
    seenVersion: 3,
    fullItem: { title: 'Milk', done: true, isPrivate: true },
  })
})

test('deleting an item and dismissing a notice are told apart', () => {
  expect(toChange(entry({ op: 'DELETE' })).type).toBe('DELETE')
  expect(toChange(entry({ op: 'DELETE', table: 'notice' })).type).toBe('DISMISS_NOTICE')
})

test('a change with no note is an error, not a silent loss', () => {
  expect(() => toChange(entry({ op: 'DELETE', metadata: undefined }))).toThrow('has no note')
})
