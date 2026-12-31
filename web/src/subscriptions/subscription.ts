/** Matches Frequency.java. */
export type Frequency = 'WEEKLY' | 'MONTHLY' | 'QUARTERLY' | 'HALF_YEARLY' | 'YEARLY'

/** A row from this device's database, with the names of the people in it. */
export type Subscription = {
  id: string
  owner_id: string
  /** The only person who can see it, or null when shared. */
  private_to: string | null
  name: string
  cost: string | null
  currency: string | null
  frequency: Frequency | null
  renewal_date: string | null
  renewal_estimated: number
  active: number
  last_email_at: string
  confirmed_at: string | null
  removed_at: string | null
  version: number
  owner_name: string | null
  removed_by_name: string | null
}

export const FREQUENCY_LABELS: Record<Frequency, string> = {
  WEEKLY: 'Every week',
  MONTHLY: 'Every month',
  QUARTERLY: 'Every 3 months',
  HALF_YEARLY: 'Every 6 months',
  YEARLY: 'Every year',
}

const MONTHS: Record<Exclude<Frequency, 'WEEKLY'>, number> = {
  MONTHLY: 1,
  QUARTERLY: 3,
  HALF_YEARLY: 6,
  YEARLY: 12,
}

export type Renewal = { date: string; estimated: boolean }

/**
 * The next renewal, as YYYY-MM-DD, or null if it cannot be known. The date from the email
 * may have passed, so this counts on from it, assuming that the subscription continues.
 */
export function nextRenewal(
  subscription: Pick<Subscription, 'renewal_date' | 'renewal_estimated' | 'frequency'>,
  today: string,
): Renewal | null {
  const { renewal_date: known, frequency } = subscription
  if (!known) return null
  if (known >= today) return { date: known, estimated: subscription.renewal_estimated === 1 }
  if (!frequency) return null
  // Always counted from the first date, so the 31st does not become the 28th for good.
  for (let count = 1; ; count++) {
    const date = frequency === 'WEEKLY' ? addDays(known, 7 * count) : addMonths(known, MONTHS[frequency] * count)
    if (date >= today) return { date, estimated: true }
  }
}

function addDays(date: string, days: number) {
  const result = new Date(`${date}T00:00:00Z`)
  result.setUTCDate(result.getUTCDate() + days)
  return isoDate(result)
}

function addMonths(date: string, months: number) {
  const [year, month, day] = date.split('-').map(Number)
  // Day 0 of the following month is the last day of this one.
  const lastDay = new Date(Date.UTC(year, month + months, 0)).getUTCDate()
  return isoDate(new Date(Date.UTC(year, month - 1 + months, Math.min(day, lastDay))))
}

function isoDate(date: Date) {
  return date.toISOString().slice(0, 10)
}

/** Today where this device is, as YYYY-MM-DD. */
export function today(now = new Date()) {
  return isoDate(new Date(Date.UTC(now.getFullYear(), now.getMonth(), now.getDate())))
}

export function formatCost(cost: string | null, currency: string | null) {
  if (cost === null || currency === null) return null
  return new Intl.NumberFormat(undefined, { style: 'currency', currency }).format(Number(cost))
}

/** Formats a date that has no time, without a time zone moving it to another day. */
export function formatDate(date: string) {
  return new Date(`${date}T00:00:00Z`).toLocaleDateString(undefined, { dateStyle: 'medium', timeZone: 'UTC' })
}
