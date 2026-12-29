/** Matches Reminder.java. */
export type Reminder = { id: string; title: string; dueAt: string }

export const DELAYS = [
  { minutes: 1, label: '1 minute' },
  { minutes: 10, label: '10 minutes' },
  { minutes: 60, label: '1 hour' },
  { minutes: 24 * 60, label: '1 day' },
]
