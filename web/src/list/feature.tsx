import type { Feature } from '../shell/feature.ts'
import { ListBadge } from './ListBadge.tsx'
import { ListScreen } from './ListScreen.tsx'

export const list: Feature = {
  id: 'list',
  name: 'List',
  icon: {
    color: '#2f7d4f',
    symbol: <path d="m4 6 1.5 1.5L8 5M4 12l1.5 1.5L8 11M4 18l1.5 1.5L8 17M12 6h8M12 12h8M12 18h8" />,
  },
  Screen: ListScreen,
  Badge: ListBadge,
}
