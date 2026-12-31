import type { ComponentType, ReactNode } from 'react'
import type { Account } from '../account/account.ts'
import type { Api } from '../api.ts'

/** What every part of a feature receives. */
export type FeatureProps = { api: Api; account: Account }

/**
 * Either a simple line drawing, which each theme colors in its own way, or a picture
 * that looks the same in every theme.
 */
export type Icon =
  | {
      /** What goes inside an <svg> that is 24 by 24, drawn with lines. */
      symbol: ReactNode
      /** Dark enough for white lines to show on it. */
      color: string
    }
  | {
      /** The address of a square PNG or SVG in public/, such as /icons/meals.png. */
      image: string
    }

/** Everything the app needs to know about a feature. Listed in features.ts. */
export type Feature = {
  /** The address, such as /list for `list`. Changing it breaks saved links. */
  id: string
  /** Shown under the icon and at the top of the screen. Keep it short. */
  name: string
  icon: Icon
  Screen: ComponentType<FeatureProps>
  /** Shown on the icon when something needs attention. See IconBadge. */
  Badge?: ComponentType<FeatureProps>
  /** Runs whichever screen is open, for things that can happen at any time. */
  Everywhere?: ComponentType<FeatureProps>
}
