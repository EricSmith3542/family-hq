/** The made-up people. Matches MadeUpPeople.java. */
export const PEOPLE = ['Alex', 'Sam'] as const

export type Person = (typeof PEOPLE)[number]

/** Who to be, from an address such as `/?as=sam`. Alex unless it says otherwise. */
export function personFrom(search: string): Person {
  const name = new URLSearchParams(search).get('as')?.toLowerCase()
  return PEOPLE.find((person) => person.toLowerCase() === name) ?? 'Alex'
}
