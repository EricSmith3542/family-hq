import type { MouseEvent, ReactNode } from 'react'
import { addressOf, goTo } from './navigation.ts'

type Props = { to: string; className?: string; children: ReactNode }

/** Opens a screen without reloading the page. A real link, so it can open in a new tab. */
export function ScreenLink({ to, className, children }: Props) {
  function open(event: MouseEvent) {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    goTo(to)
  }

  return (
    <a href={addressOf(to)} className={className} onClick={open}>
      {children}
    </a>
  )
}
