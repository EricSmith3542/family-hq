/** Matches Frequency.java. */
export const FREQUENCIES = {
  WEEKLY: { label: 'Every week', perYear: 52 },
  MONTHLY: { label: 'Every month', perYear: 12 },
  QUARTERLY: { label: 'Every 3 months', perYear: 4 },
  HALF_YEARLY: { label: 'Every 6 months', perYear: 2 },
  YEARLY: { label: 'Every year', perYear: 1 },
}

export type Frequency = keyof typeof FREQUENCIES

/** Matches SubscriptionsController.Listed. Dates are YYYY-MM-DD. */
export type Subscription = {
  id: string
  name: string
  cost: number
  frequency: Frequency
  /** The one that was entered, which may have passed. */
  renewalDate: string
  nextRenewal: string
  /** Null for no reminder. */
  remindDaysBefore: number | null
  isPrivate: boolean
  addedBy: string
  version: number
}

export type Overview = { currency: string; subscriptions: Subscription[] }

/** What is typed in the form. Text, so that a box can be empty. */
export type Draft = {
  name: string
  cost: string
  frequency: Frequency
  renewal: string
  remind: boolean
  daysBefore: string
  isPrivate: boolean
}

export function draftOf(subscription?: Subscription): Draft {
  return {
    name: subscription?.name ?? '',
    cost: subscription?.cost.toFixed(2) ?? '',
    frequency: subscription?.frequency ?? 'MONTHLY',
    renewal: subscription?.nextRenewal ?? '',
    remind: typeof subscription?.remindDaysBefore === 'number',
    daysBefore: String(subscription?.remindDaysBefore ?? 3),
    isPrivate: subscription?.isPrivate ?? false,
  }
}

/** What the server expects. Matches SubscriptionsController.Details. */
export function detailsFrom(draft: Draft, original?: Subscription) {
  return {
    name: draft.name.trim(),
    cost: Number(draft.cost),
    frequency: draft.frequency,
    // Unless it was changed, keeps the date that was entered at first. Otherwise, one that
    // renews on the 31st would stay on the 28th after being edited in February.
    renewalDate: draft.renewal === original?.nextRenewal ? original.renewalDate : draft.renewal,
    remindDaysBefore: draft.remind ? Number(draft.daysBefore) : null,
    isPrivate: draft.isPrivate,
    timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone,
  }
}

export function yearlyCost({ cost, frequency }: Pick<Subscription, 'cost' | 'frequency'>) {
  return cost * FREQUENCIES[frequency].perYear
}

export function formatCost(cost: number, currency: string) {
  return new Intl.NumberFormat(undefined, { style: 'currency', currency }).format(cost)
}

/** Formats a date that has no time, without a time zone moving it to another day. */
export function formatDate(date: string) {
  return new Date(`${date}T00:00:00Z`).toLocaleDateString(undefined, { dateStyle: 'medium', timeZone: 'UTC' })
}

export function describeReminder(daysBefore: number) {
  if (daysBefore === 0) return 'Reminder on the day'
  return `Reminder ${daysBefore} day${daysBefore === 1 ? '' : 's'} before`
}
