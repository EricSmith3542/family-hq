import { PowerSyncContext } from '@powersync/react'
import type { Authenticator, PowerSyncDatabase } from '@powersync/web'
import { useEffect, useRef } from 'react'
import { AccountMenu } from './account/AccountMenu.tsx'
import { SignOutWatcher } from './account/SignOutWatcher.tsx'
import { FEATURES } from './features.ts'
import type { FeatureProps } from './shell/feature.ts'
import { Home } from './shell/Home.tsx'
import { goTo, HOME, usePath } from './shell/navigation.ts'
import { ScreenLink } from './shell/ScreenLink.tsx'
import { SyncStatus } from './sync/SyncStatus.tsx'
import { ThemePicker } from './theme/ThemePicker.tsx'
import { UpdateNotice } from './UpdateNotice.tsx'

type Props = FeatureProps & {
  database: PowerSyncDatabase
  authenticator: Authenticator
  onSignedOut: () => void
}

/** What surrounds every screen, and the choice of which one to show. */
export default function App({ database, authenticator, onSignedOut, ...props }: Props) {
  const path = usePath()
  // Home, unless the address is a feature's.
  const feature = FEATURES.find(({ id }) => path === `/${id}`)
  const heading = useHeadingFocus(path)
  useTappedNotification()

  return (
    // Lets every component below reach the database with usePowerSync().
    <PowerSyncContext.Provider value={database}>
      <SignOutWatcher authenticator={authenticator} />
      <main>
        <title>{feature ? `${feature.name} · Family HQ` : 'Family HQ'}</title>
        <div className="toolbar">
          {feature && (
            <ScreenLink to={HOME} className="home-link">
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="m4 11 8-7 8 7M6 10v10h12V10" />
              </svg>
              Home
            </ScreenLink>
          )}
          <ThemePicker />
        </div>
        <h1 key={path} ref={heading} tabIndex={-1}>
          {feature?.name ?? 'Family HQ'}
        </h1>
        <SyncStatus />
        <UpdateNotice />
        <div key={feature?.id} className="screen">
          {feature ? <feature.Screen {...props} /> : <Home features={FEATURES} {...props} />}
        </div>
        {!feature && <AccountMenu {...props} onSignedOut={onSignedOut} />}
        {FEATURES.map(({ id, Everywhere }) => Everywhere && <Everywhere key={id} {...props} />)}
      </main>
    </PowerSyncContext.Provider>
  )
}

/** Opens the screen that a notification is about. Sent by sw.ts when the app was already open. */
function useTappedNotification() {
  useEffect(() => {
    const receive = (event: MessageEvent) => {
      if (event.data?.type === 'OPEN_SCREEN' && window.location.pathname !== event.data.path) goTo(event.data.path)
    }
    navigator.serviceWorker?.addEventListener('message', receive)
    return () => navigator.serviceWorker?.removeEventListener('message', receive)
  }, [])
}

/** Starts each newly opened screen at its top, for eyes, keyboards and screen readers. */
function useHeadingFocus(path: string) {
  const heading = useRef<HTMLHeadingElement>(null)
  const shown = useRef(path)

  useEffect(() => {
    if (shown.current === path) return
    shown.current = path
    heading.current?.focus({ preventScroll: true })
    window.scrollTo(0, 0)
  }, [path])

  return heading
}
