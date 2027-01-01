import type { Feature } from '../shell/feature.ts'
import { Meals } from './Meals.tsx'

export const meals: Feature = {
  id: 'meals',
  name: 'Meals',
  icon: { color: '#a8521a', symbol: <path d="M5 10h14v7a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3zM3 10h18M9 7V4M15 7V4" /> },
  Screen: Meals,
}
