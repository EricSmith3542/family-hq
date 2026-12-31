import type { FeatureProps } from '../shell/feature.ts'
import { DeletedItems } from './DeletedItems.tsx'
import { List } from './List.tsx'
import { Notices } from './Notices.tsx'

export function ListScreen({ account }: FeatureProps) {
  return (
    <>
      <Notices />
      <DeletedItems me={account.memberId} />
      <List me={account.memberId} />
    </>
  )
}
