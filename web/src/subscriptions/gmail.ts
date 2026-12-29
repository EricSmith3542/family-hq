import type { Api } from '../api.ts'

/** Must match an address registered with Google. See the README. */
const RETURN_PATH = '/gmail-connected'

const STORAGE_KEY = 'before-google'

type Answer = { code: string; state: string } | 'REFUSED'

let answer: Answer | null = null

/** Leaves the app for Google's page, where the person says yes or no. */
export async function goToGoogle(api: Api) {
  const returnTo = encodeURIComponent(window.location.origin + RETURN_PATH)
  const { url } = await api.get<{ url: string }>(`/api/email/google/sign-in?returnTo=${returnTo}`)
  sessionStorage.setItem(STORAGE_KEY, window.location.search)
  window.location.assign(url)
}

/**
 * If the person has just come back from Google, remembers the answer and puts the address
 * back as it was. The answer must not stay in the address, because it is a secret.
 */
export function returnFromGoogle() {
  if (window.location.pathname !== RETURN_PATH) return
  const params = new URLSearchParams(window.location.search)
  const [code, state] = [params.get('code'), params.get('state')]
  answer = code && state ? { code, state } : 'REFUSED'
  window.history.replaceState(null, '', `/${sessionStorage.getItem(STORAGE_KEY) ?? ''}`)
  sessionStorage.removeItem(STORAGE_KEY)
}

/** The answer, once. It cannot be used twice. */
export function takeGoogleAnswer() {
  const taken = answer
  answer = null
  return taken
}
