/**
 * The second motion pass, part two: nothing jumps.
 *
 * When the layout around a block changes, the block glides to its new place
 * and what left fades where it was (services/glide.js). Where the jump could
 * be designed away instead, it was: a caption box that never changes height, a
 * "Running" bar that floats rather than pushing the grid down, a saved look
 * that arrives in view.
 *
 * jsdom has no layout, no ResizeObserver and no Element.animate, so the glide
 * is tested twice: as arithmetic, and against a small stand-in for the three
 * browser pieces it leans on.
 */
// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'

import CarHero from '../components/CarHero'
import EffectsScreen from '../screens/EffectsScreen'
import FavoritesScreen from '../screens/FavoritesScreen'
import HomeScreen from '../screens/HomeScreen'
import { ghostBox, glideRef, planMoves, sortRecords, watchGlide } from '../services/glide'
import { mockTransport } from '../services/mockTransport'
import { _setTransport } from '../services/transport'
import { useUiStore } from '../state/uiStore'
import { useLightStore } from '../state/lightStore'
import { useConnectionStore } from '../state/connectionStore'
import { useFavoritesStore } from '../state/favoritesStore'
import { useSettingsStore } from '../state/settingsStore'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const block = (css, selector) => {
  const m = css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))
  return m ? m[0] : ''
}

const scrolledTo = (y) => Object.defineProperty(window, 'scrollY', { value: y, configurable: true })

beforeEach(() => {
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  document.body.dataset.reduceMotion = '0'
  delete document.documentElement.dataset.shell
  scrolledTo(0)
  window.matchMedia = (q) => ({
    matches: false, media: q, onchange: null,
    addEventListener() {}, removeEventListener() {},
    addListener() {}, removeListener() {}, dispatchEvent: () => false,
  })
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.restoreAllMocks()
})

/* ------------------------------------------------------------------ */

describe('glide: the arithmetic', () => {
  const at = (entries) => new Map(entries)
  const a = { id: 'a' }
  const b = { id: 'b' }

  it('starts a block where it was, and leaves the unmoved alone', () => {
    const before = at([[a, { x: 0, y: 100 }], [b, { x: 0, y: 300 }]])
    const after = at([[a, { x: 0, y: 100 }], [b, { x: 0, y: 113 }]])
    // b went up 187: it is drawn 187 lower than its new place, and glides home
    expect(planMoves(before, after)).toEqual([{ el: b, dx: 0, dy: 187 }])
  })

  it('gives a new block no move: it has an entrance of its own', () => {
    expect(planMoves(at([]), at([[a, { x: 0, y: 40 }]]))).toEqual([])
  })

  it('ignores less than a pixel', () => {
    const before = at([[a, { x: 10, y: 100 }]])
    expect(planMoves(before, at([[a, { x: 10.4, y: 100.9 }]]))).toEqual([])
    expect(planMoves(before, at([[a, { x: 11, y: 100 }]]))).toEqual([{ el: a, dx: -1, dy: 0 }])
  })

  it('does not move what the browser already held still by scrolling', () => {
    // A card above the viewport went: everything below is 187 higher on the
    // page, and the browser scrolled up by 187 to keep it where it was
    const before = at([[a, { x: 0, y: 20 }], [b, { x: 0, y: 500 }]])
    const after = at([[a, { x: 0, y: 20 }], [b, { x: 0, y: 313 }]])
    const moves = planMoves(before, after, -187)
    // b has the same place on the glass: not a move
    expect(moves.find((m) => m.el === b)).toBeUndefined()
    // a kept its place on the page, so on the glass it is the one that moved
    expect(moves).toEqual([{ el: a, dx: 0, dy: -187 }])
  })

  it('draws the copy of what left where it was on the glass, not on the page', () => {
    const last = { left: 16, top: 101, width: 358, height: 187 }
    expect(ghostBox(last)).toEqual(last)
    // the page scrolled up by 187 to hold the view: the copy goes up with it
    expect(ghostBox(last, -187)).toEqual({ left: 16, top: -86, width: 358, height: 187 })
  })

  it('tells a row that left from a row that was only put back elsewhere', () => {
    const container = document.createElement('div')
    const [one, two, three, fresh] = [0, 1, 2, 3].map(() => document.createElement('div'))
    container.append(one, two, fresh) // three is gone, fresh is new, two was re-inserted
    const text = document.createTextNode('x')

    const sorted = sortRecords(
      [
        { removedNodes: [two, three, text], addedNodes: [] },
        { removedNodes: [], addedNodes: [two, fresh, text] },
      ],
      container,
    )

    expect(sorted.gone).toEqual([three])
    expect(sorted.moved).toEqual([two])
    expect(sorted.added).toEqual([fresh])
  })
})

