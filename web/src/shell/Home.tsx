import type { Feature, FeatureProps } from './feature.ts'
import { FeatureIcon } from './FeatureIcon.tsx'
import { ScreenLink } from './ScreenLink.tsx'

/** One icon for each feature, like the apps on a phone. */
export function Home({ features, ...props }: FeatureProps & { features: Feature[] }) {
  return (
    <nav aria-label="Features">
      <ul className="home">
        {features.map(({ id, name, icon, Badge }) => (
          <li key={id}>
            <ScreenLink to={`/${id}`}>
              <FeatureIcon icon={icon} />
              <span>{name}</span>
              {Badge && <Badge {...props} />}
            </ScreenLink>
          </li>
        ))}
      </ul>
    </nav>
  )
}
