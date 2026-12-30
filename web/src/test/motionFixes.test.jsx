/**
 * The second motion pass, part one: motion that misfired.
 *
 * The first pass (motion.test.jsx) gave the app its moves. This one is about
 * moves that fired at the wrong time, or not at all: entrances replaying on
 * every return to a tab, a press that snapped because a later rule overwrote
 * its transition, brightness bars lighting late under the thumb, a toast
 * dropping in again for every tap, a sheet that froze instead of leaving.
 *
 * jsdom runs no animations, so these pin the wiring: the classes, the inline
 * values, the timers, and the stylesheet text they depend on.
 */
// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'

import App from '../App'
import Sheet from '../components/Sheet'
import Toast from '../components/Toast'
import NavBar from '../components/NavBar'
import Brightness from '../components/Brightness'
import EffectsScreen from '../screens/EffectsScreen'
import { exitEasing } from '../components/sheetDrag'
import { SHEEN_MS } from '../hooks/useSheen'
import { SWEEP_MS } from '../hooks/useHeroMoments'
import { motionAllowed, motionMs, scrollInstant, settleReplays } from '../services/motion'
import { mockTransport } from '../services/mockTransport'
import { _setTransport } from '../services/transport'
import { _resetQueue } from '../services/commandQueue'
import { useUiStore } from '../state/uiStore'
import { useConnectionStore } from '../state/connectionStore'
import { useSettingsStore } from '../state/settingsStore'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')

const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/**
 * The rule whose selector list ends with exactly `selector`, braces included.
 * Anchored to the start of a line, so `.chip` is never `.dock .chip:hover`.
 */
const block = (css, selector) => {
  const m = css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))
  return m ? m[0] : ''
}

const tokens = src('theme/tokens.css')
const token = (name) => tokens.match(new RegExp(`${esc(name)}:\\s*([^;]+);`))?.[1].trim() ?? null
const ms = (value) => (value.endsWith('ms') ? parseFloat(value) : parseFloat(value) * 1000)
const constant = (file, name) =>
  Number(src(file).match(new RegExp(`const ${name} = (\\d+)`))?.[1])

/** jsdom has no PointerEvent; MouseEvent carries the coordinates (as sheet.test.jsx does) */
const pointer = (el, type, clientX = 0, clientY = 0, t = 0) => {
  const ev = new MouseEvent(type, { bubbles: true, clientX, clientY })
  Object.defineProperty(ev, 'pointerId', { value: 1 })
  Object.defineProperty(ev, 'timeStamp', { value: t })
  fireEvent(el, ev)
}

/** Pretend the page is scrolled to y (jsdom never scrolls) */
const scrolledTo = (y) => Object.defineProperty(window, 'scrollY', { value: y, configurable: true })

const quietMatchMedia = (q) => ({
  matches: false, media: q, onchange: null,
  addEventListener() {}, removeEventListener() {},
  addListener() {}, removeListener() {}, dispatchEvent: () => false,
})

beforeEach(() => {
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  document.body.dataset.reduceMotion = '0'
  document.body.style.overflow = ''
  delete document.documentElement.dataset.shell
  window.matchMedia = quietMatchMedia
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
  scrolledTo(0)
})

/* ------------------------------------------------------------------ */

