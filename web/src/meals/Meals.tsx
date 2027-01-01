import { useCallback, useEffect, useState } from 'react'
import type { FeatureProps } from '../shell/feature.ts'
import { Ideas } from './Ideas.tsx'
import type { Idea, Overview, Recipe } from './meals.ts'
import './meals.css'
import { RecipeForm } from './RecipeForm.tsx'
import { Recipes } from './Recipes.tsx'
import { Stock } from './Stock.tsx'

const SECTIONS = ['Stock', 'Recipes', 'Ideas'] as const

type Section = (typeof SECTIONS)[number]

/** A recipe being added or edited. */
type Editing = { recipe?: Recipe; idea?: Idea }

/** Food in stock, and what to cook with it. Like subscriptions, it needs a connection. */
export function Meals({ api }: FeatureProps) {
  const [overview, setOverview] = useState<Overview | null>(null)
  const [unreachable, setUnreachable] = useState(false)
  const [section, setSection] = useState<Section>('Stock')
  const [editing, setEditing] = useState<Editing | null>(null)

  const load = useCallback(
    () =>
      api.get<Overview>('/api/meals').then(
        (latest) => {
          setOverview(latest)
          setUnreachable(false)
        },
        () => setUnreachable(true),
      ),
    [api],
  )

  useEffect(() => {
    void load()
    const whenVisible = () => {
      if (document.visibilityState === 'visible') void load()
    }
    document.addEventListener('visibilitychange', whenVisible)
    return () => document.removeEventListener('visibilitychange', whenVisible)
  }, [load])

  function show(next: Section) {
    setEditing(null)
    setSection(next)
    void load()
  }

  if (!overview) {
    return unreachable ? <p role="alert">Meals needs a connection to the server.</p> : null
  }
  if (editing) {
    return (
      <RecipeForm
        api={api}
        {...editing}
        onSaved={() => show('Recipes')}
        onClose={() => show(section)}
      />
    )
  }
  return (
    <>
      <nav className="choices sections" aria-label="Meals sections">
        {SECTIONS.map((name) => (
          <button key={name} type="button" aria-pressed={section === name} onClick={() => show(name)}>
            {name}
          </button>
        ))}
      </nav>
      {unreachable && <p role="alert">The server cannot be reached, so this may be out of date.</p>}
      {section === 'Stock' && <Stock api={api} overview={overview} onChanged={load} />}
      {section === 'Recipes' && (
        <Recipes
          api={api}
          overview={overview}
          onChanged={load}
          onAdd={() => setEditing({})}
          onEdit={(recipe) => setEditing({ recipe })}
        />
      )}
      {section === 'Ideas' && (
        <Ideas api={api} overview={overview} onSave={(idea) => setEditing({ idea })} />
      )}
    </>
  )
}
