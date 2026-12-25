// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { render, cleanup } from '@testing-library/react'
import { act } from 'react'

import HomeScreen from '../screens/HomeScreen'
import { useLightStore } from '../state/lightStore'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/**
 * Home on the car screen (Android Auto) must fit without scrolling. The CSS
 * does the fitting (HomeScreen.css, "the car screen"); these check the
 * structure it needs. Full screen puts the car on one side and every control
 * on the other. The narrow split-view card keeps the phone's order, with
 * every control still there.
 */

function fakeCar() {
  const prefs = new Map()
  return {
    prefsGet: (k) => (prefs.has(k) ? prefs.get(k) : null),
    prefsSet: (k, v) => prefs.set(k, v),
    prefsRemove: (k) => prefs.delete(k),
    lightsState: () => JSON.stringify({ state: 'IDLE' }),
    lightsConnect: () => {},
    lightsDisconnect: () => {},
    lightsWrite: () => {},
    musicSyncState: () => JSON.stringify({ installed: true, on: true, known: true }),
    musicSyncRemember: () => {},
    musicSyncStart: () => {},
    musicSyncStop: () => {},
    musicSyncOpen: () => {},
  }
}

/** The screen is at least 900px wide (the rail layout), or it is not. */
function wide(matches) {
  window.matchMedia = (q) => ({
    matches,
    media: q,
    onchange: null,
    addEventListener() {},
    removeEventListener() {},
    addListener() {},
    removeListener() {},
    dispatchEvent: () => false,
  })
}

async function renderHome() {
  let view
  await act(async () => {
    view = render(<HomeScreen />)
  })
  return view.container
}

/** Every control Home has, found inside `el`. */
function controls(el) {
  return {
    musicSync: !!el.querySelector('.music-sync [role="switch"]'),
    showAfterglow: !!el.querySelector('.music-sync-open'),
    dock: !!el.querySelector('.dock'),
    zones: el.querySelectorAll('.zonechip').length,
    moods: el.querySelectorAll('.home-quickchip').length,
    drift: !!el.querySelector('.home-drift'),
  }
}

const ALL = { musicSync: true, showAfterglow: true, dock: true, zones: 3, moods: 6, drift: true }

describe('Home on the car screen', () => {
  beforeEach(() => {
    window.AmbianceCar = fakeCar()
    useUiStore.setState({ tab: 'home', toast: null })
    useSettingsStore.setState({ musicSync: true, haptics: false, welcomeAnimation: false, autoReconnect: false })
    useLightStore.setState({ driftOn: false, activeMode: null, activeMoodId: null })
  })

  afterEach(() => {
    cleanup()
    delete window.AmbianceCar
    delete window.__ambianceCar
  })

  it('full screen: the car on one side, every control on the other', async () => {
    wide(true)
    const home = (await renderHome()).querySelector('.home')
    expect(home.classList.contains('home-car')).toBe(true)
    expect(home.querySelector('.home-pane-car .carhero')).not.toBeNull()
    expect(controls(home.querySelector('.home-pane-controls'))).toEqual(ALL)
    // nothing left over below the two panes to scroll to
    expect([...home.children].map((c) => c.className)).toEqual(['home-head', 'home-panes'])
  })

  it('full screen: a running effect sits over the car, not in the controls', async () => {
    wide(true)
    useLightStore.setState({ activeMode: { family: 'rgb', index: 1, name: 'Rainbow Gradient' } })
    const home = (await renderHome()).querySelector('.home')
    expect(home.querySelector('.home-pane-car .home-banner')).not.toBeNull()
    expect(home.querySelector('.home-banner').textContent).toContain('Rainbow Gradient')
    expect(controls(home.querySelector('.home-pane-controls'))).toEqual(ALL)
  })

  it('split view: the phone order, with every control', async () => {
    wide(false)
    const home = (await renderHome()).querySelector('.home')
    expect(home.classList.contains('home-car-narrow')).toBe(true)
    expect(home.classList.contains('home-car')).toBe(false)
    expect(controls(home)).toEqual(ALL)
  })

  it('Music Sync leads with a line that reads on its own, and the phone still reads it all', async () => {
    wide(true)
    const sub = (await renderHome()).querySelector('.music-sync-sub')
    const more = sub.querySelector('.music-sync-more')
    expect(sub.textContent.replace(more.textContent, '')).toBe('Afterglow is lighting the cabin')
    expect(sub.textContent).toBe(
      'Afterglow is lighting the cabin: the song’s cover colours on the front and on the handles & feet, and every beat in the brightness. Turn it off to set the lights yourself.',
    )
  })

  it('leaves the phone and the tablet as they were', async () => {
    delete window.AmbianceCar
    wide(true)
    let home = (await renderHome()).querySelector('.home')
    expect(home.className).toBe('home home-tablet')
    cleanup()
    wide(false)
    home = (await renderHome()).querySelector('.home')
    expect(home.className).toBe('home')
  })
})
