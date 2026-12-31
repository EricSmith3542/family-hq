// Checks that `cache-mode: none` is enforced by GitHub, not only by actions that choose to
// follow it. Use it only on pull requests: if it ever fails, the empty entry it asks for can
// be seen only by that pull request.
const { randomUUID } = require('node:crypto')

const token = process.env.ACTIONS_RUNTIME_TOKEN
const service = new URL('/twirp/github.actions.results.api.v1.CacheService/', process.env.ACTIONS_RESULTS_URL)

async function refused(what, method, request) {
  const response = await fetch(new URL(method, service), {
    method: 'POST',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: JSON.stringify(request),
    signal: AbortSignal.timeout(20_000),
  })
  const { ok, code, msg } = await response.json().catch(() => ({}))
  console.log(`${what}: ${response.status} ${JSON.stringify({ ok, code, msg })}`)
  // Any other error could mean that the request was wrong, which would prove nothing.
  return response.status === 403 && code === 'permission_denied'
}

async function main() {
  const key = `feature-bot-test-${randomUUID()}`
  const version = '0'.repeat(64)
  const read = await refused('Reading a cache', 'GetCacheEntryDownloadURL', { key, restore_keys: [], version })
  const save = await refused('Saving a cache', 'CreateCacheEntry', { key, version })
  if (!read || !save) throw new Error('GitHub did not refuse this job access to caches.')
}

main().catch((error) => {
  console.error(error.message)
  process.exitCode = 1
})
