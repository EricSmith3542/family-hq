import type { Feature } from '../shell/feature.ts'
import { Reminders } from './Reminders.tsx'
import { RemindersBadge } from './RemindersBadge.tsx'
import { RemindersEverywhere } from './RemindersEverywhere.tsx'

export const reminders: Feature = {
  id: 'reminders',
  name: 'Reminders',
  icon: {
    color: '#b8501a',
    symbol: <path d="M6 17V11a6 6 0 0 1 12 0v6l1.5 1.5h-15zM10 21h4M12 3v2" />,
  },
  Screen: Reminders,
  Badge: RemindersBadge,
  Everywhere: RemindersEverywhere,
}
