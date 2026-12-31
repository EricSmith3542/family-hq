import { useEffect, useState } from 'react'
import { isOn, isSupported } from '../notifications/push.ts'
import type { FeatureProps } from '../shell/feature.ts'
import { IconBadge } from '../shell/IconBadge.tsx'
import { useOpenReminder } from './openReminder.ts'
import type { Reminder } from './reminder.ts'

/** Warns that this device will stay silent. The Reminders screen explains what to do. */
export function RemindersBadge({ api, account }: FeatureProps) {
  const [silent, setSilent] = useState(false)
  // Checks again when the snooze screen closes, as that reminder may be finished.
  const openId = useOpenReminder()

  useEffect(() => {
    async function check() {
      const on = isSupported() && (await isOn(account))
      setSilent(!on && (await api.get<Reminder[]>('/api/reminders')).length > 0)
    }
    check().catch(() => {}) // Offline. The Reminders screen says so.
  }, [api, account, openId])

  return silent && <IconBadge text="!" meaning="notifications are off on this device" />
}
