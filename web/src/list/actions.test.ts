import type { AbstractPowerSyncDatabase } from '@powersync/web'
import { expect, test, vi } from 'vitest'
import { keepItem } from './actions.ts'

function databaseWith(notice: { item_id: string | null } | null) {
  const execute = vi.fn()
  const tx = { execute, getOptional: async () => notice }
  const database = { execute, writeTransaction: (run: (t: typeof tx) => unknown) => run(tx) }
  return { execute, database: database as unknown as AbstractPowerSyncDatabase }
}

test('Keep leaves the message alone when it cannot restore the item', async () => {
  const { database, execute } = databaseWith({ item_id: null })
  await expect(keepItem(database, 'alex', 'notice-1')).rejects.toThrow('have not arrived')
  expect(execute).not.toHaveBeenCalled()
})

test('Keep restores the item, then dismisses the message', async () => {
  const { database, execute } = databaseWith({ item_id: 'item-1' })
  await keepItem(database, 'alex', 'notice-1')
  expect(execute.mock.calls.map(([sql]) => sql.trim().split(' ')[0])).toEqual(['INSERT', 'UPDATE'])
})
