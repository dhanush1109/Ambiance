import { useEffect, useId, useRef } from 'react'
import { CABIN, CABIN_AT, CABIN_OUTLINE } from '../data/cabinMap'
import { PIECES } from '../data/pieces'
import { cabinPainter, drawLook, effectLight, lightOf } from '../engine/cabinPicture'
import { useLightStore } from '../state/lightStore'
import CarHit from './CarHit'
import './CabinPicture.css'

/** The 19 pieces where the rendered car has them, as things to tap. */
const TAPS = PIECES.map((p) => {
  const at = CABIN_AT[p.id]
  const d = `M${at.map((q) => q.join(' ')).join(' L')}${at.length === 1 ? ' h0.1' : ''}`
  return { ...p, kind: 'strip', d }
})

/** The piece nearest to a point of the picture. */
function nearest(x, y) {
  let best = null
  let least = Infinity
  for (const p of PIECES) {
    for (const [px, py] of CABIN_AT[p.id]) {
      const d = (px - x) ** 2 + (py - y) ** 2
      if (d < least) [best, least] = [p, d]
    }
  }
  return best
}

/**
 * The rendered car in the light of the moment: what CarHero shows on the car's screen in place of the drawing.
 * The light goes from one look to the next, comes up when the film at the start has ended ([held]), and wanders through an
 * effect's colours while one runs.
 */
export default function CabinPicture({ z1, z2, power, selectedZone, pulse, activeMode, held, sweeping, endSweep, onSelect }) {
  const uid = useId().replace(/:/g, '')
  const frame = useRef(null)
  const canvas = useRef(null)
  const painter = useRef(null)
  const first = useRef(true)
  const speed = useLightStore((s) => s.speed)

  useEffect(() => {
    const p = cabinPainter(frame.current, canvas.current)
    painter.current = p
    p.fit()
    const size = typeof ResizeObserver === 'function' ? new ResizeObserver(p.fit) : null
    size?.observe(frame.current.parentElement)
    return () => {
      size?.disconnect()
      p.end()
    }
  }, [])

  const mode = activeMode?.family
  const effect = activeMode?.name
  useEffect(() => {
    if (held) return
    // The zone you did not pick steps back a little, and the one just picked dips once (as in CarHero.css)
    const zone = (id) => (selectedZone === 3 || selectedZone === id ? 1 : 0.7) * (pulse === 3 || pulse === id ? 0.3 : 1)
    const level = (z, id) => (power ? (z.brightness / 9) ** 1.6 * zone(id) : 0)
    const own = [...lightOf(z1.hex, power ? z1.brightness : 0, zone(1)), ...lightOf(z2.hex, power ? z2.brightness : 0, zone(2))]
    let light = own
    if (power && mode) {
      light = mode !== 'mic' && effect
        ? effectLight(effect, speed, level(z1, 1), level(z2, 2))
        : (ms) => own.map((v) => v * (0.72 + 0.28 * Math.sin(ms / 620))) // the lights listen by themselves: they breathe
    }
    painter.current.show(light, first.current ? 900 : pulse ? 60 : 240)
    first.current = false
  }, [z1.hex, z1.brightness, z2.hex, z2.brightness, power, selectedZone, pulse, mode, effect, speed, held])

  return (
    <div className="cabinpic">
      <div className="cabinpic-frame" ref={frame}>
        <canvas ref={canvas} aria-hidden="true" />
        <svg
          className="cabinpic-touch"
          viewBox={`0 0 ${CABIN.width} ${CABIN.height}`}
          role="group"
          aria-label="Cabin light map. Tap a part of the car to select its zone."
        >
          {/* Anywhere on the car is the lamp nearest to it: on a car's screen the lamps are a few millimetres apart */}
          <rect
            width={CABIN.width}
            height={CABIN.height}
            fill="transparent"
            onClick={(e) => {
              const r = e.currentTarget.getBoundingClientRect()
              const p = nearest(((e.clientX - r.left) / r.width) * CABIN.width, ((e.clientY - r.top) / r.height) * CABIN.height)
              onSelect(p.zone, p.door)
            }}
          />
          {TAPS.map((p) => (
            <CarHit key={p.id} piece={p} width={70} selected={selectedZone === p.zone} onSelect={() => onSelect(p.zone, p.door)} />
          ))}
          {sweeping ? (
            <g clipPath={`url(#cabin-${uid})`} aria-hidden="true">
              <defs>
                <clipPath id={`cabin-${uid}`}>
                  <path d={CABIN_OUTLINE} />
                </clipPath>
                <linearGradient id={`sweep-${uid}`} x1="0" y1="0" x2="0" y2="1">
                  <stop offset="0%" stopColor="rgba(255,255,255,0)" />
                  <stop offset="50%" stopColor="rgba(255,255,255,0.3)" />
                  <stop offset="100%" stopColor="rgba(255,255,255,0)" />
                </linearGradient>
              </defs>
              <rect
                className="cabinpic-sweep"
                y="-500"
                width={CABIN.width}
                height="500"
                fill={`url(#sweep-${uid})`}
                onAnimationEnd={endSweep}
              />
            </g>
          ) : null}
        </svg>
      </div>
    </div>
  )
}

/** The car on its side in a mood's two colours, for the mood's card. Decoration beside a name, as MiniCar is. */
export function CabinCard({ z1, z2, b1, b2, className = '' }) {
  const canvas = useRef(null)
  useEffect(() => drawLook(canvas.current, z1, b1, z2, b2), [z1, z2, b1, b2])
  return <canvas ref={canvas} className={`minicar cabinpic-card ${className}`} data-minicar="" aria-hidden="true" />
}
