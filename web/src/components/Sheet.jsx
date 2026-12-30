import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import Icon from './Icon'
import { useUiStore } from '../state/uiStore'
import { useBreakpoint } from '../hooks/useBreakpoint'
import { arrive } from '../services/motion'
import {
  armDrag,
  exitDuration,
  exitEasing,
  rubberBand,
  sheetDragOutcome,
  velocityFrom,
} from './sheetDrag'
import './Sheet.css'

let sheetSeq = 0

/** How long the close animation runs. Matches --dur in the stylesheet. */
const EXIT_MS = 240

/** A finger that has not moved for this long has stopped: let go now, it throws nothing. */
const REST_MS = 50

/** The second tap of a quick pair comes within this long of the first. */
const DOUBLE_TAP_MS = 250

/**
 * The page behind stays put while any sheet is open.
 *
 * Counted, not saved and restored by each sheet: that is only right when the
 * last one opened is the first to close. Turn a phone with the voice sheet over
 * the colour sheet, and the lower one closed first and put back the lock it had
 * found on opening. Nothing scrolled again until the app was restarted.
 *
 * On <html>, not <body>: html is overflow-x: clip (tokens.css), so a lock on
 * body stays on body. It turned body into a one-screen scroller, the page lost
 * its height, and every sheet opened from a scrolled page threw it back to the
 * top.
 */
let locks = 0
let unlocked = ''
function lockPage() {
  const page = document.documentElement.style
  if (locks === 0) unlocked = page.overflow
  locks += 1
  page.overflow = 'hidden'
  return () => {
    locks -= 1
    if (locks === 0) page.overflow = unlocked
  }
}

/**
 * Bottom sheet on a phone, centred dialog on the tablet.
 *
 * `anchor` springs the tablet presentation from the control pane on the right
 * instead of the screen centre — for a sheet whose trigger lives there, per
 * Apple's guidance that a sheet presentation "springs from its source
 * element". Phone presentation is unaffected either way.
 *
 * On a phone the sheet can be dragged away by its handle or header. The grab
 * bar was drawn long before it did anything — an affordance promising a
 * gesture that did not exist. The physics live in ./sheetDrag.
 *
 * Focus is trapped, Escape closes, and the hardware back button closes the
 * top-most open sheet (see services/backButton.js). Dragging is an addition to
 * those, never a replacement — nothing here is reachable only by gesture.
 */
