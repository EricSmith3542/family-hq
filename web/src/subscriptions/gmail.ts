import type { Api } from '../api.ts'

/** Matches redirect-uri in the server's application.yaml, which decides the whole address. */
const RETURN_PATH = '/gmail-connected'

/** The screen that shows the result. See feature.tsx. */
const SCREEN = '/subscriptions'

type Answer = { code: string; state: string } | 'REFUSED'

let answer: Answer | null = null

/** Leaves the app for Google's page, where the person says yes or no. */
export async function goToGoogle(api: Api) {
  const { url } = await api.get<{ url: string }>('/api/email/google/sign-in')
  window.location.assign(url)
}

/**
 * If the person has just come back from Google, remembers the answer and shows the
 * Subscriptions screen. This replaces the address in the browser's history too, because
 * the answer is a secret.
 */
export function returnFromGoogle() {
  if (window.location.pathname !== RETURN_PATH) return
  const params = new URLSearchParams(window.location.search)
  const [code, state] = [params.get('code'), params.get('state')]
  answer = code && state ? { code, state } : 'REFUSED'
  window.history.replaceState(null, '', SCREEN)
}

/** The answer, once. It cannot be used twice. */
export function takeGoogleAnswer() {
  const taken = answer
  answer = null
  return taken
}
