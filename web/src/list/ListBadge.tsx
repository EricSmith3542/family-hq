import { useQuery } from '@powersync/react'
import { IconBadge } from '../shell/IconBadge.tsx'

/** Counts the messages waiting on the List screen, so they are not missed from Home. */
export function ListBadge() {
  const { data } = useQuery<{ waiting: number }>('SELECT count(*) AS waiting FROM notice')
  const waiting = data[0]?.waiting ?? 0
  if (waiting === 0) return null
  return <IconBadge text={String(waiting)} meaning={waiting === 1 ? '1 message' : `${waiting} messages`} />
}
