/**
 * The third motion pass, part one: sheets and sliders that cannot be broken.
 *
 * Everything here was found by interrupting the app halfway: typing in a sheet
 * while the screen behind it redraws, closing one that is still opening, putting
 * a second finger on it, letting go after a rest, tapping twice. jsdom draws and
 * animates nothing, so these pin the wiring; the frames themselves were measured
 * in a browser (ARCHITECTURE.md, 9k).
 */
// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { useState } from 'react'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'

vi.mock('../services/dashcamUpload', async (original) => ({
  ...(await original()),
  resolveClipPlayback: vi.fn(async () => ({ mode: 'stream', url: 'blob:clip' })),
}))

import Sheet from '../components/Sheet'
import Brightness from '../components/Brightness'
import ColorField from '../components/ColorField'
import DashcamScreen from '../screens/DashcamScreen'
import FavoritesScreen from '../screens/FavoritesScreen'
import { handleBackButton } from '../services/backButton'
import { resolveClipPlayback } from '../services/dashcamUpload'
import { useClipStore } from '../state/clipStore'
import { useDashcamStore } from '../state/dashcamStore'
import { useFavoritesStore } from '../state/favoritesStore'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const block = (css, selector) =>
  css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))?.[0] ?? ''

/** A finger. jsdom has no PointerEvent; MouseEvent carries the coordinates. */
const finger = (el, type, x = 0, y = 0, t = 0, { id = 1, primary = true, kind } = {}) => {
  const ev = new MouseEvent(type, { bubbles: true, cancelable: true, clientX: x, clientY: y })
  for (const [k, v] of Object.entries({ pointerId: id, isPrimary: primary, pointerType: kind, timeStamp: t })) {
    Object.defineProperty(ev, k, { value: v })
  }
  fireEvent(el, ev)
}

/** Give the panel a real size and swallow the capture calls jsdom lacks. */
const prep = (el, width = 400, height = 600) => {
  el.setPointerCapture = () => {}
  el.releasePointerCapture = () => {}
  el.getBoundingClientRect = () => ({
    top: 0, left: 0, right: width, bottom: height, width, height, x: 0, y: 0, toJSON: () => {},
  })
  return el
}

const media = (matches) => (q) => ({
  matches: typeof matches === 'function' ? matches(q) : matches, media: q, onchange: null,
  addEventListener() {}, removeEventListener() {},
  addListener() {}, removeListener() {}, dispatchEvent: () => false,
})

beforeEach(() => {
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  useSettingsStore.setState({ haptics: false })
  document.body.dataset.reduceMotion = '0'
  document.documentElement.style.overflow = ''
  delete document.documentElement.dataset.shell
  window.matchMedia = media(false)
})

afterEach(() => {
  cleanup()
  vi.useRealTimers()
  delete document.documentElement.dataset.shell
})

/* ------------------------------------------------------------------ */

