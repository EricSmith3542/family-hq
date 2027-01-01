import { Refused } from '../api.ts'

/** Matches FeatureRequest.java. */
export type FeatureRequest = {
  id: string
  request: string
  addedBy: string
  createdAt: string
  status: 'STARTING' | 'RUNNING' | 'QUESTIONS' | 'PULL_REQUEST' | 'FAILED'
  title: string | null
  plan: string | null
  pullRequest: string | null
  runUrl: string | null
  failure: string | null
  failureDetail: string | null
  rounds: Round[]
}

export type Round = {
  number: number
  questions: { question: string; assumption: string }[]
  answer: string | null
}

export type Overview = { isSetUp: boolean; requests: FeatureRequest[] }

/** Matches FeatureRequestController.java. */
export const MAX_LENGTH = 4000

export const STATUSES: Record<FeatureRequest['status'], string> = {
  STARTING: 'Waiting to start',
  RUNNING: 'Claude is working on it. This can take an hour or more.',
  QUESTIONS: 'Claude has questions',
  PULL_REQUEST: 'Ready to review',
  FAILED: 'Not finished',
}

/** Those not listed here need someone to look at the run on GitHub. */
const FAILURES: Record<string, string> = {
  daily_limit: 'The bot has done all it may do for one day.',
  github: 'GitHub refused. The token in .env may have expired, or the bot may be turned off.',
  limit: 'The Claude account has reached its limit.',
  no_changes: 'Claude made no changes. Try describing it differently.',
  protected_files: 'Claude tried to change files that it may not change.',
  run_limit: 'This was too big for one run. Ask for something smaller.',
  setup: 'The bot is not fully set up. Its owner needs to check the steps in its README.',
  sign_in: 'The bot could not sign in to Claude. Its token may be missing or expired.',
  time_limit: 'Claude ran out of time. Ask for something smaller.',
  unreachable: 'GitHub could not be reached.',
}

/** Why it stopped, with anything the bot added, such as when to try again. */
export function describeFailure({ failure, failureDetail }: FeatureRequest) {
  const reason = FAILURES[failure ?? ''] ?? 'Something went wrong.'
  return failureDetail ? `${reason} ${failureDetail}` : reason
}

/** Why the server did not accept something. */
export function describeProblem(error: unknown) {
  const status = error instanceof Refused ? error.status : 0
  if (status === 409) return 'Someone else just did this.'
  if (status === 429) return 'Too many were started in one day. Try again tomorrow.'
  return 'That did not work. Check your connection and try again.'
}

/** Whether it will change without anyone doing something here. */
export function isActive({ status }: FeatureRequest) {
  return status === 'STARTING' || status === 'RUNNING'
}
