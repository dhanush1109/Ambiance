// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'
import { readFileSync } from 'node:fs'
import path from 'node:path'

import AfterglowThemes from '../components/AfterglowThemes'
import FavoritesScreen from '../screens/FavoritesScreen'
import { AFTERGLOW_THEMES, useAfterglowThemeStore } from '../state/afterglowThemeStore'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/**
 * Afterglow's themes on the Saved screen: what Show Afterglow puts on the car screen. The car
 * side (CarWebHost) reads the saved choice under the same key and in the same shape, and its own
 * theme button changes it back through an 'afterglowTheme' event.
 */

const src = (p) => readFileSync(path.resolve(process.cwd(), p), 'utf8')

beforeEach(() => {
  window.AmbianceCar = undefined
  useAfterglowThemeStore.setState({ theme: 'music' })
})

afterEach(() => {
  cleanup()
  window.AmbianceCar = undefined
})

describe('Afterglow themes', () => {
  it('offers the four themes, the chosen one pressed', async () => {
    await act(async () => { render(<AfterglowThemes />) })
    const buttons = screen.getAllByRole('button')
    expect(buttons.map((b) => b.querySelector('.ag-theme-name').textContent)).toEqual(AFTERGLOW_THEMES.map((t) => t.name))
    expect(screen.getByRole('button', { name: /^Music/ }).getAttribute('aria-pressed')).toBe('true')
    expect(screen.getByRole('button', { name: /^Speed/ }).getAttribute('aria-pressed')).toBe('false')
  })

  it('chooses a theme, and tells a car screen at once', async () => {
    const afterglowTheme = vi.fn()
    window.AmbianceCar = { afterglowTheme }
    await act(async () => { render(<AfterglowThemes />) })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: /^Trip/ })) })
    expect(useAfterglowThemeStore.getState().theme).toBe('trip')
    expect(afterglowTheme).toHaveBeenCalledWith('trip')
    expect(screen.getByRole('button', { name: /^Trip/ }).getAttribute('aria-pressed')).toBe('true')
  })

  it('ignores a theme it does not know', () => {
    useAfterglowThemeStore.getState().setTheme('disco')
    expect(useAfterglowThemeStore.getState().theme).toBe('music')
  })

  it("follows the car's own theme button", async () => {
    await act(async () => { render(<AfterglowThemes />) })
    await act(async () => { window.__ambianceCar.emit('afterglowTheme', { theme: 'speed' }) })
    expect(useAfterglowThemeStore.getState().theme).toBe('speed')
    expect(screen.getByRole('button', { name: /^Speed/ }).getAttribute('aria-pressed')).toBe('true')
  })

  it('is on the Saved screen, above the looks', async () => {
    await act(async () => { render(<FavoritesScreen />) })
    const heads = [...document.querySelectorAll('h1, h2.section-head')].map((h) => h.textContent.trim())
    expect(heads.slice(0, 4)).toEqual(['Saved', 'Afterglow design', 'Afterglow themes', 'Looks'])
    expect(screen.getByRole('button', { name: /save current/i })).toBeTruthy()
  })

  it('saves under the key and in the shape the car reads', () => {
    const store = src('src/state/afterglowThemeStore.js')
    expect(store).toMatch(/name: 'ambiance\.afterglowTheme'/)
    expect(store).toMatch(/version: 1/)
    const host = src('android/app/src/main/java/com/ambiance/hycross/car/CarWebHost.java')
    expect(host).toMatch(/THEME_KEY = "ambiance\.afterglowTheme"/)
    expect(host).toMatch(/getJSONObject\("state"\)\.optString\("theme"/)
    expect(host).toMatch(/o\.put\("version", 1\)/)
    // the same themes, in the same order, as the car's theme button goes round them
    const ids = AFTERGLOW_THEMES.map((t) => `"${t.id}"`).join(', ')
    expect(host).toContain(`THEMES = Arrays.asList(${ids})`)
  })
})
