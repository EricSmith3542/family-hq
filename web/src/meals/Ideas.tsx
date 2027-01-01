import { useCallback, useEffect, useState } from 'react'
import type { Api } from '../api.ts'
import { compare } from './match.ts'
import { describeAiProblem, type Idea, type Overview } from './meals.ts'
import { RecipeText } from './RecipeText.tsx'

type Props = { api: Api; overview: Overview; onSave: (idea: Idea) => void }

/** Recipes suggested from what is in stock. */
export function Ideas({ api, overview: { isAiSetUp, stock }, onSave }: Props) {
  const [ideas, setIdeas] = useState<Idea[] | null>(null)
  const [askingAgain, setAskingAgain] = useState(false)
  const [problem, setProblem] = useState('')
  const names = stock.map(({ name }) => name)
  const canAsk = isAiSetUp && names.length > 0

  /** Unless `fresh`, the server gives the last ones again while the stock is the same. */
  const ask = useCallback(
    (fresh: boolean) =>
      api.ask<{ recipes: Idea[] }>('/api/meals/ideas', { fresh }).then(
        ({ recipes }) => {
          setIdeas(recipes)
          setProblem('')
          setAskingAgain(false)
        },
        (error) => {
          setProblem(describeAiProblem(error))
          setAskingAgain(false)
        },
      ),
    [api],
  )

  useEffect(() => {
    if (canAsk) void ask(false)
  }, [canAsk, ask])

  function askAgain() {
    setAskingAgain(true)
    setProblem('')
    void ask(true)
  }

  // The first time, it is asking until there is an answer.
  const asking = askingAgain || (ideas === null && !problem)

  if (!isAiSetUp) return <p>Ideas are not set up on this server. The README explains how.</p>
  if (names.length === 0) return <p>Add some food to Stock to get ideas.</p>
  return (
    <>
      <p>
        <small>The names of the food in stock, including your private ones, are sent to Anthropic.</small>
      </p>
      <div className="choices">
        <button type="button" disabled={asking} onClick={askAgain}>
          New ideas
        </button>
      </div>
      {asking && <p role="status">Asking Claude for ideas. This can take a minute or two.</p>}
      {problem && <p role="alert">{problem}</p>}
      {ideas?.length === 0 && <p>No ideas this time.</p>}
      <ul className="recipes">
        {ideas?.map((idea, index) => (
          <li key={index} className="section">
            <h2>{idea.title}</h2>
            <RecipeText recipe={idea} {...compare(idea.ingredients, names)} />
            <div className="choices">
              <button type="button" aria-label={`Save recipe ${idea.title}`} onClick={() => onSave(idea)}>
                Save recipe
              </button>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}
