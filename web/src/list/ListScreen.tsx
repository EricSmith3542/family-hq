import { DeletedItems } from './DeletedItems.tsx'
import { Notices } from './Notices.tsx'
import { SharedList } from './SharedList.tsx'

export function ListScreen() {
  return (
    <>
      <Notices />
      <DeletedItems />
      <SharedList />
    </>
  )
}