describe('focus stays where it was put', () => {
  /** A caller as they really are: a new onClose on every render. */
  function Rename() {
    const [open, setOpen] = useState(false)
    const [name, setName] = useState('Look 1')
    return (
      <>
        <button type="button" onClick={() => setOpen(true)}>Rename</button>
        <Sheet open={open} title="Rename look" onClose={() => setOpen(false)}>
          <input aria-label="Name" value={name} onChange={(e) => setName(e.target.value)} autoFocus />
        </Sheet>
      </>
    )
  }

  it('keeps the name field focused while you type', () => {
    render(<Rename />)
    const opener = screen.getByRole('button', { name: 'Rename' })
    opener.focus()
    fireEvent.click(opener)
    const field = screen.getByLabelText('Name')
    expect(document.activeElement).toBe(field)

    // Each letter redraws the caller, which hands the sheet a new onClose. The
    // focus effect depended on it, and sent the focus to the close button.
    fireEvent.change(field, { target: { value: 'Look 1x' } })
    expect(document.activeElement).toBe(field)
    fireEvent.change(field, { target: { value: 'Look 1xy' } })
    expect(document.activeElement).toBe(field)
  })

  it('goes back to the button that opened it, and Escape still closes', () => {
    render(<Rename />)
    const opener = screen.getByRole('button', { name: 'Rename' })
    opener.focus()
    fireEvent.click(opener)
    fireEvent.change(screen.getByLabelText('Name'), { target: { value: 'x' } })
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(document.activeElement).toBe(opener)
  })

  it('goes into a sheet that has no field of its own, without scrolling to it', () => {
    const focus = vi.spyOn(HTMLElement.prototype, 'focus')
    const { rerender } = render(<Sheet open={false} title="T" onClose={() => {}}>body</Sheet>)
    rerender(<Sheet open title="T" onClose={() => {}}>body</Sheet>)
    // The panel is not in the page on the render that opens it. Until this
    // waited for it, a newly opened sheet never received the focus at all. The
    // sheet takes it, not its close button: opened by hand, or by the car's
    // microphone button, that would only be a ring round the X.
    const sheet = screen.getByRole('dialog', { name: 'T' })
    expect(document.activeElement).toBe(sheet)
    expect(focus).toHaveBeenLastCalledWith({ preventScroll: true })
    focus.mockRestore()
    expect(block(src('components/Sheet.css'), '.sheet:focus')).toMatch(/outline:\s*none/)

    // and the keyboard cannot walk out of it backwards
    fireEvent.keyDown(document, { key: 'Tab', shiftKey: true })
    expect(sheet.contains(document.activeElement)).toBe(true)
    expect(document.activeElement).not.toBe(sheet)
  })

  it('saves the name with the key that says Done', () => {
    useFavoritesStore.setState({
      items: [{ id: 'a', name: 'Evening', z1: { hex: '#ff0000', brightness: 5 }, z2: { hex: '#0000ff', brightness: 5 }, mode: null, createdAt: 1 }],
    })
    useUiStore.setState({ tab: 'favorites' })
    render(<FavoritesScreen />)
    fireEvent.click(screen.getByRole('button', { name: 'Rename Evening' }))
    const field = screen.getByLabelText('Name')
    expect(field.getAttribute('enterkeyhint')).toBe('done')
    fireEvent.change(field, { target: { value: 'Night' } })
    fireEvent.keyDown(field, { key: 'Enter' })
    expect(useFavoritesStore.getState().items[0].name).toBe('Night')
    expect(screen.queryByRole('dialog')).toBeNull()
  })
})

/* ------------------------------------------------------------------ */

describe('a sheet turns round from where it is', () => {
  const css = src('components/Sheet.css')

  it('has two poses and a transition, and no keyframes to restart', () => {
    expect(css).not.toMatch(/@keyframes|\banimation\b/)
    expect(block(css, '.sheet')).toMatch(/transform:\s*var\(--closed\)/)
    expect(block(css, '.sheet')).toMatch(/transition:\s*transform/)
    expect(block(css, '.sheet-layer[data-mounted] .sheet')).toMatch(/transform:\s*none/)
    expect(block(css, '.sheet-layer.is-leaving .sheet')).toMatch(/transform:\s*var\(--closed\)/)
    // open comes before leaving: same weight, so the later one wins
    expect(css.indexOf('.sheet-layer[data-mounted] .sheet {')).toBeLessThan(
      css.indexOf('.sheet-layer.is-leaving .sheet {'),
    )
  })

  it('is put in the page closed and opened before the first frame', () => {
    const { container } = render(<Sheet open title="T" onClose={() => {}}>body</Sheet>)
    expect(container.querySelector('.sheet-layer').hasAttribute('data-mounted')).toBe(true)
  })

  it('reopened halfway out, it is open and clean', () => {
    vi.useFakeTimers()
    const { container, rerender } = render(<Sheet open title="T" onClose={() => {}}>body</Sheet>)
    const panel = prep(container.querySelector('.sheet'))
    finger(container.querySelector('.sheet-head'), 'pointerdown', 100, 0, 0)
    finger(panel, 'pointermove', 100, 120, 16)
    rerender(<Sheet open={false} title="T" onClose={() => {}}>body</Sheet>)
    rerender(<Sheet open title="T" onClose={() => {}}>body</Sheet>)
    act(() => { vi.advanceTimersByTime(1000) })
    expect(container.querySelector('.sheet')).toBe(panel)
    expect(panel.style.transform).toBe('')
    expect(panel.className).not.toMatch(/is-(dragging|settling|dismissing)/)
    expect(container.querySelector('.sheet-layer').className).not.toMatch(/is-leaving/)
  })

  it('takes no taps but on what is drawn', () => {
    // The layer covers the whole screen: while a flicked sheet was still flying
    // out it swallowed the tap meant for the page
    expect(block(css, '.sheet-layer')).toMatch(/pointer-events:\s*none/)
    expect(block(css, '.sheet-scrim')).toMatch(/pointer-events:\s*auto/)
    expect(block(css, '.sheet')).toMatch(/pointer-events:\s*auto/)
    for (const gone of ['.sheet-layer.is-leaving .sheet', '.sheet-layer.is-leaving .sheet-scrim']) {
      expect(block(css, gone), gone).toMatch(/pointer-events:\s*none/)
    }
  })
})

