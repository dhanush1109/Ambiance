import { useEffect, useRef } from 'react'
import { haptics, createDetent } from '../services/haptics'
import { calm } from '../services/motion'
import { HYSTERESIS_PX } from './sheetDrag'

/** A tap may slip this far and still be one: a thumb rolls, more so in a car. */
const TAP_SLIP_PX = 16
import './Brightness.css'

/**
 * A tick per step crossed, so a drag feels like a detented dial rather than a
 * smooth slider — the firmware has exactly ten stops and the hand should know
 * it. Rate-limited, because a fast sweep would otherwise be one long buzz.
 *
 * Only the pointer and keyboard handlers call this. Programmatic changes —
 * applying a mood, restoring state on connect — arrive as props and never
 * reach these paths, so they stay silent by construction rather than by care.
 */
const detentTick = createDetent(() => haptics.tick(), 80)

/**
 * Discrete steps matching the firmware. Brightness is 0–9; animation
 * speed reuses this control as 1–6.
 */
export default function Brightness({
  value = 5,
  min = 0,
  max = 9,
  label = 'Brightness',
  onChange,
  onCommit,
  disabled = false,
  ends = null, // ['Slow', 'Fast']: words at the two ends, in place of the heading and its number
}) {
  const root = useRef(null)
  const ref = useRef(null)
  // The finger on the bar: { id, x, y, live }. Live once it is setting the level.
  const hold = useRef(null)

  // The level on screen before this render. A change that arrives on its own
  // (a mood, a zone switch, a key held down) fills as a cascade counted from
  // here, not from the left end of the bar: one step up lights at once, and a
  // jump from 2 to 9 runs 0, 30, 60ms... instead of making the top bar wait
  // for nine. See Brightness.css.
  const shown = useRef(value)
  const byHand = useRef(false)
  // The last bar that was already lit. A level set by hand has no bars waiting
  // their turn: they light together, under the finger that asked for them.
  const edge = byHand.current ? max : shown.current - min
  useEffect(() => {
    shown.current = value
    byHand.current = false
  }, [value])

  const levelFrom = (e) => {
    const el = ref.current
    if (!el) return null
    const r = el.getBoundingClientRect()
    const ratio = Math.max(0, Math.min(1, (e.clientX - r.left) / r.width))
    return min + Math.round(ratio * (max - min))
  }

  const follow = (e) => {
    const l = levelFrom(e)
    if (l !== null && l !== value) {
      byHand.current = true
      detentTick()
      onChange?.(l)
    }
  }

  const take = (e) => {
    hold.current.live = true
    e.currentTarget.setPointerCapture?.(e.pointerId)
    // Under a thumb the bar has no delay at all and the readout does not tick
    // (Brightness.css). A class set here rather than state: it must be on
    // before the change below is drawn, and this path runs on every drag.
    root.current?.classList.add('is-dragging')
    follow(e)
  }

  const start = (e) => {
    // One finger sets it. A second is ignored; a new first one is not, so a
    // release that never arrived cannot lock the bar.
    if (disabled || (hold.current && !e.isPrimary)) return
    hold.current = { id: e.pointerId, x: e.clientX, y: e.clientY, live: false }
    // A thumb that lands here may only be on its way down the page: the bar
    // waits until it moves along it, or lifts. (The stylesheet leaves vertical
    // scrolling to the browser, which then takes the touch away again.) A mouse
    // cannot mean anything else, and the car screen has nothing to scroll.
    if (e.pointerType === 'touch' && !calm()) return
    take(e)
  }

  const move = (e) => {
    const h = hold.current
    if (!h || e.pointerId !== h.id) return
    if (h.live) {
      follow(e)
      return
    }
    const dx = Math.abs(e.clientX - h.x)
    if (dx >= HYSTERESIS_PX && dx > Math.abs(e.clientY - h.y)) take(e)
  }

  const end = (e) => {
    const h = hold.current
    if (!h || e.pointerId !== h.id) return
    hold.current = null
    if (h.live) {
      e.currentTarget.releasePointerCapture?.(e.pointerId)
      root.current?.classList.remove('is-dragging')
      onCommit?.(value)
      return
    }
    // It never became a drag. Lifted where it landed, it was a tap, and sets
    // the level there; taken away by a scroll, it was never meant for the bar.
    const moved = Math.hypot(e.clientX - h.x, e.clientY - h.y)
    if (e.type === 'pointercancel' || moved >= TAP_SLIP_PX) return
    follow(e)
    onCommit?.(levelFrom(e) ?? value)
  }

  const key = (e) => {
    let next = null
    if (e.key === 'ArrowLeft' || e.key === 'ArrowDown') next = Math.max(min, value - 1)
    if (e.key === 'ArrowRight' || e.key === 'ArrowUp') next = Math.min(max, value + 1)
    if (e.key === 'Home') next = min
    if (e.key === 'End') next = max
    if (next === null) return
    e.preventDefault()
    if (next !== value) detentTick()
    onChange?.(next)
    onCommit?.(next)
  }

  return (
    <div ref={root} className={`brightness${ends ? ' has-ends' : ''}`}>
      {ends ? (
        <span className="brightness-end" aria-hidden="true">{ends[0]}</span>
      ) : (
        <div className="brightness-head">
          <span className="brightness-label caps-label">{label}</span>
          {/* keyed so the number ticks over rather than snapping */}
          <span key={value} className="brightness-value tnum tick-swap">
            {value}/{max}
          </span>
        </div>
      )}

      <div
        ref={ref}
        className={`brightness-track${disabled ? ' is-disabled' : ''}`}
        role="slider"
        aria-label={label}
        aria-valuemin={min}
        aria-valuemax={max}
        aria-valuenow={value}
        aria-valuetext={`${label} ${value} of ${max}`}
        aria-disabled={disabled || undefined}
        tabIndex={disabled ? -1 : 0}
        onPointerDown={start}
        onPointerMove={move}
        onPointerUp={end}
        onPointerCancel={end}
        onKeyDown={key}
      >
        {Array.from({ length: max - min + 1 }, (_, i) => (
          <span
            key={i}
            className={`brightness-seg${i <= value - min ? ' is-lit' : ''}`}
            // How many bars this one is past the level the bar was at
            style={{ '--i': Math.max(0, i - edge - 1) }}
            aria-hidden="true"
          />
        ))}
      </div>
      {ends ? <span className="brightness-end" aria-hidden="true">{ends[1]}</span> : null}
    </div>
  )
}