/* ------------------------------------------------------------------ */

describe('glide: where the browser cannot do it', () => {
  it('does nothing at all in jsdom, and says so by returning a no-op', () => {
    const el = document.createElement('div')
    const stop = watchGlide(el)
    expect(typeof stop).toBe('function')
    expect(el.hasAttribute('data-glide')).toBe(false)
    expect(() => stop()).not.toThrow()
    expect(() => watchGlide(null)()).not.toThrow()
    expect(() => glideRef(null)).not.toThrow()
  })

  it('never touches className: the car screen test pins it exactly', () => {
    const glide = src('services/glide.js')
    expect(glide).not.toMatch(/container\.class(Name|List)/)
    expect(glide).toMatch(/container\.dataset\.glide = ''/)
    expect(block(src('theme/glass.css'), '[data-glide]')).toMatch(/position:\s*relative/)
  })
})

describe('glide: against a stand-in browser', () => {
  let observers
  let played
  let stops

  /** Give an element the layout jsdom does not compute. */
  const place = (el, box) => {
    const { top = 0, left = 0, width = 358, height = 100, parent = document.body } = box
    const props = { offsetTop: top, offsetLeft: left, offsetWidth: width, offsetHeight: height, offsetParent: parent }
    for (const [key, value] of Object.entries(props)) {
      Object.defineProperty(el, key, { value, configurable: true })
    }
  }

  /** A container with children stacked 110 apart. */
  const stack = (n) => {
    const container = document.createElement('div')
    document.body.appendChild(container)
    place(container, { top: 60, height: n * 110 })
    const kids = Array.from({ length: n }, (_, i) => {
      const kid = document.createElement('section')
      kid.id = `kid-${i}`
      kid.innerHTML = `<h2 id="title-${i}">Card ${i}</h2>`
      container.appendChild(kid)
      place(kid, { top: i * 110, parent: container })
      return kid
    })
    return { container, kids }
  }

  const watch = (container) => {
    const stop = watchGlide(container)
    stops.push(stop)
    return stop
  }
  /** What the browser does after a layout: tell the observers. */
  const resized = () => { for (const o of observers) o.callback([], o) }
  /** Let the MutationObserver deliver. */
  const mutated = async () => { await Promise.resolve(); await Promise.resolve() }
  const glides = () => played.filter((p) => 'transform' in p.frames[0] && !('opacity' in p.frames[0]))
  const glideOf = (el) => glides().filter((p) => p.el === el)

  beforeEach(() => {
    observers = []
    played = []
    stops = []
    globalThis.ResizeObserver = class {
      constructor(callback) { this.callback = callback; this.seen = new Set(); observers.push(this) }
      observe(el) { this.seen.add(el) }
      unobserve(el) { this.seen.delete(el) }
      disconnect() { this.seen.clear(); observers.splice(observers.indexOf(this), 1) }
    }
    Element.prototype.animate = function animate(frames, timing) {
      const record = { el: this, frames, timing, finish: null }
      const finished = new Promise((resolve) => { record.finish = resolve })
      played.push(record)
      return { finished }
    }
  })

  afterEach(() => {
    for (const stop of stops) stop()
    delete globalThis.ResizeObserver
    delete Element.prototype.animate
    document.body.innerHTML = ''
  })

  it('marks the container and takes the mark away again', () => {
    const { container } = stack(2)
    const stop = watch(container)
    expect(container.dataset.glide).toBe('')
    stop()
    expect(container.hasAttribute('data-glide')).toBe(false)
  })

  it('glides the blocks below something that grew', () => {
    const { container, kids } = stack(3)
    watch(container)
    resized() // the first reading only records
    expect(played).toHaveLength(0)

    place(kids[1], { top: 160, parent: container }) // kids[0] grew by 50
    place(kids[2], { top: 270, parent: container })
    resized()

    expect(glideOf(kids[0])).toHaveLength(0)
    for (const kid of [kids[1], kids[2]]) {
      const [g] = glideOf(kid)
      expect(g.frames).toEqual([
        { transform: 'translate(0px, -50px)' },
        { transform: 'translate(0px, 0px)' },
      ])
      // added on top of whatever is already running, so a second change mid-flight carries on
      expect(g.timing).toMatchObject({ duration: 320, composite: 'add' })
      expect(g.timing.easing).toBe('cubic-bezier(0.32, 0.72, 0, 1)')
    }

    // nothing moved since: nothing plays
    played.length = 0
    resized()
    expect(played).toHaveLength(0)
  })

  it('falls back to a plain glide where additive animation is refused', () => {
    const { container, kids } = stack(2)
    watch(container)
    const plain = []
    kids[1].animate = (frames, timing) => {
      if (timing.composite) throw new TypeError('composite not supported')
      plain.push({ frames, timing })
      return { finished: Promise.resolve() }
    }
    place(kids[1], { top: 150, parent: container })
    expect(() => resized()).not.toThrow()
    expect(plain).toHaveLength(1)
    expect(plain[0].timing.composite).toBeUndefined()
  })

  it('leaves a fading copy of what was removed, and glides the rest up', async () => {
    vi.useFakeTimers()
    const { container, kids } = stack(3)
    watch(container)

    container.removeChild(kids[0])
    place(kids[1], { top: 0, parent: container })
    place(kids[2], { top: 110, parent: container })
    await mutated()

    const ghost = container.querySelector('.is-ghost')
    expect(ghost, 'a copy stands in for the card').toBeTruthy()
    expect(ghost).not.toBe(kids[0])
    expect(ghost.textContent).toBe('Card 0')
    // where the card last was, and out of everyone's way
    expect(ghost.style.position).toBe('absolute')
    expect(ghost.style.top).toBe('0px')
    expect(ghost.style.height).toBe('100px')
    expect(ghost.style.pointerEvents).toBe('none')
    expect(ghost.getAttribute('aria-hidden')).toBe('true')
    expect(ghost.inert).toBe(true)
    // a picture: it must not answer to the ids of the real thing
    expect(ghost.id).toBe('')
    expect(ghost.querySelector('[id]')).toBeNull()

    const fade = played.find((p) => p.el === ghost)
    expect(fade.frames[0]).toMatchObject({ opacity: 1 })
    expect(fade.frames[1]).toMatchObject({ opacity: 0 })
    expect(fade.timing).toMatchObject({ duration: 140, fill: 'forwards' })

    expect(glideOf(kids[1])[0].frames[0]).toEqual({ transform: 'translate(0px, 110px)' })
    expect(glideOf(kids[2])[0].frames[0]).toEqual({ transform: 'translate(0px, 110px)' })

    // The copy never waits on an event alone: a tab hidden mid-fade fires none
    vi.advanceTimersByTime(140 + 120)
    expect(container.querySelector('.is-ghost')).toBeNull()
    // and it is never measured, moved or copied itself
    await mutated()
    expect(played.filter((p) => p.el === ghost)).toHaveLength(1)
    expect(container.querySelectorAll('.is-ghost')).toHaveLength(0)
  })

  it('takes the copy away as soon as its fade ends', async () => {
    const { container, kids } = stack(2)
    watch(container)
    container.removeChild(kids[0])
    place(kids[1], { top: 0, parent: container })
    await mutated()

    const ghost = container.querySelector('.is-ghost')
    played.find((p) => p.el === ghost).finish()
    await mutated()
    expect(container.querySelector('.is-ghost')).toBeNull()
  })

  it('holds the view still when the removed card was above it', async () => {
    scrolledTo(300)
    const { container, kids } = stack(3)
    watch(container)

    // The browser's own anchoring: the page is 110 shorter above the view, so
    // it scrolls up by 110 and what is on the glass does not move
    container.removeChild(kids[0])
    place(kids[1], { top: 0, parent: container })
    place(kids[2], { top: 110, parent: container })
    scrolledTo(190)
    await mutated()

    expect(glides(), 'same place on the glass: nothing glides').toHaveLength(0)
    // the copy stays with the card's old place on the glass, which is out of sight
    expect(container.querySelector('.is-ghost').style.top).toBe('-110px')
  })

  it('does not mistake a row put back in a new place for one that left', async () => {
    const { container, kids } = stack(3)
    const settled = vi.fn(() => [])
    kids[2].getAnimations = settled
    watch(container)

    container.insertBefore(kids[2], kids[0]) // what React does to a keyed row that moved
    place(kids[2], { top: 0, parent: container })
    place(kids[0], { top: 110, parent: container })
    place(kids[1], { top: 220, parent: container })
    await mutated()

    expect(container.querySelector('.is-ghost')).toBeNull()
    expect(glideOf(kids[2])[0].frames[0]).toEqual({ transform: 'translate(0px, 220px)' })
    expect(glideOf(kids[0])[0].frames[0]).toEqual({ transform: 'translate(0px, -110px)' })
    // re-inserting a node restarts its CSS entrance: it is finished at once
    expect(settled).toHaveBeenCalledWith({ subtree: true })
  })

  it('gives a new block no glide, and glides what it pushed down', async () => {
    const { container, kids } = stack(2)
    watch(container)

    const banner = document.createElement('section')
    container.insertBefore(banner, kids[0])
    place(banner, { top: 0, parent: container })
    place(kids[0], { top: 110, parent: container })
    place(kids[1], { top: 220, parent: container })
    await mutated()

    expect(glideOf(banner)).toHaveLength(0)
    expect(glideOf(kids[0])[0].frames[0]).toEqual({ transform: 'translate(0px, -110px)' })
    // and the new block is watched from now on
    expect(observers[0].seen.has(banner)).toBe(true)
  })

  it('moves nothing under either reduced-motion switch, and remembers where things are', async () => {
    const { container, kids } = stack(3)
    watch(container)

    document.body.dataset.reduceMotion = '1'
    container.removeChild(kids[0])
    place(kids[1], { top: 0, parent: container })
    place(kids[2], { top: 110, parent: container })
    await mutated()
    expect(played).toHaveLength(0)
    expect(container.querySelector('.is-ghost')).toBeNull()

    // switched back on: the move that happened meanwhile is not replayed late
    document.body.dataset.reduceMotion = '0'
    resized()
    expect(played).toHaveLength(0)

    window.matchMedia = (q) => ({ matches: /reduce/.test(q), media: q, addEventListener() {}, removeEventListener() {} })
    place(kids[2], { top: 200, parent: container })
    resized()
    expect(played).toHaveLength(0)
  })

  it('forgets everything while its screen is hidden, so coming back is not a move', () => {
    const { container, kids } = stack(2)
    watch(container)

    place(container, { top: 60, parent: null }) // display: none
    resized()
    // the layout changed behind the hidden tab
    place(container, { top: 60 })
    place(kids[1], { top: 300, parent: container })
    resized()
    expect(played).toHaveLength(0)

    // from here on it is watching again
    place(kids[1], { top: 320, parent: container })
    resized()
    expect(glideOf(kids[1])).toHaveLength(1)
  })

  it('treats a new width as a reflow, not as movement', () => {
    const { container, kids } = stack(2)
    watch(container)

    place(container, { top: 60, width: 812 }) // rotated
    place(kids[1], { top: 80, parent: container })
    resized()
    expect(played).toHaveLength(0)
  })

  it('never moves what must stay put', () => {
    const { container, kids } = stack(4)
    kids[1].setAttribute('data-glide-skip', '')
    kids[2].style.position = 'sticky'
    kids[3].innerHTML = '<div class="sheet-layer"></div>' // a fixed sheet inside: a transform would re-anchor it
    watch(container)

    for (const [i, kid] of kids.entries()) place(kid, { top: i * 110 + 40, parent: container })
    resized()

    expect(glideOf(kids[0])).toHaveLength(1)
    expect(glideOf(kids[1])).toHaveLength(0)
    expect(glideOf(kids[2])).toHaveLength(0)
    expect(glideOf(kids[3])).toHaveLength(0)
  })

  it('does nothing on the car screen', () => {
    document.documentElement.dataset.shell = 'car'
    const { container, kids } = stack(2)
    watch(container)
    expect(container.hasAttribute('data-glide')).toBe(false)
    expect(observers).toHaveLength(0)
    place(kids[1], { top: 300, parent: container })
    expect(played).toHaveLength(0)
  })

  it('stops listening when it is told to', async () => {
    const { container, kids } = stack(2)
    const stop = watch(container)
    stop()
    container.removeChild(kids[0])
    await mutated()
    expect(played).toHaveLength(0)
    expect(observers).toHaveLength(0)
  })

  it('keeps the copy from starting an entrance of its own', () => {
    const rule = src('theme/glass.css').match(/\.is-ghost,\s*\.is-ghost \*\s*\{[^}]*\}/)?.[0] ?? ''
    expect(rule).toMatch(/animation:\s*none !important/)
    expect(rule).toMatch(/transition:\s*none !important/)
  })
})