/* ------------------------------------------------------------------ */

describe('a hand on the sheet', () => {
  const open = (onClose = vi.fn()) => {
    const { container, rerender } = render(<Sheet open title="T" onClose={onClose}>body</Sheet>)
    const panel = prep(container.querySelector('.sheet'))
    return { onClose, panel, head: container.querySelector('.sheet-head'), dim: container.querySelector('.sheet-scrim'), rerender, container }
  }
  /** A fast pull of 200px, still going at 1040ms. (Never from 0: that reads as no time given.) */
  const pull = ({ head, panel }) => {
    finger(head, 'pointerdown', 100, 0, 1000)
    finger(panel, 'pointermove', 100, 100, 1020)
    finger(panel, 'pointermove', 100, 200, 1040)
  }

  it('flies away when it is thrown', () => {
    const s = open()
    pull(s)
    finger(s.panel, 'pointerup', 100, 200, 1045)
    expect(s.panel.className).toMatch(/is-dismissing/)
  })

  it('goes back when the hand rested before letting go', () => {
    // The same pull, held still for a moment: its speed was long gone
    const s = open()
    pull(s)
    finger(s.panel, 'pointerup', 100, 200, 1400)
    expect(s.panel.className).toMatch(/is-settling/)
    expect(s.panel.className).not.toMatch(/is-dismissing/)
  })

  it('goes back when the system takes the touch away', () => {
    const s = open()
    pull(s)
    finger(s.panel, 'pointercancel', 100, 200, 1045)
    expect(s.panel.className).toMatch(/is-settling/)
    expect(s.onClose).not.toHaveBeenCalled()
  })

  it('ignores a second finger, and obeys a new first one', () => {
    const s = open()
    pull(s)
    finger(s.head, 'pointerdown', 180, 0, 1050, { id: 2, primary: false })
    finger(s.head, 'pointerup', 180, 0, 1060, { id: 2, primary: false })
    // still held by the first, exactly where it was
    expect(s.panel.style.transform).toBe('translateY(200px)')
    expect(s.panel.className).toMatch(/is-dragging/)
    finger(s.panel, 'pointermove', 100, 80, 1300)
    expect(s.panel.style.transform).toBe('translateY(80px)')

    // its release never came: the next first finger takes over
    finger(s.head, 'pointerdown', 100, 0, 1900, { id: 3 })
    finger(s.panel, 'pointermove', 100, 40, 1920, { id: 3 })
    expect(s.panel.style.transform).toBe('translateY(40px)')
  })

  it('asks to be closed once, however it goes', () => {
    vi.useFakeTimers()
    const s = open()
    pull(s)
    finger(s.panel, 'pointerup', 100, 200, 1045)
    // Escape while it is still flying out: the parent closes it there and then
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(s.onClose).toHaveBeenCalledTimes(1)
    s.rerender(<Sheet open={false} title="T" onClose={s.onClose}>body</Sheet>)
    act(() => { vi.advanceTimersByTime(2000) })
    expect(s.onClose).toHaveBeenCalledTimes(1)
    expect(s.container.querySelector('.sheet-layer')).toBeNull()
  })

  it('reads where the sheet is before it changes anything', () => {
    // Switching the entrance off first made that place 0, and the sheet snapped
    // fully open under the finger that had caught it halfway up
    const js = src('components/Sheet.jsx')
    const down = js.slice(js.indexOf('const onPointerDown'), js.indexOf('const onPointerMove'))
    const read = down.indexOf('liveOffset()')
    for (const change of ["classList.add('is-dragging')", 'classList.remove(', 'paint(startOffset']) {
      expect(down.indexOf(change), change).toBeGreaterThan(read)
    }
  })

  it('has a handle a thumb can hit', () => {
    const css = src('components/Sheet.css')
    // the whole strip above the header; the bar is only drawn on it
    expect(block(css, '.sheet-grab')).toMatch(/margin:\s*calc\(var\(--s3\) \* -1\) calc\(var\(--s5\) \* -1\) 0/)
    expect(block(css, '.sheet-grab::before')).toMatch(/width:\s*40px/)
  })
})

