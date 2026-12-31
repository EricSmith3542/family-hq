import { useQuery } from '@powersync/react'
import { IconBadge } from '../shell/IconBadge.tsx'

/** Counts what is marked "Not checked yet", as a scan can find it while nobody is looking. */
export function SubscriptionsBadge() {
  const { data } = useQuery<{ unchecked: number }>(
    `SELECT count(*) AS unchecked FROM subscription
     WHERE confirmed_at IS NULL AND removed_at IS NULL AND active = 1`,
  )
  const unchecked = data[0]?.unchecked ?? 0
  if (unchecked === 0) return null
  return <IconBadge text={String(unchecked)} meaning={`${unchecked} to check`} />
}