describe('one vocabulary for motion', () => {
  it('names every curve and duration the pass uses', () => {
    for (const name of ['--dur-slide', '--dur-breathe-fast', '--dur-breathe', '--dur-breathe-slow']) {
      expect(token(name), name).toMatch(/^[\d.]+m?s$/)
    }
    for (const name of ['--ease-in-out', '--ease-drawer', '--ease-exit', '--ease-loop', '--ease-spring-soft']) {
      expect(token(name), name).toMatch(/^cubic-bezier\([\d., ]+\)$/)
    }
    // A block crossing the screen is the longest thing a touch may wait on
    expect(ms(token('--dur-slide'))).toBeLessThanOrEqual(350)
    expect(ms(token('--dur-fast'))).toBeLessThan(ms(token('--dur')))
    // Only what leaves the screen may ease IN: it starts slowly, which is right
    // for a goodbye and wrong for an answer to a tap
    expect(token('--ease-exit')).toMatch(/^cubic-bezier\(0\.\d+, 0,/)
  })

  it('keeps every timer in step with the token it stands in for', () => {
    // A timer that outlives its animation holds a dead element on screen; one
    // that undercuts it cuts the animation short. Each is a floor for an
    // animation the stylesheet times, so the two numbers must be one number.
    const pairs = [
      ['components/Toast.jsx', 'EXIT_MS', '--dur-fast'],
      ['components/Sheet.jsx', 'EXIT_MS', '--dur'],
      ['components/CarHero.jsx', 'DRAW_MS', '--dur-draw'],
      ['services/glide.js', 'SLIDE_MS', '--dur-slide'],
      ['services/glide.js', 'FADE_MS', '--dur-fast'],
      ['screens/FavoritesScreen.jsx', 'NEW_MS', '--dur'],
      ['screens/DashcamScreen.jsx', 'PLAYER_EXIT_MS', '--dur-fast'],
    ]
    for (const [file, name, tok] of pairs) {
      expect(constant(file, name), `${name} in ${file} against ${tok}`).toBe(ms(token(tok)))
    }
    expect(SHEEN_MS).toBe(ms(token('--dur-sheen')))
    expect(SWEEP_MS).toBe(ms(token('--dur-sheen')))

    // glide.js carries the two curves as fallbacks for where it cannot read the stylesheet
    const glide = src('services/glide.js')
    expect(glide).toContain(`'${token('--ease-drawer')}'`)
    expect(glide).toContain(`'${token('--ease')}'`)
  })

  it('reads a duration token in either unit, and falls back when it cannot', () => {
    const spy = vi.spyOn(window, 'getComputedStyle').mockImplementation(() => ({
      getPropertyValue: (name) => ({ '--a': ' 320ms ', '--b': '0.24s', '--c': '' })[name] ?? '',
    }))
    expect(motionMs('--a', 1)).toBe(320)
    expect(motionMs('--b', 1)).toBe(240)
    expect(motionMs('--c', 777)).toBe(777)
    spy.mockRestore()
  })

  it('puts the sliding pads and the sheet on tokens, with transform first', () => {
    // transform stays the first property: motion.test.jsx reads it there
    for (const [file, sel] of [
      ['components/ZoneChips.css', '.zonechip-pill'],
      ['screens/screens.css', '.seg-pill'],
      ['components/NavBar.css', '.nav-pill'],
    ]) {
      expect(block(src(file), sel), sel).toMatch(
        /transition:\s*transform var\(--dur-slide\) var\(--ease-spring-soft\)/,
      )
    }
    const sheet = src('components/Sheet.css')
    expect(block(sheet, '.sheet')).toMatch(/var\(--ease-drawer\)/)
    expect(block(sheet, '.sheet-layer.is-leaving .sheet')).toMatch(/var\(--ease-exit\)/)
    // no curve typed by hand is left in either
    expect(sheet).not.toMatch(/cubic-bezier\(/)
    expect(src('components/NavBar.css')).not.toMatch(/cubic-bezier\(/)
  })

  it('breathes on the loop curve, never on the entrance curve', () => {
    // --ease is an ease-out: looped, it lurches at each turn
    for (const file of [
      'components/CarHero.css', 'components/StatusPill.css', 'components/cards.css',
      'components/AmbientBackdrop.css', 'screens/dashcam.css', 'screens/HomeScreen.css',
      'screens/settings.css',
    ]) {
      const loops = src(file).match(/[^;{}]*\binfinite\b[^;{}]*/g) ?? []
      for (const loop of loops) {
        expect(loop, `${file}: ${loop.trim()}`).toMatch(/var\(--ease-loop\)|linear|steps\(/)
      }
    }
  })

  it('stops smooth scrolling under the Settings switch as well as the system one', () => {
    expect(block(tokens, ":root[data-reduce-motion='1']")).toMatch(/scroll-behavior:\s*auto/)
  })
})

/* ------------------------------------------------------------------ */

describe('a press is eased everywhere', () => {
  it('names the press in every transition list that replaces the shared one', () => {
    // .pressable sets `transition`. A later single-class rule that sets
    // `transition` again replaces the whole list, and the press then snaps.
    expect(block(src('theme/glass.css'), '.pressable')).toMatch(/var\(--press-transition\)/)
    for (const [file, sel] of [
      ['theme/glass.css', '.chip'],
      ['components/NavBar.css', '.nav-item'],
      ['screens/screens.css', '.seg-btn'],
      ['components/ColorButton.css', '.colorbtn'],
      ['components/AfterglowThemes.css', '.ag-theme'],
      ['screens/dashcam.css', '.dc-refresh'],
      ['App.css', '.app-settings'],
    ]) {
      const rule = block(src(file), sel)
      expect(rule, `${sel} in ${file}`).toMatch(/transition:/)
      expect(rule, `${sel} in ${file}`).toMatch(/var\(--press-transition\)/)
    }
    expect(token('--press-transition')).toMatch(/^transform .*, opacity /)
  })

  it('gives the chip and the primary button a pressed look of their own', () => {
    const glass = src('theme/glass.css')
    expect(block(glass, '.chip:active:not(:disabled)')).toMatch(/transform:\s*scale\(0\.9[5-9]\)/)
    expect(block(glass, '.btn-primary:active:not(:disabled)')).toMatch(/var\(--accent-press\)/)
    // never from nothing: a press shrinks a little, it does not collapse
    expect(glass).not.toMatch(/scale\(0\)/)
  })
})

describe('entrances let go when they end', () => {
  it('fills backwards only where the last keyframe is the natural state', () => {
    // `both` kept the finished animation in charge of transform and opacity
    // for good, so the element could never transition either again
    const glass = src('theme/glass.css')
    for (const sel of ['.anim-rise', '.anim-fade']) {
      expect(block(glass, sel), sel).toMatch(/\bbackwards\b/)
      expect(block(glass, sel), sel).not.toMatch(/\b(both|forwards)\b/)
    }
    expect(block(src('components/Toast.css'), '.toast-body')).toMatch(/\bbackwards\b/)
    expect(block(src('screens/settings.css'), '.fav-row.is-new')).toMatch(/\bbackwards\b/)
  })
})

/* ------------------------------------------------------------------ */

describe('one-shots play once', () => {
  const animation = (over = {}) => ({
    animationName: 'amb-rise',
    effect: { target: {}, getComputedTiming: () => ({ iterations: 1 }) },
    finish: vi.fn(),
    ...over,
  })
  const holding = (list) => ({ getAnimations: vi.fn(() => list) })

  it('finishes the one-shot CSS animations inside a screen', () => {
    const a = animation()
    const b = animation({ animationName: 'amb-sheen' })
    const el = holding([a, b])

    settleReplays(el)

    expect(el.getAnimations).toHaveBeenCalledWith({ subtree: true })
    expect(a.finish).toHaveBeenCalledTimes(1)
    expect(b.finish).toHaveBeenCalledTimes(1)
  })

  it("leaves the screen's own entrance, loops, transitions and glides alone", () => {
    const el = holding([])
    const own = animation({ animationName: 'amb-screen-in', effect: { target: el, getComputedTiming: () => ({ iterations: 1 }) } })
    const loop = animation({ effect: { target: {}, getComputedTiming: () => ({ iterations: Infinity }) } })
    const transition = { transitionProperty: 'opacity', effect: { target: {} }, finish: vi.fn() }
    const glide = { effect: { target: {}, getComputedTiming: () => ({ iterations: 1 }) }, finish: vi.fn() }
    el.getAnimations.mockReturnValue([own, loop, transition, glide])

    settleReplays(el)

    expect(own.finish).not.toHaveBeenCalled()
    expect(loop.finish).not.toHaveBeenCalled()
    expect(transition.finish).not.toHaveBeenCalled()
    expect(glide.finish).not.toHaveBeenCalled()
  })

  it('settles the element itself too when asked to keep nothing', () => {
    const el = holding([])
    const own = animation({ effect: { target: el, getComputedTiming: () => ({ iterations: 1 }) } })
    el.getAnimations.mockReturnValue([own])

    settleReplays(el, null)

    expect(own.finish).toHaveBeenCalledTimes(1)
  })

  it('carries on past an animation that cannot be finished', () => {
    const bad = animation({ finish: vi.fn(() => { throw new Error('InvalidStateError') }) })
    const good = animation()

    expect(() => settleReplays(holding([bad, good]))).not.toThrow()
    expect(good.finish).toHaveBeenCalledTimes(1)
  })

  it('does nothing where the browser cannot list animations', () => {
    expect(() => settleReplays(null)).not.toThrow()
    // jsdom has no getAnimations, and neither has an old WebView
    expect(() => settleReplays(document.createElement('div'))).not.toThrow()
    expect(() => settleReplays({ getAnimations: () => { throw new Error('no') } })).not.toThrow()
  })
})

describe('coming back to a tab', () => {
  let listed

  beforeEach(async () => {
    _setTransport(mockTransport)
    _resetQueue()
    await mockTransport.disconnect()
    useConnectionStore.getState().reset()
    useSettingsStore.setState({
      welcomeAnimation: false, autoReconnect: false, timeOfDayTheme: false, reduceMotion: true,
    })
    listed = []
    // jsdom has none; a browser's lists what is running inside the element
    Element.prototype.getAnimations = function getAnimations(options) {
      listed.push({ el: this, options })
      return []
    }
  })

  afterEach(() => {
    delete Element.prototype.getAnimations
    useSettingsStore.setState({ reduceMotion: false })
  })

  const go = (tab) => act(() => { useUiStore.getState().setTab(tab) })
  const screensAsked = () => listed.filter((c) => c.el.classList.contains('app-screen'))

  it('settles replays on a return visit, never on a first one', async () => {
    await act(async () => { render(<App />) })
    expect(screensAsked(), 'launch is a first visit').toHaveLength(0)

    go('moods')
    go('effects')
    expect(screensAsked(), 'first visits keep their entrances').toHaveLength(0)

    go('moods')
    const asked = screensAsked()
    expect(asked).toHaveLength(1)
    expect(asked[0].options).toEqual({ subtree: true })
    // the screen that came back, and no other
    expect(asked[0].el.hidden).toBe(false)
    expect(asked[0].el.querySelector('.screen-title')?.textContent).toMatch(/moods/i)

    go('home')
    expect(screensAsked()).toHaveLength(2)
  })

  it('opens each tab where it was left, and a new one at its top', async () => {
    const scrollTo = vi.fn()
    window.scrollTo = scrollTo
    const at = scrolledTo
    at(0)

    await act(async () => { render(<App />) })

    // Home scrolled to 300
    at(300)
    act(() => { window.dispatchEvent(new Event('scroll')) })

    go('moods') // a first visit: its top, not wherever Home was
    expect(scrollTo).toHaveBeenLastCalledWith(0, 0)

    at(0)
    act(() => { window.dispatchEvent(new Event('scroll')) })
    scrollTo.mockClear()

    go('home') // back where it was
    expect(scrollTo).toHaveBeenLastCalledWith(0, 300)

    // already there: nothing to do (and nothing for jsdom's missing scrollTo to complain about)
    at(300)
    scrollTo.mockClear()
    scrollInstant(300)
    expect(scrollTo).not.toHaveBeenCalled()
  })

  it('restores a place at once, without gliding to it', () => {
    const seen = []
    window.scrollTo = vi.fn(() => seen.push(document.documentElement.style.scrollBehavior))
    scrolledTo(0)
    document.documentElement.style.scrollBehavior = ''

    scrollInstant(420)

    // html is scroll-behavior: smooth; for this one call it is not
    expect(seen).toEqual(['auto'])
    expect(document.documentElement.style.scrollBehavior).toBe('')
  })
})

/* ------------------------------------------------------------------ */

describe('the tab pad when no tab is selected', () => {
  it('keeps its slot and fades, instead of sliding under Home', () => {
    useUiStore.setState({ tab: 'effects' })
    const { container } = render(<NavBar />)
    const list = container.querySelector('.nav-list')
    const slot = list.style.getPropertyValue('--nav-i')
    expect(slot).not.toBe('0')
    expect(list.hasAttribute('data-none')).toBe(false)

    // Settings is the gear in the header, not a tab
    act(() => { useUiStore.getState().setTab('settings') })
    expect(list.hasAttribute('data-none')).toBe(true)
    expect(list.style.getPropertyValue('--nav-i')).toBe(slot)
    expect(container.querySelector('.nav-item.is-active')).toBeNull()

    act(() => { useUiStore.getState().setTab('home') })
    expect(list.hasAttribute('data-none')).toBe(false)
    expect(list.style.getPropertyValue('--nav-i')).toBe('0')

    const css = src('components/NavBar.css')
    expect(block(css, '.nav-list[data-none] .nav-pill')).toMatch(/opacity:\s*0/)
    expect(block(css, '.nav-pill')).toMatch(/opacity var\(--dur-fast\)/)
  })

  it('takes you to the top when you tap the tab you are on', () => {
    const scrollTo = vi.fn()
    window.scrollTo = scrollTo
    scrolledTo(640)
    const setTab = vi.spyOn(useUiStore.getState(), 'setTab')

    render(<NavBar />)
    fireEvent.click(screen.getByRole('button', { name: /home/i }))

    expect(scrollTo).toHaveBeenCalledWith({ top: 0, behavior: 'smooth' })
    expect(setTab).not.toHaveBeenCalled()

    // with motion reduced it is simply there
    document.body.dataset.reduceMotion = '1'
    expect(motionAllowed()).toBe(false)
    scrollTo.mockClear()
    fireEvent.click(screen.getByRole('button', { name: /home/i }))
    expect(scrollTo).toHaveBeenCalledWith(0, 0)
  })
})

/* ------------------------------------------------------------------ */

describe('brightness follows the thumb', () => {
  const delays = (container, sel = '.brightness-seg') =>
    [...container.querySelectorAll(sel)].map((s) => s.style.getPropertyValue('--i'))
  // --i only delays a bar that is lit (Brightness.css)
  const litDelays = (container) => delays(container, '.brightness-seg.is-lit')

  it('counts the fill cascade from the level it was at, not from the left end', () => {
    const { container, rerender } = render(<Brightness value={2} onChange={() => {}} />)
    // nothing waits on a first render
    expect(litDelays(container)).toEqual(['0', '0', '0'])

    rerender(<Brightness value={9} onChange={() => {}} />)
    // bars 0-2 were lit already; 3 lights at once, 9 is six steps behind it
    expect(delays(container)).toEqual(['0', '0', '0', '0', '1', '2', '3', '4', '5', '6'])

    rerender(<Brightness value={9} onChange={() => {}} />)
    // settled: nothing is left waiting, and the next step up is counted from here
    expect(litDelays(container).every((d) => d === '0')).toBe(true)
  })

  it('starts the cascade at the first bar for a control that does not start at zero', () => {
    const { container, rerender } = render(<Brightness min={1} max={6} value={1} onChange={() => {}} />)
    rerender(<Brightness min={1} max={6} value={4} onChange={() => {}} />)
    expect(delays(container)).toEqual(['0', '0', '1', '2', '3', '4'])
  })

  it('is marked as held for exactly as long as a thumb is on it', () => {
    const onCommit = vi.fn()
    const { container } = render(<Brightness value={3} onChange={() => {}} onCommit={onCommit} />)
    const root = container.querySelector('.brightness')
    const track = container.querySelector('.brightness-track')

    expect(root.classList.contains('is-dragging')).toBe(false)
    pointer(track, 'pointerdown', 10)
    expect(root.classList.contains('is-dragging')).toBe(true)
    pointer(track, 'pointermove', 20)
    expect(root.classList.contains('is-dragging')).toBe(true)
    pointer(track, 'pointerup', 20)
    expect(root.classList.contains('is-dragging')).toBe(false)
    expect(onCommit).toHaveBeenCalledTimes(1)

    // a gesture the system takes away ends it too
    pointer(track, 'pointerdown', 10)
    pointer(track, 'pointercancel', 10)
    expect(root.classList.contains('is-dragging')).toBe(false)
  })

  it('does not mark a disabled control as held', () => {
    const { container } = render(<Brightness value={3} disabled onChange={() => {}} />)
    pointer(container.querySelector('.brightness-track'), 'pointerdown', 10)
    expect(container.querySelector('.brightness').classList.contains('is-dragging')).toBe(false)
  })

  it('has no delay and no ticking number while held', () => {
    const css = src('components/Brightness.css')
    expect(block(css, '.brightness.is-dragging .brightness-seg.is-lit')).toMatch(/transition-delay:\s*0ms/)
    expect(block(css, '.brightness.is-dragging .brightness-value')).toMatch(/animation:\s*none/)
    // only the fill waits its turn: the power dim and the grab never do
    expect(block(css, '.brightness-seg.is-lit')).toMatch(
      /transition-delay:\s*calc\(var\(--i\) \* 30ms\),\s*calc\(var\(--i\) \* 30ms\),\s*0ms,\s*0ms/,
    )
    // and the bars thicken by transform, never by height
    expect(block(css, '.brightness.is-dragging .brightness-seg')).toMatch(/transform:\s*scaleY\(/)
  })
})

/* ------------------------------------------------------------------ */

describe('the toast keeps its pill', () => {
  it('swaps the words inside one pill when toasts follow each other', () => {
    const { container } = render(<Toast />)

    act(() => { useUiStore.setState({ toast: { id: 1, text: 'Ember Drift', tone: 'ok' } }) })
    const pill = container.querySelector('.toast')
    const words = container.querySelector('.toast-body')
    expect(pill).toBeTruthy()

    act(() => { useUiStore.setState({ toast: { id: 2, text: 'Copper Lounge', tone: 'ok' } }) })
    // the same pill: it did not drop in again
    expect(container.querySelector('.toast')).toBe(pill)
    // new words: they tick over
    expect(container.querySelector('.toast-body')).not.toBe(words)
    expect(pill.textContent).toContain('Copper Lounge')
    expect(pill.textContent).not.toContain('Ember Drift')
  })

  it('brings a leaving pill back rather than dropping a second one', () => {
    vi.useFakeTimers()
    const { container } = render(<Toast />)

    act(() => { useUiStore.setState({ toast: { id: 1, text: 'First', tone: 'ok' } }) })
    const pill = container.querySelector('.toast')
    act(() => { useUiStore.setState({ toast: null }) })
    expect(pill.className).toMatch(/is-leaving/)

    act(() => { vi.advanceTimersByTime(60) }) // mid-exit
    act(() => { useUiStore.setState({ toast: { id: 2, text: 'Second', tone: 'info' } }) })

    expect(container.querySelector('.toast')).toBe(pill)
    expect(pill.className).not.toMatch(/is-leaving/)
    expect(pill.className).toMatch(/tone-info/)
  })

  it('leaves by a transition, so it can be interrupted', () => {
    const css = src('components/Toast.css')
    const leaving = block(css, '.toast.is-leaving')
    expect(leaving).toMatch(/opacity:\s*0/)
    expect(leaving).not.toMatch(/animation:/)
    expect(css).not.toMatch(/toast-lift/)
    expect(block(css, '.toast')).toMatch(/transition:[^;]*opacity[^;]*var\(--dur-fast\)/)
  })
})

/* ------------------------------------------------------------------ */

describe('the sheet leaves properly', () => {
  it('parks nothing on a sheet that is only touched', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(
      <Sheet open title="Colour" onClose={() => {}}>body</Sheet>,
    )
    const panel = container.querySelector('.sheet')
    const dim = container.querySelector('.sheet-scrim')

    // just a touch: down and up on the header, no drag. Inline style outranks
    // the stylesheet: whatever is left here defeats the exit, and the sheet once
    // stood frozen until its timer because of it
    pointer(container.querySelector('.sheet-head'), 'pointerdown', 100, 20)
    pointer(panel, 'pointerup', 100, 20, 30)
    expect(panel.getAttribute('style') ?? '').toBe('')
    expect(dim.getAttribute('style') ?? '').toBe('')

    rerender(<Sheet open={false} title="Colour" onClose={() => {}}>body</Sheet>)

    expect(container.querySelector('.sheet-layer').className).toMatch(/is-leaving/)
    expect(panel.style.transform).toBe('')
    expect(dim.style.opacity).toBe('')
  })

  it('hands back a half-finished drag as well', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(
      <Sheet open title="Colour" onClose={() => {}}>body</Sheet>,
    )
    const panel = container.querySelector('.sheet')
    const dim = container.querySelector('.sheet-scrim')
    panel.setPointerCapture = () => {}
    panel.releasePointerCapture = () => {}
    panel.getBoundingClientRect = () => ({
      top: 0, left: 0, right: 400, bottom: 600, width: 400, height: 600, x: 0, y: 0, toJSON: () => {},
    })

    pointer(container.querySelector('.sheet-head'), 'pointerdown', 100, 20, 0)
    pointer(panel, 'pointermove', 100, 60, 16)
    pointer(panel, 'pointermove', 100, 100, 32)
    expect(panel.style.transform).toMatch(/translateY\(80px\)/)
    expect(Number(dim.style.opacity)).toBeLessThan(1)

    // closed from elsewhere (Escape, the back button) with the finger still down
    rerender(<Sheet open={false} title="Colour" onClose={() => {}}>body</Sheet>)

    expect(panel.style.transform).toBe('')
    expect(dim.style.opacity).toBe('')
    expect(panel.classList.contains('is-settling')).toBe(false)
  })

  it('goes on showing what it showed while it leaves', () => {
    vi.useFakeTimers()
    const Confirm = ({ look }) => (
      <Sheet open={!!look} title="Delete this look?" onClose={() => {}}
        footer={look ? <button type="button">Delete {look.name}</button> : null}>
        <p>“{look?.name}” will be removed.</p>
      </Sheet>
    )
    const { container, rerender } = render(<Confirm look={{ name: 'Evening Drive' }} />)

    // the caller clears the very state the sheet reads, as it closes it
    rerender(<Confirm look={null} />)

    const sheet = container.querySelector('.sheet')
    expect(sheet, 'still leaving').toBeTruthy()
    expect(sheet.textContent).toContain('“Evening Drive” will be removed.')
    expect(sheet.textContent).toContain('Delete Evening Drive')
    expect(container.querySelector('.sheet-title').textContent).toBe('Delete this look?')

    act(() => { vi.advanceTimersByTime(300) })
    expect(container.querySelector('.sheet-layer')).toBeNull()
  })

  it('shows new content the next time it opens, not the last sheet it was', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(<Sheet open title="One" onClose={() => {}}>first</Sheet>)
    rerender(<Sheet open={false} title="One" onClose={() => {}}>first</Sheet>)
    act(() => { vi.advanceTimersByTime(300) })
    rerender(<Sheet open title="Two" onClose={() => {}}>second</Sheet>)

    expect(container.querySelector('.sheet-title').textContent).toBe('Two')
    expect(container.querySelector('.sheet-body').textContent).toBe('second')
  })

  it('clears the dim from the first frame, and travels its whole height', () => {
    const css = src('components/Sheet.css')
    // the ordinary arrival curve, out as well as in: a reversed ease-out is an
    // ease-in, and the dim lingered, then went all at once
    expect(block(css, '.sheet-scrim')).toMatch(/transition:\s*opacity var\(--dur\) var\(--ease\)/)
    expect(block(css, '.sheet-layer.is-leaving .sheet-scrim')).toMatch(/opacity:\s*0/)
    expect(css).not.toMatch(/\breverse\b/)
    // and the panel goes all the way, so it is gone when it ends
    expect(block(css, '.sheet')).toMatch(/--closed:\s*translateY\(100%\)/)
    expect(block(css, '.sheet-layer.is-leaving .sheet')).toMatch(/transform:\s*var\(--closed\)/)
  })

  it('lets the dim follow a released panel, and carries a flick into the exit', () => {
    const css = src('components/Sheet.css')
    expect(block(css, '.sheet-scrim.is-following')).toMatch(
      /transition:\s*opacity var\(--sheet-exit, var\(--dur\)\) var\(--sheet-exit-ease, var\(--ease\)\)/,
    )
    expect(block(css, '.sheet.is-dismissing')).toMatch(
      /transition:\s*transform var\(--sheet-exit, var\(--dur\)\) var\(--sheet-exit-ease, var\(--ease-exit\)\)/,
    )
  })

  it('shapes the exit curve from the speed of the flick', () => {
    // released at rest: the plain exit curve
    expect(exitEasing(400, 0, 200)).toBe('cubic-bezier(0.3, 0, 1, 1)')
    // moving exactly as fast as the average of the trip: a straight start
    expect(exitEasing(400, 2, 200)).toBe('cubic-bezier(0.3, 0.3, 1, 1)')
    // faster than that: it starts ahead of the line, and is capped
    expect(exitEasing(100, 4, 300)).toBe('cubic-bezier(0.3, 0.75, 1, 1)')
    // an upward release, and nonsense input, never produce a broken curve
    expect(exitEasing(400, -3, 200)).toBe('cubic-bezier(0.3, 0, 1, 1)')
    expect(exitEasing(0, 1, 200)).toMatch(/^cubic-bezier\(0\.3, [\d.]+, 1, 1\)$/)
  })

  it('makes the tablet dialog quicker out than in', () => {
    const css = src('components/Sheet.css')
    const wide = css.slice(css.indexOf('@media (min-width: 900px)'))
    expect(block(wide, '.sheet')).toMatch(/transform var\(--dur\) var\(--ease\)/)
    expect(wide).toMatch(/\.sheet-layer\.is-leaving \.sheet\s*\{[^}]*var\(--dur-fast\)/)
  })
})

/* ------------------------------------------------------------------ */

describe('the effects grid settles once', () => {
  const settledGrid = (container) => container.querySelector('.grid-effects.is-settled')

  it('drops the cascade after the first showing, so a search match just appears', () => {
    vi.useFakeTimers()
    useUiStore.setState({ tab: 'effects' })
    const { container } = render(<EffectsScreen />)

    expect(container.querySelector('.grid-effects')).toBeTruthy()
    expect(settledGrid(container)).toBeNull()

    act(() => { vi.advanceTimersByTime(700) })
    expect(settledGrid(container)).toBeTruthy()

    const css = src('screens/screens.css')
    expect(css).toMatch(/\.grid-effects\.is-settled > \.anim-rise,\s*\.grid-effects > \.anim-rise:nth-child\(n \+ 25\)\s*\{\s*animation:\s*none/)
  })

  it('does not count time spent behind another tab', () => {
    vi.useFakeTimers()
    useUiStore.setState({ tab: 'home' })
    const { container } = render(<EffectsScreen />)

    act(() => { vi.advanceTimersByTime(5000) })
    expect(settledGrid(container), 'never shown: its entrance is still owed').toBeNull()

    act(() => { useUiStore.getState().setTab('effects') })
    act(() => { vi.advanceTimersByTime(700) })
    expect(settledGrid(container)).toBeTruthy()
  })

  it('owes each family its own first showing', () => {
    vi.useFakeTimers()
    useUiStore.setState({ tab: 'effects' })
    const { container } = render(<EffectsScreen />)
    act(() => { vi.advanceTimersByTime(700) })
    expect(settledGrid(container)).toBeTruthy()

    act(() => { fireEvent.click(screen.getByRole('tab', { name: 'Flowing' })) })
    expect(settledGrid(container), 'a new family cascades in').toBeNull()

    act(() => { vi.advanceTimersByTime(700) })
    expect(settledGrid(container)).toBeTruthy()
  })

  it('no longer fades the whole grid on top of the cascade', () => {
    const { container } = render(<EffectsScreen />)
    expect(container.querySelector('.grid-effects').className).not.toMatch(/anim-fade/)
  })
})