/* ------------------------------------------------------------------ */

describe('a shaky double tap', () => {
  function Colour({ onPick }) {
    const [open, setOpen] = useState(false)
    return (
      <>
        <button type="button" onClick={() => setOpen(true)}>Colour</button>
        <Sheet open={open} title="Colour" onClose={() => setOpen(false)}>
          <button type="button" onPointerDown={onPick} onClick={onPick}>pad</button>
        </Sheet>
      </>
    )
  }
  const tap = (el, kind = 'touch') => {
    finger(el, 'pointerdown', 10, 10, 0, { kind })
    finger(el, 'pointerup', 10, 10, 0, { kind })
    fireEvent.click(el)
  }

  it('does not reach what has just risen under the finger', () => {
    vi.useFakeTimers()
    const onPick = vi.fn()
    const { container } = render(<Colour onPick={onPick} />)
    fireEvent.click(screen.getByRole('button', { name: 'Colour' }))
    act(() => { vi.advanceTimersByTime(120) })
    tap(screen.getByText('pad'))
    expect(onPick).not.toHaveBeenCalled()

    // nor does it close the sheet it has just opened
    tap(container.querySelector('.sheet-scrim'))
    expect(screen.queryByRole('dialog')).toBeTruthy()

    // a moment later a tap is a tap
    act(() => { vi.advanceTimersByTime(200) })
    tap(screen.getByText('pad'))
    expect(onPick).toHaveBeenCalledTimes(2) // its pointerdown and its click
    tap(container.querySelector('.sheet-scrim'))
    expect(screen.queryByRole('dialog')).toBeNull()
  })

  it('leaves the header free to be caught on its way up', () => {
    vi.useFakeTimers()
    const { container } = render(<Colour onPick={() => {}} />)
    fireEvent.click(screen.getByRole('button', { name: 'Colour' }))
    const panel = prep(container.querySelector('.sheet'))
    finger(container.querySelector('.sheet-head'), 'pointerdown', 100, 0, 0, { kind: 'touch' })
    finger(panel, 'pointermove', 100, 60, 16, { kind: 'touch' })
    expect(panel.style.transform).toBe('translateY(60px)')
  })
})

/* ------------------------------------------------------------------ */

