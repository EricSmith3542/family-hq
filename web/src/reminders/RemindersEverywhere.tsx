import { useEffect } from 'react'
import { isSupported, refresh } from '../notifications/push.ts'
import type { FeatureProps } from '../shell/feature.ts'
import { closeReminder, openReminder, useOpenReminder } from './openReminder.ts'
import { SnoozeScreen } from './SnoozeScreen.tsx'

/** Shows a tapped reminder over whatever is open, so nothing typed there is lost. */
export function RemindersEverywhere({ api, account }: FeatureProps) {
  const openId = useOpenReminder()

  useEffect(() => {
    // Sent by sw.ts when the app was already open.
    const receive = (event: MessageEvent) => {
      if (event.data?.type === 'OPEN_REMINDER') openReminder(event.data.id)
    }
    navigator.serviceWorker?.addEventListener('message', receive)
    return () => navigator.serviceWorker?.removeEventListener('message', receive)
  }, [])

  // Every time the app opens, even if nobody visits the Reminders screen.
  useEffect(() => {
    if (!isSupported()) return
    refresh(api, account).catch((error) => console.warn('Could not refresh notifications', error))
  }, [api, account])

  return openId && <SnoozeScreen key={openId} api={api} id={openId} onClose={closeReminder} />
}
