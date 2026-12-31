import { expect, test } from 'vitest'
import { FEATURES } from './features.ts'

const ids = FEATURES.map(({ id }) => id)

test('every feature has its own address', () => {
  expect(new Set(ids).size).toBe(ids.length)
})

test.each(ids)('/%s is not an address the server or built files use', (id) => {
  expect(id).toMatch(/^[a-z][a-z-]*$/)
  // See Caddyfile, sw.ts and vite.config.ts.
  expect(id).not.toMatch(/^(actuator|api|assets|gmail-connected|icons|sync|write-checkpoint)/)
})
