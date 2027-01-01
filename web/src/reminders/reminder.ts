/** Matches Reminder.java. */
export type Reminder = {
  id: string
  title: string
  dueAt: string
  isPrivate: boolean
  addedBy: string
  /** Planned for a subscription, rather than typed. */
  isForSubscription: boolean
  /** With repeatUnit, how often it repeats. All three are null if it does not. */
  repeatEvery: number | null
  repeatUnit: RepeatUnit | null
  /** When the round after the current one is. */
  nextAt: string | null
}

export type RepeatUnit = 'DAYS' | 'WEEKS' | 'MONTHS' | 'YEARS'

export const REPEAT_UNITS: { unit: RepeatUnit; label: string }[] = [
  { unit: 'DAYS', label: 'days' },
  { unit: 'WEEKS', label: 'weeks' },
  { unit: 'MONTHS', label: 'months' },
  { unit: 'YEARS', label: 'years' },
]

/** The choices in the Repeats menu, besides not repeating and custom. */
export const PRESETS: { every: number; unit: RepeatUnit }[] = [
  { every: 1, unit: 'DAYS' },
  { every: 1, unit: 'WEEKS' },
  { every: 2, unit: 'WEEKS' },
  { every: 1, unit: 'MONTHS' },
  { every: 1, unit: 'YEARS' },
]

/** Such as "Every day" or "Every 2 weeks". */
export function describeRepeat(every: number, unit: RepeatUnit) {
  const units = unit.toLowerCase()
  return every === 1 ? `Every ${units.slice(0, -1)}` : `Every ${every} ${units}`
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
