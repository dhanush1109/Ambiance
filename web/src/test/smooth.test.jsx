/**
 * The third motion pass, part two: smooth under the finger, still when idle.
 *
 * One move of a finger on the colour pad used to run some five hundred
 * components, restart twenty-five fades, restyle every element on the page and
 * save the lights three times. And a screen nobody touched drew sixty frames a
 * second. These pin what stopped that.
 */
// @vitest-environment jsdom
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, fireEvent, cleanup, screen } from '@testing-library/react'
import { act } from 'react'

import ColorField from '../components/ColorField'
import ColorSheet from '../components/ColorSheet'
import LightVars from '../components/LightVars'
import EffectsScreen from '../screens/EffectsScreen'
import { controller } from '../services/controller'
import { holdLight, showLight } from '../services/lightVars'
import { useLightStore } from '../state/lightStore'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'

const srcDir = path.resolve(process.cwd(), 'src')
const src = (p) => readFileSync(path.join(srcDir, p), 'utf8')
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const block = (css, selector) =>
  css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))?.[0] ?? ''

const page = document.documentElement
const zone = (hex) => ({ hex, brightness: 5 })
const finger = (el, type, x, y) => {
  const ev = new MouseEvent(type, { bubbles: true, clientX: x, clientY: y })
  Object.defineProperty(ev, 'pointerId', { value: 1 })
  Object.defineProperty(ev, 'isPrimary', { value: true })
  fireEvent(el, ev)
}
const prep = (el, width = 300, height = 160) => {
  el.setPointerCapture = () => {}
  el.releasePointerCapture = () => {}
  el.getBoundingClientRect = () => ({ left: 0, top: 0, right: width, bottom: height, width, height, x: 0, y: 0 })
  return el
}

beforeEach(() => {
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  useSettingsStore.setState({ haptics: false, musicSync: false })
  useLightStore.setState({
    power: true, selectedZone: 3, activeMode: null, activeMoodId: null,
    zones: { 1: zone('#ff8a3d'), 2: zone('#ff8a3d'), 3: zone('#ff8a3d') },
  })
  window.matchMedia = (q) => ({
    matches: false, media: q, onchange: null, addEventListener() {}, removeEventListener() {},
    addListener() {}, removeListener() {}, dispatchEvent: () => false,
  })
})

