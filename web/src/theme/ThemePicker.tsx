import { useState } from 'react'
import { chooseTheme, chosenTheme, type ThemeId, THEMES } from './themes.ts'

/** For comparing styles until one is chosen. Remembered on this device only. */
export function ThemePicker() {
  const [theme, setTheme] = useState(chosenTheme)

  function change(id: ThemeId) {
    chooseTheme(id)
    setTheme(id)
  }

  return (
    <label className="theme-picker">
      Theme
      <select value={theme} onChange={(event) => change(event.target.value as ThemeId)}>
        {THEMES.map(({ id, name }) => (
          <option key={id} value={id}>
            {name}
          </option>
        ))}
      </select>
    </label>
  )
}
