/** Matches Reminder.java. */
export type Reminder = {
  id: string
  title: string
  dueAt: string
  isPrivate: boolean
  addedBy: string
  /** Planned for a subscription, rather than typed. */
  isForSubscription: boolean
}

/** The choices on the snooze screen. */
export const DELAYS = [
  { minutes: 1, label: '1 minute' },
  { minutes: 10, label: '10 minutes' },
  { minutes: 60, label: '1 hour' },
  { minutes: 24 * 60, label: '1 day' },
]

/** What is typed in each box. Text, so that a box can be empty. */
export type Delay = { hours: string; minutes: string; seconds: string }

export const NO_DELAY: Delay = { hours: '', minutes: '', seconds: '' }

/** Over 59 is fine, such as 90 minutes. All three together stay within the server's limit of a year. */
export const UNITS = [
  { unit: 'hours', label: 'Hours', max: 8760 },
  { unit: 'minutes', label: 'Minutes', max: 999 },
  { unit: 'seconds', label: 'Seconds', max: 999 },
] as const

/** An empty box counts as 0. */
export function secondsIn({ hours, minutes, seconds }: Delay) {
  return Number(hours) * 3600 + Number(minutes) * 60 + Number(seconds)
}
