import type { Feature } from '../shell/feature.ts'
import { Subscriptions } from './Subscriptions.tsx'

export const subscriptions: Feature = {
  id: 'subscriptions',
  name: 'Subscriptions',
  icon: { color: '#7a4bb0', symbol: <path d="M3 6h18v12H3zM3 10h18M7 14.5h4" /> },
  Screen: Subscriptions,
}