describe('the page behind a sheet', () => {
  it('is locked where the page scrolls, and stays where it was', () => {
    const { unmount } = render(<Sheet open title="T" onClose={() => {}}>x</Sheet>)
    // html is overflow-x: clip, so a lock on body never reached the page. It
    // cut the page to one screen instead, and threw it back to the top.
    expect(document.documentElement.style.overflow).toBe('hidden')
    expect(document.body.style.overflow).toBe('')
    unmount()
    expect(document.documentElement.style.overflow).toBe('')
    expect(block(src('components/Sheet.css'), '.sheet-scrim')).toMatch(/touch-action:\s*none/)
  })

  it('is free again when every sheet has closed, in whatever order', () => {
    const lock = () => document.documentElement.style.overflow
    const lower = render(<Sheet open title="Colour" onClose={() => {}}>x</Sheet>)
    const upper = render(<Sheet open title="Tell the lights" onClose={() => {}}>x</Sheet>)
    // The lower one goes first, as when a phone is turned. Each used to put back
    // what it had found, and the upper one had found a lock: nothing scrolled
    // again until the app was restarted.
    lower.unmount()
    expect(lock(), 'one is still open').toBe('hidden')
    upper.unmount()
    expect(lock()).toBe('')
  })
})

/* ------------------------------------------------------------------ */

describe('scrolling past a slider', () => {
  const slider = () => {
    const onChange = vi.fn()
    const onCommit = vi.fn()
    const { container } = render(<Brightness value={3} min={1} max={6} onChange={onChange} onCommit={onCommit} />)
    return { onChange, onCommit, root: container.querySelector('.brightness'), track: prep(container.querySelector('.brightness-track'), 500, 48) }
  }
  const touch = { kind: 'touch' }

  it('leaves the level alone when the thumb is only on its way past', () => {
    const { track, onChange, onCommit, root } = slider()
    finger(track, 'pointerdown', 480, 20, 0, touch)
    finger(track, 'pointermove', 484, 60, 16, touch)
    finger(track, 'pointermove', 486, 120, 32, touch)
    expect(root.className).not.toMatch(/is-dragging/)
    // the browser took the touch for a scroll
    finger(track, 'pointercancel', 486, 120, 40, touch)
    expect(onChange).not.toHaveBeenCalled()
    expect(onCommit).not.toHaveBeenCalled()

    // or, where there was nothing to scroll, it simply lifted somewhere else
    finger(track, 'pointerdown', 480, 20, 100, touch)
    finger(track, 'pointerup', 482, 90, 200, touch)
    expect(onChange).not.toHaveBeenCalled()
  })

  it('follows a thumb that moves along it', () => {
    const { track, onChange, onCommit, root } = slider()
    finger(track, 'pointerdown', 200, 20, 0, touch)
    finger(track, 'pointermove', 206, 21, 16, touch)
    expect(onChange).not.toHaveBeenCalled() // could still be either
    finger(track, 'pointermove', 400, 24, 32, touch)
    expect(onChange).toHaveBeenLastCalledWith(5)
    expect(root.className).toMatch(/is-dragging/)
    finger(track, 'pointerup', 400, 24, 48, touch)
    expect(onCommit).toHaveBeenCalledTimes(1)
    expect(root.className).not.toMatch(/is-dragging/)
  })

  it('takes a tap where it lands, a thumb that rolls a little included', () => {
    const { track, onChange, onCommit } = slider()
    finger(track, 'pointerdown', 498, 20, 0, touch)
    expect(onChange).not.toHaveBeenCalled()
    finger(track, 'pointerup', 499, 21, 60, touch)
    expect(onChange).toHaveBeenCalledWith(6)
    expect(onCommit).toHaveBeenCalledWith(6)

    // Eight pixels each way: too far for a still finger, too little for a drag
    // or a scroll. It was neither, and the tap was simply lost.
    onChange.mockClear()
    finger(track, 'pointerdown', 2, 20, 100, touch)
    finger(track, 'pointermove', 10, 28, 120, touch)
    finger(track, 'pointerup', 10, 28, 140, touch)
    expect(onChange).toHaveBeenCalledWith(1)
  })

  it('lights together under a hand, and one after another by itself', () => {
    const Bar = ({ level }) => {
      const [own, setOwn] = useState(null)
      return <Brightness value={own ?? level} onChange={setOwn} />
    }
    const waits = (c) => [...c.querySelectorAll('.brightness-seg')].map((s) => Number(s.style.getPropertyValue('--i')))
    const { container, rerender } = render(<Bar level={1} />)
    rerender(<Bar level={4} />) // a mood
    expect(waits(container).slice(0, 5)).toEqual([0, 0, 0, 1, 2])
    const track = prep(container.querySelector('.brightness-track'), 500, 48)
    finger(track, 'pointerdown', 498, 20, 0, touch)
    finger(track, 'pointerup', 498, 20, 60, touch)
    expect(container.querySelector('.brightness-track').getAttribute('aria-valuenow')).toBe('9')
    expect(waits(container).every((i) => i === 0)).toBe(true)
  })

  it('answers a mouse, and a finger on the car screen, at once', () => {
    const { track, onChange } = slider()
    finger(track, 'pointerdown', 498, 20, 0, { kind: 'mouse' })
    expect(onChange).toHaveBeenCalledWith(6)
    cleanup()

    document.documentElement.dataset.shell = 'car'
    const car = slider()
    finger(car.track, 'pointerdown', 498, 20, 0, touch)
    expect(car.onChange).toHaveBeenCalledWith(6)

    const css = src('components/Brightness.css')
    expect(block(css, '.brightness-track')).toMatch(/touch-action:\s*pan-y/)
    expect(block(css, "html[data-shell='car'] .brightness-track")).toMatch(/touch-action:\s*none/)
  })

  it('is set by one finger', () => {
    const { track, onChange } = slider()
    finger(track, 'pointerdown', 100, 20, 0, { kind: 'mouse' })
    onChange.mockClear()
    finger(track, 'pointerdown', 498, 20, 10, { id: 2, primary: false, kind: 'touch' })
    finger(track, 'pointermove', 480, 20, 20, { id: 2, primary: false, kind: 'touch' })
    finger(track, 'pointerup', 480, 20, 30, { id: 2, primary: false, kind: 'touch' })
    expect(onChange).not.toHaveBeenCalled()
    finger(track, 'pointermove', 498, 20, 40, { kind: 'mouse' })
    expect(onChange).toHaveBeenCalledWith(6)
  })
})

