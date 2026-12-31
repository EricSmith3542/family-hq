import type { Api } from '../api.ts'

/** Matches redirect-uri in the server's application.yaml, which decides the whole address. */
const RETURN_PATH = '/gmail-connected'

type Answer = { code: string; state: string } | 'REFUSED'

let answer: Answer | null = null

/** Leaves the app for Google's page, where the person says yes or no. */
export async function goToGoogle(api: Api) {
  const { url } = await api.get<{ url: string }>('/api/email/google/sign-in')
  window.location.assign(url)
}

/**
 * If the person has just come back from Google, remembers the answer and clears the
 * address. The answer must not stay there, because it is a secret.
 */
export function returnFromGoogle() {
  if (window.location.pathname !== RETURN_PATH) return
  const params = new URLSearchParams(window.location.search)
  const [code, state] = [params.get('code'), params.get('state')]
  answer = code && state ? { code, state } : 'REFUSED'
  window.history.replaceState(null, '', '/')
}

/** The answer, once. It cannot be used twice. */
export function takeGoogleAnswer() {
  const taken = answer
  answer = null
  return taken
}
