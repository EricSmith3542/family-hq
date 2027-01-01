import type { Feature } from '../shell/feature.ts'
import { Requests } from './Requests.tsx'

export const requests: Feature = {
  id: 'requests',
  name: 'Requests',
  icon: {
    color: '#1f6f8b',
    symbol: <path d="M4 5h16v11h-9l-4 4v-4H4zM12 7.5v6M9 10.5h6" />,
  },
  Screen: Requests,
}
