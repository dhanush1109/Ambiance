import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import Icon from './Icon'
import { useUiStore } from '../state/uiStore'
import { useBreakpoint } from '../hooks/useBreakpoint'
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

  // Stop the page behind the sheet scrolling. Save and restore rather than
  // blanking, so stacked sheets and any pre-existing value survive.
  useEffect(() => {
    if (!open) return undefined
    const previous = document.body.style.overflow
    document.body.style.overflow = 'hidden'
    return () => {
      document.body.style.overflow = previous
    }
  }, [open])

  // Announce ourselves so the hardware back button can close us
  useEffect(() => {
    if (!open) return undefined
    const id = idRef.current
    const { registerSheet, unregisterSheet } = useUiStore.getState()
    registerSheet(id, () => closeRef.current?.())
    return () => useUiStore.getState().unregisterSheet(id)
  }, [open])

  useEffect(() => {
    if (!open) return undefined

    restoreTo.current = document.activeElement
    const node = panel.current
    const focusables = () =>
      node?.querySelectorAll(
        'button:not([disabled]), [href], input:not([disabled]), select, textarea, [tabindex]:not([tabindex="-1"])',
      ) ?? []

    // Focus the first control, or the panel itself if there are none
    const first = focusables()[0]
    ;(first ?? node)?.focus?.()

    const onKey = (e) => {
      if (e.key === 'Escape') {
        e.preventDefault()
        onClose?.()
        return
      }
      if (e.key !== 'Tab') return
      const list = [...focusables()]
      if (!list.length) return
      const firstEl = list[0]
      const lastEl = list[list.length - 1]
      if (e.shiftKey && document.activeElement === firstEl) {
        e.preventDefault()
        lastEl.focus()
      } else if (!e.shiftKey && document.activeElement === lastEl) {
        e.preventDefault()
        firstEl.focus()
      }
    }

    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('keydown', onKey)
      restoreTo.current?.focus?.()
    }
  }, [open, onClose])

  /* ---------------- drag to dismiss (phone only) ---------------- */

  const drag = useRef(null)
  const closeTimer = useRef(null)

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

      // Only the handle and header start a drag. The body is left alone so a
      // scrollable sheet still scrolls, and so ColorField's own pointer
      // capture (and the rename input) are never fighting for the gesture.
      const inHandle =
        !!e.target.closest?.('.sheet-grab, .sheet-head') && !e.target.closest?.('button')
      if (!inHandle) return

      // The entrance animation fills forwards, which pins transform and would
      // silently defeat every inline value we set below. (Handed back when the
      // sheet leaves: see the layout effect on `leaving`.)
      node.style.animation = 'none'
      if (scrim.current) {
        scrim.current.style.animation = 'none'
        // Under a finger the dim tracks the drag exactly, and takes taps again
        scrim.current.classList.remove('is-following')
        scrim.current.style.pointerEvents = ''
      }

      // Catch a sheet that is still settling or leaving.
      if (closeTimer.current) {
        clearTimeout(closeTimer.current)
        closeTimer.current = null
      }
      const startOffset = liveOffset()
      node.classList.remove('is-settling', 'is-dismissing')

      drag.current = {
        id: e.pointerId,
        startY: e.clientY,
        startX: e.clientX,
        startOffset,
        height: node.getBoundingClientRect().height || 0,
        armed: false,
        samples: [{ t: e.timeStamp || Date.now(), y: startOffset }],
      }
    },
    [phone, liveOffset],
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
      node.releasePointerCapture?.(e?.pointerId)

      if (!d.armed) return

      const offset = d.samples[d.samples.length - 1]?.y ?? 0
      const velocity = velocityFrom(d.samples)
      const outcome = sheetDragOutcome({ offset, velocity, sheetHeight: d.height })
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

      let fired = false
      const onEnd = (ev) => {
        if (ev.target === node && ev.propertyName === 'transform') finish()
      }
      const finish = () => {
        if (fired) return
        fired = true
        node.removeEventListener('transitionend', onEnd)
        closeTimer.current = null
        // The panel is already off screen; the unmount must not animate again.
        draggedOut.current = true
        closeRef.current?.()
      }
      node.addEventListener('transitionend', onEnd)
      // transitionend can be dropped (and never fires in jsdom) — the sheet
      // must still close.
      closeTimer.current = setTimeout(finish, ms + 80)
    },
    [paint],
  )

  // A drag, or only a touch on the handle, parks inline styles on the panel
  // and the dim: animation: none, a transform, an opacity. Inline style
  // outranks the stylesheet, so left there they silently defeat the exit. The
  // sheet stood frozen and untappable for the length of its timer, then cut.
  // Hand both back before the first frame of the exit. A flick is the
  // exception: it is already carrying the panel out.
  useLayoutEffect(() => {
    if (!leaving) return
    const node = panel.current
    if (!node || node.classList.contains('is-dismissing')) return
    node.style.animation = ''
    node.style.transform = ''
    node.classList.remove('is-settling')
    const dim = scrim.current
    if (!dim) return
    dim.style.animation = ''
    dim.style.opacity = ''
    dim.style.pointerEvents = ''
    dim.classList.remove('is-following')
  }, [leaving])

  // Hold the sheet on screen for the length of its exit, then drop it.
  useEffect(() => {
    if (open) {
      if (exitTimer.current) {
        clearTimeout(exitTimer.current)
        exitTimer.current = null
      }
      // A flick whose close was overtaken (Escape pressed mid-flight) can leave
      // this set, and the next ordinary close would then be cut. Opening is
      // always a clean start.
      draggedOut.current = false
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
      if (closeTimer.current) clearTimeout(closeTimer.current)
      if (exitTimer.current) clearTimeout(exitTimer.current)
    },
    [],
  )

  if (!visible) return null

  return (
    <div
      className={`sheet-layer${anchor ? ' is-anchored' : ''}${leaving ? ' is-leaving' : ''}`}
      // On the way out this is a picture of a sheet, not a sheet. Dropping the
      // dialog role the instant it is dismissed means a screen reader stops
      // announcing a modal that is already closed, and nothing can be tapped
      // during the 240ms it takes to fade.
      {...(leaving ? { 'aria-hidden': 'true' } : null)}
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