describe('the colour pad', () => {
  it('is steered by one finger', () => {
    const onChange = vi.fn()
    const { container } = render(<ColorField hex="#ff8a3d" onChange={onChange} onCommit={() => {}} />)
    const pad = prep(container.querySelector('.colorfield-pad'), 300, 160)
    finger(pad, 'pointerdown', 150, 80, 0)
    onChange.mockClear()
    finger(pad, 'pointerdown', 10, 150, 10, { id: 2, primary: false })
    finger(pad, 'pointermove', 12, 150, 20, { id: 2, primary: false })
    finger(pad, 'pointerup', 12, 150, 30, { id: 2, primary: false })
    expect(onChange).not.toHaveBeenCalled()
    expect(container.querySelector('.colorfield').getAttribute('data-grab')).toBe('pad')
    finger(pad, 'pointermove', 200, 60, 40)
    expect(onChange).toHaveBeenCalledTimes(1)
  })
})

/* ------------------------------------------------------------------ */

describe('the Dash Cam player', () => {
  const clip = { name: 'clip-1.mp4', size: 1000, state: 'uploaded', uploadedAt: 1 }

  const play = async () => {
    useClipStore.setState({ ledger: [clip], queue: [], phase: 'idle', kick: () => {} })
    useDashcamStore.setState({ phase: 'ready', status: { at: Date.now(), sd: {} }, refresh: async () => {} })
    useUiStore.setState({ tab: 'dashcam' })
    const { container } = render(<DashcamScreen />)
    await act(async () => { fireEvent.click(screen.getByText('clip-1.mp4')) })
    const player = container.querySelector('.dc-player')
    expect(player).toBeTruthy()
    return { container, video: container.querySelector('video') }
  }

  it('closes on the back button, and stays on Dash Cam', async () => {
    const { container, video } = await play()
    const pause = vi.spyOn(video, 'pause')
    vi.useFakeTimers()
    act(() => { handleBackButton({}) })
    expect(useUiStore.getState().tab).toBe('dashcam')
    // the sound stops at once; the picture fades
    expect(pause).toHaveBeenCalled()
    const leaving = container.querySelector('.dc-player')
    expect(leaving.className).toMatch(/is-leaving/)
    expect(leaving.getAttribute('role')).toBeNull()
    act(() => { vi.advanceTimersByTime(140) })
    expect(container.querySelector('.dc-player')).toBeNull()
    // and back is free again for the next thing
    expect(useUiStore.getState().sheets).toHaveLength(0)
  })

  it('does not play on behind another tab', async () => {
    const { container } = await play()
    act(() => { useUiStore.getState().setTab('home') })
    expect(container.querySelector('video')).toBeNull()
  })

  it('does not open where nobody can see it', async () => {
    // The clip is found on a slow connection, and by then the tab was left
    let found
    resolveClipPlayback.mockImplementationOnce(() => new Promise((r) => { found = () => r({ mode: 'stream', url: 'blob:late' }) }))
    useClipStore.setState({ ledger: [clip], queue: [], phase: 'idle', kick: () => {} })
    useDashcamStore.setState({ phase: 'ready', status: { at: Date.now(), sd: {} }, refresh: async () => {} })
    useUiStore.setState({ tab: 'dashcam' })
    const { container } = render(<DashcamScreen />)
    await act(async () => { fireEvent.click(screen.getByText('clip-1.mp4')) })
    act(() => { useUiStore.getState().setTab('home') })
    await act(async () => { found() })
    expect(container.querySelector('video')).toBeNull()
    expect(useUiStore.getState().sheets).toHaveLength(0)
  })

  it('turns round if it is closed while it is still fading up', () => {
    // as the sheet does, and the question after a voice miss: two poses, no keyframes
    for (const [file, sel] of [['screens/dashcam.css', '.dc-player'], ['components/VoiceSheet.css', '.voice-teach']]) {
      const css = src(file)
      expect(block(css, sel), sel).toMatch(/opacity:\s*0/)
      expect(block(css, sel), sel).not.toMatch(/animation/)
      expect(block(css, `${sel}[data-mounted]`), sel).toMatch(/opacity:\s*1/)
      expect(block(css, `${sel}.is-leaving`), sel).toMatch(/opacity:\s*0/)
      expect(css.indexOf(`${sel}[data-mounted] {`)).toBeLessThan(css.indexOf(`${sel}.is-leaving {`))
    }
  })

  it('goes at once when motion is reduced', async () => {
    document.body.dataset.reduceMotion = '1'
    const { container } = await play()
    fireEvent.click(screen.getByRole('button', { name: 'Close player' }))
    expect(container.querySelector('.dc-player')).toBeNull()
  })

  it('shows that it is syncing, and keeps room for the storage bar', async () => {
    const { container } = await play()
    const bar = container.querySelector('.dc-bar')
    // no reading yet: the bar is there, unseen, so nothing jumps when it comes
    expect(bar.className).toMatch(/is-unknown/)
    act(() => { useDashcamStore.setState({ status: { at: Date.now(), sd: { usedPct: 40 } } }) })
    expect(container.querySelector('.dc-bar')).toBe(bar)
    expect(bar.className).not.toMatch(/is-unknown/)
    expect(bar.firstChild.style.getPropertyValue('--f')).toBe('0.4')

    const sync = screen.getByRole('button', { name: 'Sync dashcam clips now' })
    expect(sync.querySelector('.dc-spin')).toBeNull()
    act(() => { useClipStore.setState({ phase: 'uploading' }) })
    expect(sync.querySelector('.dc-spin')).toBeTruthy()
  })
})
