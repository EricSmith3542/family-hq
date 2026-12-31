import type { CSSProperties } from 'react'
import type { Icon } from './feature.ts'

/** Decoration only: always show the feature's name next to it. */
export function FeatureIcon({ icon }: { icon: Icon }) {
  if ('image' in icon) return <img className="icon" src={icon.image} alt="" />
  return (
    <span className="icon symbol" style={{ '--tint': icon.color } as CSSProperties}>
      <svg viewBox="0 0 24 24" aria-hidden="true">
        {icon.symbol}
      </svg>
    </span>
  )
}
