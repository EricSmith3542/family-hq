/// <reference types="node" />
import { readFileSync } from 'node:fs'
import { beforeEach, expect, test } from 'vitest'
import { chooseTheme, chosenTheme, THEMES } from './themes.ts'

const css = readFileSync('src/theme/themes.css', 'utf8')

/** The names a theme sets, such as `--page`. */
function namesIn(id: string) {
  const block = css.split(`\n[data-theme='${id}'] {`)[1]?.split('\n}')[0] ?? ''
  return [...block.matchAll(/^ {2}(--[a-z-]+):/gm)].map(([, name]) => name).sort()
}

beforeEach(() => localStorage.clear())

test.each(THEMES)('$name sets everything the layout needs', ({ id }) => {
  expect(namesIn(id)).toEqual(namesIn(THEMES[0].id))
  expect(namesIn(id)).toContain('--page')
})

test('remembers the choice', () => {
  expect(chosenTheme()).toBe('harbor')
  chooseTheme('pop')
  expect(chosenTheme()).toBe('pop')
  expect(document.documentElement.dataset.theme).toBe('pop')
})

test('starts again with the first theme if the chosen one was removed', () => {
  localStorage.setItem('theme', 'no-longer-here')
  expect(chosenTheme()).toBe('harbor')
})
