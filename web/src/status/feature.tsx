import type { Feature } from '../shell/feature.ts'
import { SystemStatus } from './SystemStatus.tsx'

export const status: Feature = {
  id: 'status',
  name: 'Status',
  icon: { color: '#2c6fb3', symbol: <path d="M3 12h4l3-8 4 16 3-8h4" /> },
  Screen: SystemStatus,
}
