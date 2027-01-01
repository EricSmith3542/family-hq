import { list } from './list/feature.tsx'
import { meals } from './meals/feature.tsx'
import { reminders } from './reminders/feature.tsx'
import { requests } from './requests/feature.tsx'
import type { Feature } from './shell/feature.ts'
import { status } from './status/feature.tsx'
import { subscriptions } from './subscriptions/feature.tsx'

/** Every feature, in the order the icons appear. To add one, see web/README.md. */
export const FEATURES: Feature[] = [list, reminders, subscriptions, meals, requests, status]