export default function Sheet({ open, title, onClose, children, footer, anchor = false }) {
  const panel = useRef(null)
  const scrim = useRef(null)
  const restoreTo = useRef(null)
  const idRef = useRef(null)
  if (idRef.current === null) idRef.current = `sheet-${(sheetSeq += 1)}`

  const phone = useBreakpoint() === 'phone'

  // `open` is the caller's intent; `visible` is what is actually on screen. They
  // differ for the length of the exit animation — without that gap a scrim tap,
  // Escape or the close button would rip the sheet out mid-frame, which is the
  // one way out of a sheet that never looked designed.
  const [visible, setVisible] = useState(open)
  const [leaving, setLeaving] = useState(false)
  // A flick-dismiss has already animated the panel away by the time it calls
  // onClose. Replaying the exit would animate an off-screen sheet.
  const draggedOut = useRef(false)
  const exitTimer = useRef(null)
  // Set while a flicked panel is on its way out: calls off the close that waits
  // for it to land
  const flight = useRef(null)

  // A shaky thumb taps twice, and the second tap was meant for the button that
  // opened the sheet, not for whatever has just risen under it. On Colour it
  // picked a near-black off the pad and turned the cabin dark; on a saved look's
  // bin it could land on Delete. So a sheet that has only just opened lets a tap
  // go by. Its header can still be caught, and nobody can aim at the rest yet.
  const openedAt = useRef(-Infinity)
  const stray = useRef(false)
  const letStrayTapGo = (e) => {
    const handle = e.target.closest?.('.sheet-grab, .sheet-head') && !e.target.closest('button')
    stray.current =
      !!e.pointerType && !handle && performance.now() - openedAt.current < DOUBLE_TAP_MS
    if (stray.current) e.stopPropagation()
  }
  const letStrayClickGo = (e) => {
    if (!stray.current) return
    stray.current = false
    e.preventDefault()
    e.stopPropagation()
  }

  // Kept in a ref so an inline arrow `onClose` doesn't re-register every render
  const closeRef = useRef(onClose)
  useEffect(() => {
    closeRef.current = onClose
  }, [onClose])

  // A leaving sheet is a picture of a sheet, so it goes on showing what it
  // showed when it was dismissed. Callers often clear the very state a sheet
  // reads as they close it: "Delete this look?" lost the look's name from
  // between its quotation marks for the whole of its exit.
  const last = useRef({ title, children, footer })
  if (open) last.current = { title, children, footer }
  const shown = open ? { title, children, footer } : last.current

  useEffect(() => (open ? lockPage() : undefined), [open])

  // Announce ourselves so the hardware back button can close us
  useEffect(() => {
    if (!open) return undefined
    const id = idRef.current
    const { registerSheet, unregisterSheet } = useUiStore.getState()
    registerSheet(id, () => closeRef.current?.())
    return () => useUiStore.getState().unregisterSheet(id)
  }, [open])

  // Focus comes in when the sheet opens and goes back when it closes. Two
  // effects, and neither may depend on onClose: callers pass a new arrow on
  // every render, and while this was one effect every redraw of the screen
  // behind took the focus back out and put it on the close button. Rename lost
  // its keyboard after each letter.
  useEffect(() => {
    if (!open) return undefined
    const opener = document.activeElement
    restoreTo.current = panel.current?.contains(opener) ? null : opener
    return () => {
      restoreTo.current?.focus?.({ preventScroll: true })
      // Opened by something that cannot take the focus back: do not leave it
      // behind in a sheet that is going
      const left = document.activeElement
      if (left && panel.current?.contains(left)) left.blur?.()
    }
  }, [open])

  // The panel is in the page one render after `open`, so this waits for both.
  useEffect(() => {
    if (!open || !visible) return undefined

    const node = panel.current
    const focusables = () =>
      node?.querySelectorAll(
        'button:not([disabled]), [href], input:not([disabled]), select, textarea, [tabindex]:not([tabindex="-1"])',
      ) ?? []

    // The sheet itself takes the focus, unless a field in it already asked for
    // it: a screen reader says which sheet it is, the next Tab is the first
    // control, and nobody who opened it by hand, or with the car's microphone
    // button, is shown a focus ring round the close button. Without scrolling:
    // the panel is still below the screen, and the page must not go looking.
    if (node && !node.contains(document.activeElement)) node.focus?.({ preventScroll: true })

    const onKey = (e) => {
      if (e.key === 'Escape') {
        e.preventDefault()
        closeRef.current?.()
        return
      }
      if (e.key !== 'Tab') return
      const list = [...focusables()]
      if (!list.length) return
      const firstEl = list[0]
      const lastEl = list[list.length - 1]
      if (e.shiftKey && (document.activeElement === firstEl || document.activeElement === node)) {
        e.preventDefault()
        lastEl.focus()
      } else if (!e.shiftKey && document.activeElement === lastEl) {
        e.preventDefault()
        firstEl.focus()
      }
    }

    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [open, visible])

  /* ---------------- drag to dismiss (phone only) ---------------- */

  const drag = useRef(null)

  const reduceMotion = () =>
    document.body.dataset.reduceMotion === '1' ||
    (typeof window !== 'undefined' &&
      typeof window.matchMedia === 'function' &&
      window.matchMedia('(prefers-reduced-motion: reduce)').matches)

  /** Live translateY, so a gesture can catch the sheet mid-flight. */
  const liveOffset = useCallback(() => {
    const node = panel.current
    if (!node) return 0
    try {
      const t = getComputedStyle(node).transform
      if (!t || t === 'none') return 0
      return new DOMMatrix(t).m42 || 0
    } catch {
      return 0
    }
  }, [])

  const paint = useCallback((y, height) => {
    const node = panel.current
    if (!node) return
    node.style.transform = y ? `translateY(${y}px)` : ''
    if (scrim.current && height > 0) {
      const progress = Math.max(0, Math.min(1, y / height))
      scrim.current.style.opacity = String(1 - 0.7 * progress)
    }
  }, [])

  const onPointerDown = useCallback(
    (e) => {
      if (!phone || e.button > 0) return
      const node = panel.current
      if (!node) return
      // The finger that has the sheet keeps it. (A primary pointer is the first
      // finger on the glass, so when one arrives the old one is gone, whatever
      // became of its release.)
      if (drag.current?.armed && !e.isPrimary) return

      // Only the handle and header start a drag. The body is left alone so a
      // scrollable sheet still scrolls, and so ColorField's own pointer
      // capture (and the rename input) are never fighting for the gesture.
      const inHandle =
        !!e.target.closest?.('.sheet-grab, .sheet-head') && !e.target.closest?.('button')
      if (!inHandle) return

      // Where it is on the glass at this instant, read before anything is
      // changed: rising, springing home or flying out, a hand that catches it
      // there must find it there.
      const startOffset = liveOffset()
      const height = node.getBoundingClientRect().height || 0
      const flicked = node.classList.contains('is-dismissing')
      const caught =
        flicked || node.classList.contains('is-settling') || Math.abs(startOffset) > 0.5
      if (caught) {
        flight.current?.()
        node.classList.add('is-dragging')
        node.classList.remove('is-settling', 'is-dismissing')
        node.setPointerCapture?.(e.pointerId)
        if (scrim.current) {
          scrim.current.classList.remove('is-following')
          scrim.current.style.pointerEvents = ''
        }
        paint(startOffset, height)
      }

      drag.current = {
        id: e.pointerId,
        startY: e.clientY,
        startX: e.clientX,
        startOffset,
        height,
        armed: false,
        caught,
        flicked,
        samples: [{ t: e.timeStamp || Date.now(), y: startOffset }],
      }
    },
    [phone, liveOffset, paint],
  )

  const onPointerMove = useCallback(
    (e) => {
      const d = drag.current
      if (!d || e.pointerId !== d.id) return

      const dy = e.clientY - d.startY
      const dx = e.clientX - d.startX

      if (!d.armed) {
        if (!armDrag({ inHandle: true, dx, dy })) return
        d.armed = true
        panel.current?.classList.add('is-dragging')
        panel.current?.setPointerCapture?.(e.pointerId)
        // From rest the dim tracks the finger exactly. On a sheet that was
        // caught moving it is somewhere of its own, and eases to its place.
        if (!d.caught) scrim.current?.classList.add('is-tracking')
      }

      const raw = d.startOffset + dy
      // Downward tracks the finger; upward resists.
      const y = raw >= 0 ? raw : -rubberBand(-raw)

      d.samples.push({ t: e.timeStamp || Date.now(), y })
      if (d.samples.length > 6) d.samples.shift()

      paint(y, d.height)
    },
    [paint],
  )

  const endDrag = useCallback(
    (e) => {
      const d = drag.current
      if (!d || (e && e.pointerId !== d.id)) return
      drag.current = null

      const node = panel.current
      if (!node) return
      node.classList.remove('is-dragging')
      scrim.current?.classList.remove('is-tracking')
      node.releasePointerCapture?.(e?.pointerId)

      // A plain touch on a sheet at rest. One that was caught moving has to be
      // sent on its way again, even by a hand that never moved it.
      if (!d.armed && !d.caught) return

      const last = d.samples[d.samples.length - 1]
      const offset = last?.y ?? 0
      // The system took the touch away: that is not letting go
      const cancelled = e?.type === 'pointercancel'
      const rested = (e?.timeStamp || last.t) - last.t > REST_MS
      const velocity = cancelled || rested || !d.armed ? 0 : velocityFrom(d.samples)
      // Only a pull closes a sheet. A mere touch on one that was opening, or on
      // its way home, sends it home; on one already flicked away it decides by
      // how far that had got.
      const goesHome = cancelled || (!d.armed && !d.flicked)
      const outcome = goesHome
        ? 'settle'
        : sheetDragOutcome({ offset, velocity, sheetHeight: d.height })
      // The exit's timing lives on the layer, so the panel and the dim behind
      // it read the same values and move as one.
      const layer = node.parentElement

      if (outcome === 'settle') {
        if (reduceMotion()) {
          paint(0, d.height)
          if (scrim.current) scrim.current.style.opacity = ''
          return
        }
        layer?.style.removeProperty('--sheet-exit')
        layer?.style.removeProperty('--sheet-exit-ease')
        node.classList.add('is-settling')
        node.style.transform = ''
        if (scrim.current) {
          // Back to full with the panel, not in one frame
          scrim.current.classList.add('is-following')
          scrim.current.style.opacity = ''
        }
        // The panel's own transition only: one from a child (the colour
        // handles glide on transform too) bubbles up here as well.
        const done = (ev) => {
          if (ev.target !== node) return
          node.removeEventListener('transitionend', done)
          node.classList.remove('is-settling')
        }
        node.addEventListener('transitionend', done)
        return
      }

      if (reduceMotion()) {
        closeRef.current?.()
        return
      }

      const ms = exitDuration(offset, velocity, d.height)
      const travel = d.height + 40 - offset
      layer?.style.setProperty('--sheet-exit', `${Math.round(ms)}ms`)
      layer?.style.setProperty('--sheet-exit-ease', exitEasing(travel, velocity, ms))
      node.classList.add('is-dismissing')
      node.style.transform = `translateY(${d.height + 40}px)`
      if (scrim.current) {
        scrim.current.classList.add('is-following')
        scrim.current.style.opacity = '0'
        // See-through from here on, so it must not take the tap meant for the
        // page behind it. The panel itself can still be caught mid-flight.
        scrim.current.style.pointerEvents = 'none'
      }

      const finish = () => {
        flight.current?.()
        // The panel is already off screen; the unmount must not animate again.
        draggedOut.current = true
        closeRef.current?.()
      }
      const onEnd = (ev) => {
        if (ev.target === node && ev.propertyName === 'transform') finish()
      }
      node.addEventListener('transitionend', onEnd)
      // transitionend can be dropped (and never fires in jsdom) — the sheet
      // must still close.
      const timer = setTimeout(finish, ms + 80)
      flight.current = () => {
        clearTimeout(timer)
        node.removeEventListener('transitionend', onEnd)
        flight.current = null
      }
    },
    [paint],
  )

  // A drag parks inline styles on the panel and the dim, and inline style
  // outranks the stylesheet: left there they silently defeat the next move.
  // So whenever the sheet is told to leave, or to come back, both are handed
  // back before the first frame, and the stylesheet carries on from wherever
  // the finger had them. A flick is the exception: it is already carrying the
  // panel out, and only must not ask to be closed a second time.
  useLayoutEffect(() => {
    const node = panel.current
    if (!node) return
    flight.current?.()
    if (leaving && node.classList.contains('is-dismissing')) return
    drag.current = null
    node.classList.remove('is-dragging', 'is-settling', 'is-dismissing')
    node.style.transform = ''
    const dim = scrim.current
    if (!dim) return
    dim.classList.remove('is-tracking', 'is-following')
    dim.style.opacity = ''
    dim.style.pointerEvents = ''
  }, [leaving])

  // Hold the sheet on screen for the length of its exit, then drop it.
  // A layout effect: the sheet turns round in the frame of the tap. After the
  // paint, it went on the old way for one frame more.
  useLayoutEffect(() => {
    if (open) {
      if (exitTimer.current) {
        clearTimeout(exitTimer.current)
        exitTimer.current = null
      }
      // A flick whose close was overtaken (Escape pressed mid-flight) can leave
      // this set, and the next ordinary close would then be cut. Opening is
      // always a clean start.
      draggedOut.current = false
      if (!visible || leaving) openedAt.current = performance.now()
      setVisible(true)
      setLeaving(false)
      return undefined
    }

    if (!visible || leaving) return undefined

    // Already animated out by the drag, or motion is off: go straight away.
    if (draggedOut.current || reduceMotion()) {
      draggedOut.current = false
      setVisible(false)
      return undefined
    }

    setLeaving(true)
    // A timer rather than transitionend: this is an animation, the panel and
    // scrim end at different moments, and jsdom fires neither.
    exitTimer.current = setTimeout(() => {
      exitTimer.current = null
      setLeaving(false)
      setVisible(false)
    }, EXIT_MS)
    return undefined
  }, [open, visible, leaving])

  useEffect(
    () => () => {
      flight.current?.()
      if (exitTimer.current) clearTimeout(exitTimer.current)
    },
    [],
  )

  if (!visible) return null

  return (
    <div
      ref={arrive}
      className={`sheet-layer${anchor ? ' is-anchored' : ''}${leaving ? ' is-leaving' : ''}`}
      // On the way out this is a picture of a sheet, not a sheet. Dropping the
      // dialog role the instant it is dismissed means a screen reader stops
      // announcing a modal that is already closed, and nothing can be tapped
      // during the 240ms it takes to fade.
      {...(leaving ? { 'aria-hidden': 'true' } : null)}
      onPointerDownCapture={letStrayTapGo}
      onClickCapture={letStrayClickGo}
    >
      <div ref={scrim} className="sheet-scrim" onClick={onClose} aria-hidden="true" />
      <div
        ref={panel}
        className="sheet glass-sheet"
        {...(leaving ? null : { role: 'dialog', 'aria-modal': 'true' })}
        aria-label={shown.title}
        tabIndex={-1}
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
      >
        <div className="sheet-grab" aria-hidden="true" />
        <div className="sheet-head">
          <h2 className="sheet-title">{shown.title}</h2>
          <button type="button" className="sheet-close pressable" onClick={onClose} aria-label="Close">
            <Icon name="close" size={20} />
          </button>
        </div>
        <div className="sheet-body">{shown.children}</div>
        {shown.footer ? <div className="sheet-foot">{shown.footer}</div> : null}
      </div>
    </div>
  )
}
