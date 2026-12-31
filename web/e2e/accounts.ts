import { execFileSync } from 'node:child_process'

export const PASSWORD = 'a password for tests'

/** Creates Alex and Sam in the test copy, using the same command people do. */
export default function createAccounts() {
  for (const name of ['Alex', 'Sam']) {
    execFileSync(
      'docker',
      ['exec', '-i', 'family-hq-test-server-1', 'java', '-jar', 'app.jar', 'account'],
      { input: `${name}\n${PASSWORD}\n${PASSWORD}\n` },
    )
  }
}