/* ------------------------------------------------------------------ */

describe('the Running bar floats instead of pushing the grid down', () => {
  const mode = { family: 'rgb', index: 3, name: 'Cyan-Orange Gradient' }

  beforeEach(() => {
    useLightStore.setState({ activeMode: null })
    useConnectionStore.setState({ status: 'connected' })
  })

  afterEach(() => {
    useLightStore.setState({ activeMode: null })
    useConnectionStore.getState().reset()
  })

  it('is always in the page, after the grid, and only shown while an effect runs', () => {
    const { container } = render(<EffectsScreen />)
    const bar = container.querySelector('.effects-active')
    const grid = container.querySelector('.grid-effects')

    expect(bar).toBeTruthy()
    // after the grid: appearing cannot move a card under the finger that pressed it
    expect(grid.compareDocumentPosition(bar) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy()
    expect(bar.className).not.toMatch(/is-on/)
    expect(bar.getAttribute('aria-hidden')).toBe('true')
    expect(bar.querySelector('button').disabled).toBe(true)

    act(() => { useLightStore.setState({ activeMode: mode }) })
    expect(container.querySelector('.effects-active')).toBe(bar)
    expect(bar.className).toMatch(/is-on/)
    expect(bar.hasAttribute('aria-hidden')).toBe(false)
    expect(bar.querySelector('button').disabled).toBe(false)
    expect(bar.textContent).toContain('Cyan-Orange Gradient')
  })

  it('goes on naming the effect while it slides away', () => {
    useLightStore.setState({ activeMode: mode })
    const { container } = render(<EffectsScreen />)
    const bar = container.querySelector('.effects-active')

    act(() => { useLightStore.setState({ activeMode: null }) })
    expect(bar.className).not.toMatch(/is-on/)
    expect(bar.textContent).toContain('Cyan-Orange Gradient')
    // out of reach while it is not shown
    expect(bar.getAttribute('aria-hidden')).toBe('true')
    expect(bar.querySelector('button').disabled).toBe(true)
  })

  it('sits above the tab bar, and is truly hidden at rest', () => {
    const css = src('screens/screens.css')
    const rest = block(css, '.effects-active')
    expect(rest).toMatch(/position:\s*sticky/)
    expect(rest).toMatch(/bottom:\s*calc\(var\(--nav-h\) \+ var\(--sab\) \+ var\(--s3\)\)/)
    expect(rest).toMatch(/opacity:\s*0/)
    expect(rest).toMatch(/visibility:\s*hidden/)
    const on = block(css, '.effects-active.is-on')
    expect(on).toMatch(/visibility:\s*visible/)
    expect(on).toMatch(/opacity:\s*1/)
    // it moves by transform and opacity only
    expect(rest + on).not.toMatch(/transition:[^;]*\b(height|margin|bottom|top)\b/)
  })
})

describe('the line under the car never changes height', () => {
  const zones = { 1: { hex: '#ff8a3d', brightness: 9 }, 2: { hex: '#3d8aff', brightness: 5 } }

  it('names a running effect in the caption box, not in a box of its own', () => {
    const { container, rerender } = render(<CarHero zones={zones} power selectedZone={3} />)
    const caption = container.querySelector('.carhero-caption')
    expect(caption.textContent.trim().length).toBeGreaterThan(0)
    expect(container.querySelector('.carhero-mode')).toBeNull()
    expect(caption.className).not.toMatch(/is-mode/)

    rerender(<CarHero zones={zones} power selectedZone={3} activeMode={{ name: 'Rainbow Gradient' }} />)
    // the same box, now holding the chip
    expect(container.querySelector('.carhero-caption')).toBe(caption)
    expect(container.querySelectorAll('.carhero-caption')).toHaveLength(1)
    const chip = container.querySelector('.carhero-mode')
    expect(caption.contains(chip)).toBe(true)
    expect(chip.textContent).toContain('Running Rainbow Gradient')
    expect(chip.getAttribute('role')).toBe('status')
    expect(caption.className).toMatch(/is-mode/)
  })

  it('reserves two lines, and still names the effect where the caption is hidden for room', () => {
    const hero = src('components/CarHero.css')
    expect(block(hero, '.carhero-caption')).toMatch(/min-height:\s*3em/)
    // a phone on its side: only the zone caption goes
    expect(hero).toMatch(/\.carhero-caption:not\(\.is-mode\)\s*\{\s*display:\s*none/)
    // the car screen: the same
    expect(block(src('screens/HomeScreen.css'), '.home-car .carhero-caption.is-mode')).toMatch(/display:\s*grid/)
  })
})

/* ------------------------------------------------------------------ */

describe('saved looks arrive, move and leave without a jump', () => {
  beforeEach(() => {
    _setTransport(mockTransport)
    useFavoritesStore.setState({ items: [] })
    useUiStore.setState({ tab: 'favorites', toast: null, sheets: [] })
    Element.prototype.scrollIntoView = vi.fn()
  })

  afterEach(() => {
    delete Element.prototype.scrollIntoView
    useFavoritesStore.setState({ items: [] })
  })

  const rows = (container) => [...container.querySelectorAll('.fav-row')]
  const save = () => act(() => { fireEvent.click(screen.getByRole('button', { name: /save current/i })) })

  it('brings a new look in at once and into view', () => {
    vi.useFakeTimers()
    const { container } = render(<FavoritesScreen />)
    act(() => { vi.advanceTimersByTime(700) }) // the list has had its first showing

    save()
    const [row] = rows(container)
    expect(row.className).toMatch(/is-new/)
    expect(row.className).not.toMatch(/anim-rise/)
    expect(row.style.animationDelay).toBe('')
    expect(Element.prototype.scrollIntoView).toHaveBeenCalledWith({ block: 'nearest' })
    expect(Element.prototype.scrollIntoView.mock.contexts[0]).toBe(row)

    act(() => { vi.advanceTimersByTime(240) })
    expect(rows(container)[0].className).toBe('fav-row')
  })

  it('does not scroll by itself on the car screen', () => {
    document.documentElement.dataset.shell = 'car'
    render(<FavoritesScreen />)
    save()
    expect(Element.prototype.scrollIntoView).not.toHaveBeenCalled()
  })

  it('plays the list cascade once, on its first showing only', () => {
    vi.useFakeTimers()
    useFavoritesStore.getState().add('One')
    useFavoritesStore.getState().add('Two')
    const { container } = render(<FavoritesScreen />)

    expect(rows(container).every((r) => /anim-rise/.test(r.className))).toBe(true)
    expect(rows(container)[1].style.animationDelay).toBe('30ms')

    act(() => { vi.advanceTimersByTime(700) })
    // no entrance is left on a row: a reorder re-inserts one, and it would replay
    expect(rows(container).every((r) => r.className === 'fav-row')).toBe(true)
    expect(rows(container)[1].style.animationDelay).toBe('')
  })

  it('keeps keyboard focus on the arrow that moved the row', () => {
    vi.useFakeTimers()
    useFavoritesStore.getState().add('One')
    useFavoritesStore.getState().add('Two')
    useFavoritesStore.getState().add('Three')
    render(<FavoritesScreen />)
    act(() => { vi.advanceTimersByTime(700) })

    const down = screen.getByRole('button', { name: 'Move One down' })
    down.focus()
    act(() => { fireEvent.click(down) })

    expect(useFavoritesStore.getState().items.map((i) => i.name)).toEqual(['Two', 'One', 'Three'])
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Move One down' }))

    // at the end of the list its own arrow is disabled: the other one takes the focus
    act(() => { fireEvent.click(document.activeElement) })
    expect(useFavoritesStore.getState().items.map((i) => i.name)).toEqual(['Two', 'Three', 'One'])
    expect(screen.getByRole('button', { name: 'Move One down' }).disabled).toBe(true)
    expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Move One up' }))
  })

  it('makes room for the tab bar when a look is brought into view', () => {
    const css = src('screens/settings.css')
    expect(block(css, '.fav-row')).toMatch(/scroll-margin-bottom:\s*calc\(var\(--nav-h\)/)
    expect(block(css, '.fav-row.is-new')).toMatch(/animation:\s*amb-rise var\(--dur\) var\(--ease\) backwards/)
  })
})

/* ------------------------------------------------------------------ */

describe('the app wakes when the car connects', () => {
  beforeEach(() => {
    _setTransport(mockTransport)
    useConnectionStore.getState().reset()
    useSettingsStore.setState({ musicSync: false })
    useLightStore.setState({ activeMode: null })
  })

  afterEach(() => {
    useConnectionStore.getState().reset()
  })

  it('gives each quick mood its place in the ripple', () => {
    const { container } = render(<HomeScreen />)
    const chips = [...container.querySelectorAll('.home-quickchip')]
    expect(chips).toHaveLength(6)
    expect(chips.map((c) => c.style.getPropertyValue('--i'))).toEqual(['0', '1', '2', '3', '4', '5'])

    const css = src('screens/HomeScreen.css')
    expect(block(css, '.home-quickchip')).toMatch(/calc\(var\(--i, 0\) \* 30ms\)/)
    // going dark is immediate and all together: bad news does not ripple
    expect(block(css, '.home-quickchip:disabled')).toMatch(/transition-delay:\s*0ms/)
    // and the car screen has no ripple at all
    expect(block(css, "html[data-shell='car'] .home-quickchip")).toMatch(/transition-delay:\s*0ms/)
  })

  it('shows the connect card working while it reaches for the controller', () => {
    const { container } = render(<HomeScreen />)
    const card = container.querySelector('.home-connect')
    expect(card.className).not.toMatch(/is-busy/)
    expect(card.hasAttribute('aria-busy')).toBe(false)
    expect(card.querySelector('.home-connect-btn').textContent).toBe('Connect by MAC')

    act(() => { useConnectionStore.setState({ status: 'connecting' }) })
    expect(card.className).toMatch(/is-busy/)
    expect(card.getAttribute('aria-busy')).toBe('true')
    const label = card.querySelector('.home-connect-btn .tick-swap')
    expect(label.textContent).toBe('Connecting…')
    expect(card.querySelector('.home-connect-btn').disabled).toBe(true)

    // dropped, and trying again by itself: still working, and the button is yours again
    act(() => { useConnectionStore.setState({ status: 'reconnecting' }) })
    expect(card.className).toMatch(/is-busy/)
    expect(card.querySelector('.home-connect-btn').disabled).toBe(false)

    expect(block(src('screens/HomeScreen.css'), '.home-connect.is-busy .home-connect-icon')).toMatch(
      /animation:\s*amb-pulse var\(--dur-breathe-fast\) var\(--ease-loop\) infinite/,
    )
  })

  it('pings the status dot once when the link comes up, and never on the car', () => {
    const css = src('components/StatusPill.css')
    const ping = block(css, '.tone-ok .statuspill-dot::after')
    expect(ping).toMatch(/animation:\s*statuspill-ping var\(--dur-sheen\) var\(--ease\) 1/)
    // at rest the ring is not there at all
    expect(ping).toMatch(/opacity:\s*0/)
    expect(block(css, "html[data-shell='car'] .statuspill-dot::after")).toMatch(/display:\s*none/)
    // it grows by transform, never from nothing
    expect(css).toMatch(/@keyframes statuspill-ping\s*\{[^@]*scale\(1\)[^@]*scale\(3\.2\)/)
  })
})
