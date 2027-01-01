/** Each one is described in themes.css. The first is used until someone chooses. */
export const THEMES = [
  { id: 'harbor', name: 'Harbor' },
  { id: 'midnight', name: 'Midnight' },
  { id: 'meadow', name: 'Meadow' },
  { id: 'pop', name: 'Pop' },
  { id: 'paper', name: 'Paper' },
  { id: 'forest', name: 'Forest' },
] as const

export type ThemeId = (typeof THEMES)[number]['id']

const CHOSEN = 'theme'

/** What was chosen on this device, unless that theme has since been removed. */
export function chosenTheme(): ThemeId {
  const chosen = localStorage.getItem(CHOSEN)
  return (THEMES.find(({ id }) => id === chosen) ?? THEMES[0]).id
}

export function chooseTheme(id: ThemeId) {
  localStorage.setItem(CHOSEN, id)
  showTheme()
}

export function showTheme() {
  document.documentElement.dataset.theme = chosenTheme()
  // Phones color the bar around the app to match.
  const { backgroundColor } = getComputedStyle(document.documentElement)
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', backgroundColor)
}