afterEach(() => {
  holdLight(false)
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

/* ------------------------------------------------------------------ */

describe('the live colour reaches the stylesheet by a road of its own', () => {
  it('no longer goes through App, which is every screen at once', () => {
    const app = src('App.jsx')
    expect(app).not.toMatch(/dominantHex|useLightStore/)
    expect(app).toMatch(/<LightVars \/>/)
    // nor through all of Home
    const home = src('screens/HomeScreen.jsx')
    const whole = home.slice(home.indexOf('export default function HomeScreen'))
    expect(whole).not.toMatch(/s\.zones/)
  })

  it('writes the colour, its two haloes, and the ink that reads on it', () => {
    render(<LightVars />)
    act(() => useLightStore.getState().setZoneColor(3, '#0000ff'))
    expect(page.style.getPropertyValue('--light')).toBe('#0000ff')
    expect(page.style.getPropertyValue('--light-soft')).toBe('rgba(0, 0, 255, 0.18)')
    expect(page.style.getPropertyValue('--light-glow')).toBe('rgba(0, 0, 255, 0.55)')
    expect(page.style.getPropertyValue('--on-light')).toBe('#ffffff')
    act(() => useLightStore.getState().setZoneColor(3, '#ffe08a'))
    expect(page.style.getPropertyValue('--on-light')).toBe('#000000')
  })

  it('tells only the places that show it while a handle is held, and the page after', () => {
    document.body.insertAdjacentHTML('beforeend', '<div class="ambient-backdrop"></div><div class="dock"></div>')
    const shown = [...document.querySelectorAll('.ambient-backdrop, .dock')]
    showLight('#112233')

    holdLight(true)
    showLight('#445566')
    showLight('#778899')
    expect(page.hasAttribute('data-light-held')).toBe(true)
    expect(page.style.getPropertyValue('--light')).toBe('#112233')
    for (const el of shown) expect(el.style.getPropertyValue('--light')).toBe('#778899')

    holdLight(false)
    expect(page.style.getPropertyValue('--light')).toBe('#778899')
    // nothing is left on them that could go stale
    for (const el of shown) {
      expect(el.getAttribute('style') || '').toBe('')
      el.remove()
    }
    expect(page.hasAttribute('data-light-held')).toBe(false)
  })

  it('catches the page up before the fades come back', () => {
    // The other way round, the whole page would glide to a colour the finger had
    // reached long ago
    const js = src('services/lightVars.js')
    const after = js.slice(js.indexOf('if (light) write(page, light)'))
    const [styled, back] = ['getComputedStyle(page)', "removeAttribute('data-light-held')"].map((s) => after.indexOf(s))
    expect(styled).toBeGreaterThan(-1)
    expect(back).toBeGreaterThan(styled)
  })
})

describe('nothing fades to a colour that is under a finger', () => {
  it('marks the page while a handle is held, and not a moment longer', () => {
    const { container, unmount } = render(<ColorField hex="#ff8a3d" onChange={() => {}} onCommit={() => {}} />)
    const pad = prep(container.querySelector('.colorfield-pad'))
    finger(pad, 'pointerdown', 100, 50)
    expect(page.hasAttribute('data-light-held')).toBe(true)
    finger(pad, 'pointerup', 100, 50)
    expect(page.hasAttribute('data-light-held')).toBe(false)

    // closed with the finger still down
    finger(pad, 'pointerdown', 100, 50)
    unmount()
    expect(page.hasAttribute('data-light-held')).toBe(false)
  })

  it('covers everything that is drawn in the light and fades', () => {
    const held = [...src('theme/glass.css').matchAll(/:root\[data-light-held\] (\.[\w-]+)/g)].map((m) => m[1])
    for (const known of ['.lit', '.home-swatch', '.colorbtn-swatch', '.brightness-seg', '.power-ring', '.carhero-wash']) {
      expect(held, known).toContain(known)
    }
    expect(block(src('theme/tokens.css'), ':root[data-light-held]')).toMatch(/transition:\s*none/)

    // and whatever is added later: a property drawn from --light, on something
    // that eases that very property, has to be in the list too
    const files = []
    const walk = (dir) => {
      for (const name of readdirSync(dir)) {
        const p = path.join(dir, name)
        if (statSync(p).isDirectory()) walk(p)
        else if (name.endsWith('.css')) files.push(p)
      }
    }
    walk(srcDir)
    const eased = {} // class -> transition text
    const lit = [] // [class, property]
    for (const f of files) {
      const css = readFileSync(f, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')
      for (const [, sel, body] of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
        if (/data-light-held/.test(sel)) continue
        for (const one of sel.split(',')) {
          const cls = one.trim().match(/(\.[\w-]+)[^\s.]*$/)?.[1]
          if (!cls) continue
          const t = body.match(/transition:\s*([^;]+)/)?.[1]
          if (t) eased[cls] = `${eased[cls] ?? ''} ${t}`
          for (const [, prop, value] of body.matchAll(/([\w-]+):\s*([^;]+)/g)) {
            if (/var\(--(light|on-light)/.test(value)) lit.push([cls, prop === 'background' ? 'background-color' : prop])
          }
        }
      }
    }
    expect(lit.length).toBeGreaterThan(4)
    for (const [cls, prop] of lit) {
      if (new RegExp(`(^|[\\s,])${prop}\\s`).test(eased[cls] ?? '')) {
        expect(held, `${cls} eases ${prop}, which is drawn from --light`).toContain(cls)
      }
    }
  })
})

/* ------------------------------------------------------------------ */

describe('a colour drag, on its way to the store and the lights', () => {
  const drag = () => {
    const sent = vi.spyOn(controller, 'setColor')
    render(<ColorSheet open onClose={() => {}} />)
    const pad = prep(document.querySelector('.colorfield-pad'))
    let saved = 0
    const stop = useLightStore.subscribe((s, p) => { if (s.zones !== p.zones) saved += 1 })
    return { sent, pad, saves: () => saved, stop }
  }

  it('draws each move once, sent or not', () => {
    vi.useFakeTimers()
    const { pad, saves, stop } = drag()
    finger(pad, 'pointerdown', 40, 40)
    for (let i = 1; i <= 9; i += 1) {
      act(() => { vi.advanceTimersByTime(16) })
      finger(pad, 'pointermove', 40 + i * 9, 40 + i * 4)
    }
    // the first is sent and drawn by the sending; the rest are drawn here
    expect(saves()).toBe(10)
    act(() => { vi.advanceTimersByTime(300) }) // the last one is sent on its own
    expect(saves(), 'sending what is already drawn draws nothing').toBe(10)
    finger(pad, 'pointerup', 121, 76)
    stop()
  })

  it('gives the hand the last word, on the screen as well', () => {
    vi.useFakeTimers()
    const { sent, pad, stop } = drag()
    finger(pad, 'pointerdown', 150, 80)
    const picked = sent.mock.lastCall[1]
    // a mood, or a word to the car, while the finger lies still
    act(() => { useLightStore.getState().applyPair({ hex: '#00ff00' }, { hex: '#0000ff' }, 'some-mood') })
    finger(pad, 'pointerup', 150, 80)
    // the lights go to the colour under the finger, so the car must show it
    expect(sent.mock.lastCall[1]).toBe(picked)
    const { zones } = useLightStore.getState()
    expect([zones[1].hex, zones[2].hex, zones[3].hex]).toEqual([picked, picked, picked])
    stop()
  })

  it('never sends an older colour after a newer one', () => {
    vi.useFakeTimers()
    const { sent, pad, stop } = drag()
    finger(pad, 'pointerdown', 40, 40) // sent
    act(() => { vi.advanceTimersByTime(60) })
    finger(pad, 'pointermove', 120, 60) // waits its turn
    act(() => { vi.advanceTimersByTime(60) })
    finger(pad, 'pointermove', 240, 90) // sent, 120ms after the first
    const newest = sent.mock.lastCall[1]
    // Here the finger rests. The colour that was still waiting used to go out
    // now, and the lights stepped back to it.
    act(() => { vi.advanceTimersByTime(500) })
    expect(sent.mock.lastCall[1]).toBe(newest)
    expect(sent).toHaveBeenCalledTimes(2)
    stop()
  })
})

describe('saving on the phone', () => {
  const phone = async () => {
    vi.resetModules()
    const disk = new Map()
    const writes = []
    vi.doMock('@capacitor/preferences', () => ({
      Preferences: {
        get: async ({ key }) => ({ value: disk.get(key) ?? null }),
        set: async ({ key, value }) => { writes.push([key, value]); disk.set(key, value) },
        remove: async ({ key }) => { disk.delete(key) },
      },
    }))
    window.Capacitor = { isNativePlatform: () => true }
    const { storage } = await import('../services/storage')
    return { storage, disk, writes }
  }
  const hide = (state) => {
    Object.defineProperty(document, 'visibilityState', { value: state, configurable: true })
    document.dispatchEvent(new Event('visibilitychange'))
  }

  afterEach(() => {
    delete window.Capacitor
    vi.doUnmock('@capacitor/preferences')
    Object.defineProperty(document, 'visibilityState', { value: 'visible', configurable: true })
  })

  it('writes the newest colour of a drag, not every one', async () => {
    const { storage, writes } = await phone()
    await storage.getItem('ambiance.light') // the plugin is loaded
    vi.useFakeTimers()
    for (let i = 0; i < 20; i += 1) await storage.setItem('ambiance.light', `{"n":${i}}`)
    expect(writes).toHaveLength(0)
    // what waits is still what is saved, to anyone who asks
    expect(await storage.getItem('ambiance.light')).toBe('{"n":19}')
    await vi.advanceTimersByTimeAsync(100)
    expect(writes).toEqual([['ambiance.light', '{"n":19}']])
  })

  it('writes everything else at once: the car and native code read it', async () => {
    const { storage, writes } = await phone()
    for (const key of ['ambiance.chosen', 'ambiance.settings', 'ambiance.favorites']) {
      await storage.setItem(key, '1')
    }
    expect(writes.map((w) => w[0])).toEqual(['ambiance.chosen', 'ambiance.settings', 'ambiance.favorites'])
  })

  it('does not lose the last colour when the app is left', async () => {
    const { storage, writes } = await phone()
    await storage.setItem('ambiance.light', 'a')
    hide('hidden')
    await Promise.resolve()
    expect(writes).toEqual([['ambiance.light', 'a']])
    await storage.setItem('ambiance.light', 'b')
    window.dispatchEvent(new Event('pagehide'))
    await Promise.resolve()
    expect(writes.at(-1)).toEqual(['ambiance.light', 'b'])
  })

  it('does not bring back what was removed', async () => {
    const { storage, disk } = await phone()
    await storage.setItem('ambiance.light', 'a')
    await storage.removeItem('ambiance.light')
    hide('hidden')
    await Promise.resolve()
    expect(disk.has('ambiance.light')).toBe(false)
    expect(await storage.getItem('ambiance.light')).toBeNull()
  })
})

/* ------------------------------------------------------------------ */

describe('a screen nobody is touching', () => {
  it('holds still on the phone: the drift and the dot move only in the car', () => {
    const back = src('components/AmbientBackdrop.css')
    for (const blob of ['.ambient-blob', '.ambient-blob-a', '.ambient-blob-b']) {
      expect(block(back, blob), blob).not.toMatch(/animation|will-change/)
    }
    expect(block(back, "html[data-shell='car'] .ambient-blob-a")).toMatch(/ambient-drift-a/)
    expect(block(back, "html[data-shell='car'] .ambient-blob-b")).toMatch(/ambient-drift-b/)

    const pill = src('components/StatusPill.css')
    expect(block(pill, '.tone-ok .statuspill-dot')).not.toMatch(/animation/)
    expect(block(pill, "html[data-shell='car'] .tone-ok .statuspill-dot")).toMatch(/amb-breathe/)
    // busy is short, and still says so everywhere
    expect(block(pill, '.tone-busy .statuspill-dot')).toMatch(/amb-breathe[^;]*infinite/)
  })
})

describe('an effect family seen a moment ago', () => {
  it('is simply there when you go back to it', () => {
    vi.useFakeTimers()
    useUiStore.setState({ tab: 'effects' })
    const { container } = render(<EffectsScreen />)
    const settled = () => !!container.querySelector('.grid-effects.is-settled')
    const go = (name) => act(() => { fireEvent.click(screen.getByRole('tab', { name })) })
    act(() => { vi.advanceTimersByTime(700) })
    go('Party')
    expect(settled(), 'a family not seen yet still cascades in').toBe(false)
    act(() => { vi.advanceTimersByTime(700) })
    go('Calm')
    expect(settled(), 'one that has been seen does not').toBe(true)
  })
})

describe('a tick is a tick', () => {
  const buzz = async (platform) => {
    vi.resetModules()
    const calls = []
    const log = (name) => async (arg) => { calls.push(arg ? [name, arg.duration ?? arg.style] : [name]) }
    vi.doMock('@capacitor/haptics', () => ({
      Haptics: Object.fromEntries(['impact', 'vibrate', 'notification', 'selectionStart', 'selectionChanged'].map((n) => [n, log(n)])),
      ImpactStyle: { Light: 'LIGHT', Medium: 'MEDIUM' }, NotificationType: {},
    }))
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => platform }
    const { haptics } = await import('../services/haptics')
    haptics.tick(); haptics.tick(); haptics.tap()
    await vi.waitFor(() => expect(calls.length).toBeGreaterThanOrEqual(3))
    await new Promise((r) => setTimeout(r, 5))
    return calls
  }
  afterEach(() => {
    delete window.Capacitor
    vi.doUnmock('@capacitor/haptics')
  })

  it('is 8ms on Android, where the plugin would buzz for 50', async () => {
    expect(await buzz('android')).toEqual([['vibrate', 8], ['vibrate', 8], ['vibrate', 15]])
  })

  it('is the picker pattern on an iPhone, started once', async () => {
    const calls = await buzz('ios')
    expect(calls.filter(([n]) => n === 'selectionStart')).toHaveLength(1)
    expect(calls.filter(([n]) => n === 'selectionChanged')).toHaveLength(2)
    expect(calls).toContainEqual(['impact', 'MEDIUM'])
  })
})
