// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'
import { readFileSync } from 'node:fs'
import path from 'node:path'

import AfterglowDesigns from '../components/AfterglowDesigns'
import { AFTERGLOW_DESIGNS, useAfterglowDesignStore } from '../state/afterglowDesignStore'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/**
 * Afterglow's designs on the Saved screen. The native side (AfterglowDesigns.kt) reads and writes
 * the same saved choice: from Afterglow's own buttons on the phone, and the car's.
 */

const KEY = 'ambiance.afterglowDesign'
const native = () => readFileSync(path.resolve(process.cwd(), 'android/app/src/main/java/com/ambiance/hycross/afterglow/AfterglowDesigns.kt'), 'utf8')

beforeEach(() => {
  localStorage.clear()
  useAfterglowDesignStore.setState({ design: 'all' })
})
afterEach(cleanup)

describe('Afterglow designs', () => {
  it('offers the six designs, the chosen one pressed', async () => {
    await act(async () => { render(<AfterglowDesigns />) })
    const buttons = screen.getAllByRole('button')
    expect(buttons.map((b) => b.querySelector('.ag-theme-name').textContent)).toEqual(['Full mix', 'Glow', 'Words', 'Aurora', 'Waves', 'Galaxy'])
    expect(buttons.map((b) => b.getAttribute('aria-pressed'))).toEqual(['true', 'false', 'false', 'false', 'false', 'false'])
  })

  it('chooses one, and saves it in the shape the native side reads', async () => {
    await act(async () => { render(<AfterglowDesigns />) })
    await act(async () => { fireEvent.click(screen.getByRole('button', { name: /^Aurora/ })) })
    expect(screen.getByRole('button', { name: /^Aurora/ }).getAttribute('aria-pressed')).toBe('true')
    expect(JSON.parse(localStorage.getItem(KEY))).toEqual({ state: { design: 'aurora' }, version: 1 })
  })

  it("follows the car's button, and ignores a design it does not know", async () => {
    await act(async () => { render(<AfterglowDesigns />) })
    await act(async () => { window.__ambianceCar.emit('afterglowDesign', { design: 'galaxy' }) })
    expect(useAfterglowDesignStore.getState().design).toBe('galaxy')
    await act(async () => { window.__ambianceCar.emit('afterglowDesign', { design: 'disco' }) })
    useAfterglowDesignStore.getState().setDesign('disco')
    expect(useAfterglowDesignStore.getState().design).toBe('galaxy')
  })

  it('reads the choice again on coming back from Afterglow', async () => {
    localStorage.setItem(KEY, JSON.stringify({ state: { design: 'waves' }, version: 1 }))
    await act(async () => { document.dispatchEvent(new Event('visibilitychange')) })
    expect(useAfterglowDesignStore.getState().design).toBe('waves')
  })

  it('keeps the same designs, order, key and shape as the native side', () => {
    const kt = native()
    const ids = [...kt.matchAll(/const val ([A-Z]+) = "([a-z]+)"/g)]
    expect(ids.map((m) => m[2])).toEqual(AFTERGLOW_DESIGNS.map((d) => d.id))
    expect(kt).toContain(`IDS = listOf(${ids.map((m) => m[1]).join(', ')})`)
    expect(kt).toContain(`NAMES = listOf(${AFTERGLOW_DESIGNS.map((d) => `"${d.name}"`).join(', ')})`)
    expect(kt).toContain(`KEY = "${KEY}"`)
    expect(kt).toContain('getJSONObject("state").optString("design"')
  })
})
