/**
 * The second motion pass, part three: the car picture acts like light, and the
 * touches kept for rare moments.
 *
 * The picture of the car is the one place the app shows what the lights are
 * doing, so it has to behave like them: a glow on every lit zone, a pool that
 * fades with the power rather than cutting, nothing lit that is not lit. Its
 * two "moments" (the pulse that answers a zone, the sweep that means "just
 * connected") are events, raised by what happened and cleared by a timer; hung
 * off a state they replayed every time the Home tab came back.
 */
// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'

import CarHero from '../components/CarHero'
import ControlDock from '../components/ControlDock'
import EffectCard from '../components/EffectCard'
import FavoriteCard from '../components/FavoriteCard'
import LaunchOverlay from '../components/LaunchOverlay'
import { PULSE_MS, SWEEP_MS } from '../hooks/useHeroMoments'
import { SHEEN_MS } from '../hooks/useSheen'
import { mockTransport } from '../services/mockTransport'
import { _setTransport } from '../services/transport'
import { useUiStore } from '../state/uiStore'
import { useLightStore } from '../state/lightStore'
import { useLaunchStore } from '../state/launchStore'
import { useConnectionStore } from '../state/connectionStore'
import { useSettingsStore } from '../state/settingsStore'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const block = (css, selector) => {
  const m = css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))
  return m ? m[0] : ''
}
/** A stylesheet without its comments, which here explain the very things being ruled out. */
const bare = (css) => css.replace(/\/\*[\s\S]*?\*\//g, '')

/** Matches --dur-draw, as CarHero's own floor does. */
const DRAW_MS = 1200

const zones = { 1: { hex: '#ff8a3d', brightness: 9 }, 2: { hex: '#3d8aff', brightness: 5 } }
const cls = (el) => el.getAttribute('class') ?? ''
const zone = (container, n) => container.querySelector(`[data-zone="${n}"]`)

/** jsdom has no AnimationEvent to carry the name */
const animationEnd = (el, animationName) => {
  const ev = new Event('animationend', { bubbles: true })
  Object.defineProperty(ev, 'animationName', { value: animationName })
  fireEvent(el, ev)
}

beforeEach(() => {
  _setTransport(mockTransport)
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  useLaunchStore.setState({ gate: 'open' })
  useConnectionStore.getState().reset()
  document.body.dataset.reduceMotion = '0'
  delete document.documentElement.dataset.shell
  window.matchMedia = (q) => ({
    matches: false, media: q, onchange: null,
    addEventListener() {}, removeEventListener() {},
    addListener() {}, removeListener() {}, dispatchEvent: () => false,
  })
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  useLaunchStore.setState({ gate: 'open' })
  useConnectionStore.getState().reset()
})

/* ------------------------------------------------------------------ */

describe('the glow is on every lit zone', () => {
  it('keeps the SVG filter on a group no stylesheet rule can reach with `filter`', () => {
    const { container } = render(<CarHero zones={zones} power selectedZone={1} />)
    const filtered = [...container.querySelectorAll('g[filter]')]

    // two filters for the whole car: one per zone, never one per piece
    expect(filtered).toHaveLength(2)
    for (const g of filtered) {
      expect(cls(g)).toBe('carhero-glow')
      expect(g.getAttribute('filter')).toMatch(/^url\(#glow[12]-/)
      // the brightness rides on the same group, as an attribute
      expect(Number(g.getAttribute('opacity'))).toBeGreaterThan(0)
      // and what the interface says about the zone is on the group outside it
      expect(cls(g.parentElement)).toMatch(/^carhero-zone\b/)
      expect(g.parentElement.hasAttribute('filter')).toBe(false)
    }
    expect(container.querySelectorAll('.lit')).toHaveLength(19)
    expect(container.querySelectorAll('.carhero-glow .lit')).toHaveLength(19)
  })

  it('sets no CSS filter anywhere on the car', () => {
    // A CSS `filter` on the group that holds the SVG one REPLACES it: the
    // selected zone lost its glow to brightness(), and in All cabin, the
    // default, nothing glowed at all.
    const css = bare(src('components/CarHero.css'))
    expect(css).not.toMatch(/(^|[\s;{])filter\s*:/)
    expect(css).not.toMatch(/brightness\(/)
  })

  it('steps the zone you did not pick back, instead of stepping the picked one up', () => {
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={1} />)
    expect(cls(zone(container, 1))).toMatch(/is-selected/)
    expect(cls(zone(container, 2))).not.toMatch(/is-selected/)

    rerender(<CarHero zones={zones} power selectedZone={3} />)
    expect(cls(zone(container, 1))).toMatch(/is-selected/)
    expect(cls(zone(container, 2))).toMatch(/is-selected/)

    const css = src('components/CarHero.css')
    expect(block(css, '.carhero-zone:not(.is-selected)')).toMatch(/opacity:\s*0\.8\d*/)
    expect(block(css, '.carhero-zone')).toMatch(/transition:\s*opacity var\(--dur-fast\)/)
  })

  it('leaves the glow on with the power off, so it fades with the strips', () => {
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={3} />)
    const glows = () => [...container.querySelectorAll('.carhero-glow')]
    expect(glows().map((g) => Number(g.getAttribute('opacity')))).toEqual([1, 0.15 + 0.85 * (5 / 9)])

    rerender(<CarHero zones={zones} power={false} selectedZone={3} />)
    for (const g of glows()) {
      expect(Number(g.getAttribute('opacity'))).toBe(0.08)
      expect(g.getAttribute('filter')).toMatch(/^url\(#glow/)
    }
    expect(block(src('components/CarHero.css'), '.carhero-glow')).toMatch(/transition:\s*opacity var\(--dur\)/)
  })
})

describe('the pool of light fades, it never cuts', () => {
  const wash = (container) => container.querySelector('.carhero-wash')

  it('always carries the zone colour, and turns off by opacity alone', () => {
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={3} />)
    expect(wash(container).style.getPropertyValue('--wash')).toBe('#ff8a3d')
    expect(wash(container).style.opacity).toBe('1')

    rerender(<CarHero zones={zones} power={false} selectedZone={3} />)
    // Set to `transparent`, the pool was already invisible when its fade began
    expect(wash(container).style.getPropertyValue('--wash')).toBe('#ff8a3d')
    expect(wash(container).style.opacity).toBe('0')
    expect(src('components/CarHero.jsx')).not.toMatch(/'--wash':[^,\n]*transparent/)
  })

  it('takes the colour and the brightness of the zone it is showing', () => {
    const { container } = render(<CarHero zones={zones} power selectedZone={2} />)
    expect(wash(container).style.getPropertyValue('--wash')).toBe('#3d8aff')
    expect(Number(wash(container).style.opacity)).toBeCloseTo(0.5 + 0.5 * (5 / 9), 5)
  })

  it('registers the colour so it can transition, and moves it with the strips', () => {
    const css = src('components/CarHero.css')
    expect(css).toMatch(/@property --wash\s*\{[^}]*syntax:\s*'<color>'[^}]*inherits:\s*false/)
    const rule = block(css, '.carhero-wash')
    expect(rule).toMatch(/opacity var\(--dur\) var\(--ease\)/)
    expect(rule).toMatch(/--wash var\(--dur\) var\(--ease\)/)
  })
})

/* ------------------------------------------------------------------ */

describe('the selection pulse is an event', () => {
  const pulsing = (container, n) => /is-pulsing/.test(cls(zone(container, n)))

  it('dips the zone that was chosen, once, and not on mount', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={3} />)
    expect(pulsing(container, 1) || pulsing(container, 2)).toBe(false)

    rerender(<CarHero zones={zones} power selectedZone={1} />)
    expect(pulsing(container, 1)).toBe(true)
    expect(pulsing(container, 2)).toBe(false)

    act(() => { vi.advanceTimersByTime(PULSE_MS) })
    expect(pulsing(container, 1)).toBe(false)

    // All cabin answers with both
    rerender(<CarHero zones={zones} power selectedZone={3} />)
    expect(pulsing(container, 1) && pulsing(container, 2)).toBe(true)
    act(() => { vi.advanceTimersByTime(PULSE_MS) })
    expect(pulsing(container, 1) || pulsing(container, 2)).toBe(false)
  })

  it('does not pulse when the screen merely draws again', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={1} />)
    rerender(<CarHero zones={{ ...zones }} power selectedZone={1} />)
    rerender(<CarHero zones={zones} power={false} selectedZone={1} />)
    expect(pulsing(container, 1)).toBe(false)
  })

  it('answers a tap on a piece of the zone that is already selected', () => {
    vi.useFakeTimers()
    const onSelectZone = vi.fn()
    const { container } = render(
      <CarHero zones={zones} power selectedZone={1} onSelectZone={onSelectZone} />,
    )
    const piece = [...container.querySelectorAll('.carhero-hit')].find((h) =>
      /Front cabin zone/.test(h.getAttribute('aria-label')),
    )

    // nothing changes in state, so without this nothing would answer the tap
    act(() => { fireEvent.click(piece) })
    expect(onSelectZone).toHaveBeenCalledWith(1)
    expect(pulsing(container, 1)).toBe(true)

    act(() => { vi.advanceTimersByTime(PULSE_MS) })
    expect(pulsing(container, 1)).toBe(false)
  })

  it('is a transition on one node per zone, and holds still under reduced motion', () => {
    const css = src('components/CarHero.css')
    expect(block(css, '.carhero-zone.is-pulsing')).toMatch(/opacity:\s*0\.5\d*/)
    expect(bare(css)).not.toMatch(/\.is-selected[^{]*\{[^}]*animation:/)
    // both switches, by name: the global kill switch shortens a transition but
    // cannot stop a dip to 55%
    expect(css).toMatch(/@media \(prefers-reduced-motion: reduce\)\s*\{\s*\.carhero-zone\.is-pulsing\s*\{\s*opacity:\s*1/)
    expect(block(css, "body[data-reduce-motion='1'] .carhero-zone.is-pulsing")).toMatch(/opacity:\s*1/)
  })
})

describe('the connect sweep is an event', () => {
  const sweep = (container) => container.querySelector('.carhero-sweep')
  const link = (status) => act(() => { useConnectionStore.setState({ status }) })
  const wait = (msToWait) => act(() => { vi.advanceTimersByTime(msToWait) })

  it('runs once when the link comes up, then leaves the page', () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    wait(DRAW_MS) // the car has drawn itself
    expect(sweep(container)).toBeNull()

    link('connected')
    const rect = sweep(container)
    expect(rect).toBeTruthy()
    // nose to tail: it starts above the car, as wide as the picture
    expect(rect.getAttribute('y')).toBe('-170')
    expect(rect.getAttribute('height')).toBe('170')
    expect(rect.getAttribute('width')).toBe('420')

    wait(SWEEP_MS)
    // gone, so it cannot sweep again when the Home tab comes back
    expect(sweep(container)).toBeNull()
  })

  it('waits for the car to finish drawing', () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    wait(100)
    link('connected')
    expect(sweep(container), 'not over the tracer').toBeNull()

    wait(DRAW_MS - 100)
    expect(sweep(container)).toBeTruthy()
  })

  it('waits behind the launch, then for the draw', () => {
    vi.useFakeTimers()
    useLaunchStore.setState({ gate: 'held' })
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    link('connected')
    wait(6000) // the whole intro
    expect(sweep(container)).toBeNull()

    act(() => { useLaunchStore.getState().release() })
    wait(DRAW_MS - 1)
    expect(sweep(container)).toBeNull()
    wait(1)
    expect(sweep(container)).toBeTruthy()
  })

  it('says nothing if the link was lost before it could play', () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    wait(100)
    link('connected')
    link('reconnecting')
    wait(DRAW_MS * 2)
    expect(sweep(container)).toBeNull()
  })

  it('does not announce a link that was already up', () => {
    vi.useFakeTimers()
    useConnectionStore.setState({ status: 'connected' })
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    wait(DRAW_MS * 2)
    expect(sweep(container)).toBeNull()
  })

  it('ends on its own animation too, whichever comes first', () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    wait(DRAW_MS)
    link('connected')
    act(() => { animationEnd(sweep(container), 'amb-sweep') })
    expect(sweep(container)).toBeNull()
  })

  it('travels by transform, on the curve for one-shot travel', () => {
    const css = src('components/CarHero.css')
    expect(block(css, '.carhero-sweep')).toMatch(/animation:\s*amb-sweep var\(--dur-sheen\) var\(--ease-in-out\)/)
    expect(css).toMatch(/@keyframes amb-sweep\s*\{\s*to\s*\{\s*transform:\s*translateY\(/)
  })
})

/* ------------------------------------------------------------------ */

describe('the car draws itself once, and only where it can be seen', () => {
  const intro = (container) => /is-intro/.test(container.querySelector('.carhero').className)

  it('does not draw behind the launch', () => {
    vi.useFakeTimers()
    useLaunchStore.setState({ gate: 'held' })
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    expect(intro(container)).toBe(false)
    expect(container.querySelector('.carhero-outline')).toBeNull()

    act(() => { useLaunchStore.getState().release() })
    expect(intro(container)).toBe(true)
    expect(container.querySelector('.carhero-outline')).toBeTruthy()

    act(() => { vi.advanceTimersByTime(DRAW_MS) })
    expect(intro(container)).toBe(false)
    expect(container.querySelector('.carhero-outline')).toBeNull()
  })

  it('stops a draw that began before the launch took the gate', () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    expect(intro(container)).toBe(true)

    act(() => { useLaunchStore.getState().hold() })
    expect(intro(container)).toBe(false)
  })

  it("ends on the draw's animation, not on the outline's fade", () => {
    vi.useFakeTimers()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    const outline = container.querySelector('.carhero-outline')

    // the outline carries two animations: the fade must not end the intro early
    act(() => { animationEnd(outline, 'amb-outline-out') })
    expect(intro(container)).toBe(true)

    act(() => { animationEnd(outline, 'amb-draw') })
    expect(intro(container)).toBe(false)
  })

  it('brings the lights up to their real level, not to full and back', () => {
    const css = src('components/CarHero.css')
    // from-only: the end of the animation is whatever the element's opacity is.
    // Ending at 1 lit the whole cabin for a third of a second, power off or not.
    expect(css).toMatch(/@keyframes amb-light-up\s*\{\s*from\s*\{\s*opacity:\s*0;?\s*\}\s*\}/)
    const rule = block(css, '.carhero.is-intro .carhero-wash')
    expect(rule).toMatch(/animation:\s*amb-light-up var\(--dur-accent\) var\(--ease\) 800ms backwards/)
    expect(bare(css)).not.toMatch(/\.is-intro[^{]*\{[^}]*amb-fade\b/)
    // and the outline is gone by the time it is taken away
    expect(block(css, '.carhero.is-intro .carhero-outline')).toMatch(/amb-outline-out var\(--dur\)/)
  })
})

describe('a running effect breathes one node per zone', () => {
  it('breathes the two zone groups, in step with the dot that names the effect', () => {
    const { container } = render(
      <CarHero zones={zones} power selectedZone={3} activeMode={{ name: 'Rainbow Gradient' }} />,
    )
    expect(cls(zone(container, 1))).toMatch(/is-animating/)
    expect(cls(zone(container, 2))).toMatch(/is-animating/)

    const css = src('components/CarHero.css')
    const breathe = /animation:\s*amb-breathe var\(--dur-breathe\) var\(--ease-loop\) infinite/
    expect(block(css, '.carhero-zone.is-animating')).toMatch(breathe)
    expect(block(css, '.carhero-mode-dot')).toMatch(breathe)
    // nineteen pieces each running their own loop is what this replaced
    expect(bare(css)).not.toMatch(/\.lit[^{]*\{[^}]*animation:/)
  })
})

/* ------------------------------------------------------------------ */

describe('the gauge dims with the power', () => {
  beforeEach(() => {
    useSettingsStore.setState({ musicSync: false })
    useConnectionStore.setState({ status: 'connected' })
  })

  it('marks the dock while the cabin is dark', () => {
    useLightStore.setState({ power: false })
    const { container } = render(<ControlDock />)
    const dock = container.querySelector('.dock')
    expect(dock.className).toMatch(/\bis-off\b/)

    act(() => { useLightStore.setState({ power: true }) })
    expect(dock.className).not.toMatch(/\bis-off\b/)

    const rule = block(src('components/ControlDock.css'), '.dock.is-off .brightness-seg.is-lit')
    expect(rule).toMatch(/opacity:\s*0\.\d+/)
    expect(rule).toMatch(/box-shadow:\s*none/)
    // all together: going dark does not ripple along the bar
    expect(rule).toMatch(/transition-delay:\s*0ms/)
  })
})

describe('applying a card sweeps one sheen, then clears it', () => {
  const look = { id: 'a', name: 'Evening Drive', z1: { hex: '#ff8a3d', brightness: 7 }, z2: { hex: '#3d8aff', brightness: 4 }, mode: null }

  it('sweeps a saved look the way a mood or an effect does', () => {
    vi.useFakeTimers()
    const onApply = vi.fn()
    const { container } = render(<FavoriteCard fav={look} onApply={onApply} />)
    expect(container.querySelector('.card-sheen')).toBeNull()

    act(() => { fireEvent.click(screen.getByRole('button', { name: 'Apply Evening Drive' })) })
    expect(onApply).toHaveBeenCalledWith(look)
    const first = container.querySelector('.card-sheen')
    expect(first).toBeTruthy()
    expect(first.getAttribute('aria-hidden')).toBe('true')

    // a second press replays it: a new span, not the old one left to finish
    act(() => { vi.advanceTimersByTime(200) })
    act(() => { fireEvent.click(screen.getByRole('button', { name: 'Apply Evening Drive' })) })
    const second = container.querySelector('.card-sheen')
    expect(second).not.toBe(first)
    expect(container.querySelectorAll('.card-sheen')).toHaveLength(1)

    // the first press's timer must not take the second sweep away early
    act(() => { vi.advanceTimersByTime(SHEEN_MS - 200) })
    expect(container.querySelector('.card-sheen')).toBe(second)
    act(() => { vi.advanceTimersByTime(200) })
    // left in the page it would sweep again each time its tab came back
    expect(container.querySelector('.card-sheen')).toBeNull()
  })

  it('shows the sweep over the artwork, and the selected tint under it', () => {
    const glass = src('theme/glass.css')
    expect(block(glass, '.card-sheen')).toMatch(/z-index:\s*2/)
    // the tint is a layer that fades, not a gradient that snaps
    const tint = block(glass, '.card-active::before')
    expect(tint).toMatch(/opacity:\s*0/)
    expect(tint).toMatch(/z-index:\s*-1/)
    expect(glass).toMatch(/isolation:\s*isolate/)
  })
})

describe('effect previews pan without a seam', () => {
  it('moves a wider child behind a window, each card at its own point of the loop', () => {
    const { container } = render(<EffectCard effect={{ index: 9, name: 'Red-Blue Flowing' }} />)
    const strip = container.querySelector('.effectcard-strip')
    const paint = strip.querySelector('.effectcard-paint')
    expect(paint).toBeTruthy()
    expect(strip.style.getPropertyValue('--n')).toBe('2') // 9 % 7
    // the gradient is on the child that moves; the window keeps a flat colour under it
    expect(paint.style.backgroundImage).toMatch(/gradient/)
    expect(strip.style.backgroundImage).toBe('')

    const css = src('components/cards.css')
    expect(block(css, '.effectcard-strip')).toMatch(/overflow:\s*hidden/)
    expect(block(css, '.effectcard-paint')).toMatch(/width:\s*220%/)
    expect(css).toMatch(/@keyframes eff-pan\s*\{\s*to\s*\{\s*transform:\s*translateX\(-54\.5455%\)/)
    expect(block(css, '.motion-trail > .effectcard-paint')).toMatch(/eff-pan 3s var\(--ease-loop\) infinite alternate/)
    // background-position repaints every strip on every frame
    expect(bare(css)).not.toMatch(/background-position/)
  })
})

/* ------------------------------------------------------------------ */

describe('the launch honours a Reduce motion setting that arrives late', () => {
  const HOLD_MS = 500

  beforeEach(() => {
    useSettingsStore.setState({ reduceMotion: false })
  })

  afterEach(() => {
    useSettingsStore.setState({ reduceMotion: false })
  })

  it('leaves before the video starts when the saved setting says so', () => {
    vi.useFakeTimers()
    const { container } = render(<LaunchOverlay />)
    expect(container.querySelector('.launch')).toBeTruthy()
    expect(useLaunchStore.getState().gate).toBe('held')

    // storage answers after first paint on a device: too late for the decision at mount
    act(() => { useSettingsStore.setState({ reduceMotion: true }) })
    expect(container.querySelector('.launch'), 'only the black plate so far').toBeTruthy()

    act(() => { vi.advanceTimersByTime(HOLD_MS) })
    expect(container.querySelector('.launch')).toBeNull()
    // and the car is free to draw
    expect(useLaunchStore.getState().gate).toBe('open')
  })

  it('plays as before when motion is wanted', () => {
    vi.useFakeTimers()
    const play = vi.spyOn(HTMLMediaElement.prototype, 'play')
    const { container } = render(<LaunchOverlay />)

    act(() => { vi.advanceTimersByTime(HOLD_MS) })
    expect(container.querySelector('.launch')).toBeTruthy()
    expect(play).toHaveBeenCalledTimes(1)
    expect(useLaunchStore.getState().gate).toBe('held')
    play.mockRestore()
  })
})
