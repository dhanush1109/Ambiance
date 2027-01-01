import { memo, useMemo, useState, useEffect, useId } from 'react'
import { labelFor } from '../data/effectGroups'
import {
  BODY_D,
  CAR_VIEWBOX,
  CABIN_CHROME,
  DOORS,
  PIECES,
  ZONE_CAPTION,
} from '../data/pieces'
import { useLaunchStore } from '../state/launchStore'
import { useCabin } from '../hooks/useCabin'
import { useHeroMoments } from '../hooks/useHeroMoments'
import { haptics } from '../services/haptics'
import CabinPicture from './CabinPicture'
import CarHit from './CarHit'
import './CarHero.css'

/** Matches --dur-draw. A floor so a missing animationend cannot leave the tracer on. */
const DRAW_MS = 1200

/**
 * The landing page's centrepiece: your car from above, its four doors, lit in
 * the colours the controller is actually driving right now.
 *
 * Two performance rules hold this together:
 *  - The lit pieces of each zone share ONE glow filter: two filters for the
 *    whole car. Nineteen individual filters would crawl on a mid-range tablet.
 *  - Every gradient here is static, so it rasterises once.
 *
 * Each zone is two nested groups. The inner one (.carhero-glow) carries the
 * light itself, as attributes: the SVG glow filter and the brightness. The
 * outer one (.carhero-zone) carries what the interface says about the zone:
 * selected, pulsing, breathing. They are apart because a CSS `filter` on the
 * group that holds the SVG filter REPLACES it (a presentation attribute loses
 * to any stylesheet rule). On one group, the selected zone lost its glow to a
 * brightness() rule, and the bloom showed only on the zone that was not picked.
 *
 * On the car's screen the same car is a picture with real light in it (CabinPicture.jsx): enlarged to a wide screen in the
 * dashboard, this drawing was a few faint outlines.
 */
export default function CarHero({
  zones,
  selectedZone = 3,
  power = false,
  activeMode = null,
  onSelectZone,
  onSelectDoor,
}) {
  const uid = useId().replace(/:/g, '')
  const id = (name) => `${name}-${uid}`

  const z1 = zones?.[1] ?? { hex: '#ff8a3d', brightness: 5 }
  const z2 = zones?.[2] ?? { hex: '#ff8a3d', brightness: 5 }

  // Brightness 0-9 maps to opacity. Power off leaves faint outlines only.
  const op = (b) => (power ? 0.15 + 0.85 * (Math.max(0, Math.min(9, b)) / 9) : 0.08)
  const o1 = op(z1.brightness)
  const o2 = op(z2.brightness)

  const byZone = useMemo(
    () => ({ 1: PIECES.filter((p) => p.zone === 1), 2: PIECES.filter((p) => p.zone === 2) }),
    [],
  )

  // The car draws itself once per launch — but not until the intro overlay
  // has released the gate, so the SVG tracer starts while the video's last
  // flare is still on screen. Default-open means reduced-motion (no overlay)
  // still traces immediately.
  const gate = useLaunchStore((s) => s.gate)
  const [intro, setIntro] = useState(false)
  // True once the car has drawn itself this launch: the connect sweep waits for it
  const [drawn, setDrawn] = useState(false)

  const endIntro = () => {
    setIntro(false)
    setDrawn(true)
  }

  useEffect(() => {
    if (gate === 'held') {
      // This component's first effect runs before the overlay has taken the
      // gate, so a draw may already have begun. Stop it: it would play unseen
      // behind the launch, on the slowest frames the app ever has.
      setIntro(false)
      return undefined
    }
    setIntro(true)
    const timer = setTimeout(endIntro, DRAW_MS)
    return () => clearTimeout(timer)
  }, [gate])

  // Connecting is the rarest event in the app, so it gets the biggest moment:
  // a single light sweep down the length of the car. That, and the pulse that
  // answers a zone being chosen, are events (hooks/useHeroMoments.js).
  const { pulse, ping, sweeping, endSweep } = useHeroMoments({ selectedZone, drawn })

  // The pool of light takes the colour and the brightness of the zone it is
  // showing. It always carries a colour: opacity alone turns it off, so that
  // power-off is a fade. (Set to `transparent`, the pool was already invisible
  // when its fade began, and power-off cut where power-on faded.)
  const washZone = selectedZone === 2 ? z2 : z1
  const pictured = useCabin()

  const select = (zone, doorId) => {
    haptics.tick()
    // A piece of a zone that is already selected changes nothing in state, so
    // nothing would answer the tap: pulse it here.
    if (zone === selectedZone) ping(zone)
    onSelectZone?.(zone)
    if (doorId) onSelectDoor?.(doorId)
  }

  const zoneClass = (zone) =>
    'carhero-zone' +
    (selectedZone === zone || selectedZone === 3 ? ' is-selected' : '') +
    (activeMode ? ' is-animating' : '') +
    (pulse === zone || pulse === 3 ? ' is-pulsing' : '')

  return (
    <div className={`carhero${intro ? ' is-intro' : ''}`}>
      {/* Pool of light the car sits in. Softness comes from wide gradient
          stops rather than a blur filter — same look, far cheaper. */}
      <div
        className="carhero-wash"
        aria-hidden="true"
        style={{
          '--wash': washZone.hex,
          opacity: power ? poolOf(washZone, pictured, activeMode) : 0,
        }}
      />

      {pictured ? (
        <CabinPicture
          z1={z1}
          z2={z2}
          power={power}
          selectedZone={selectedZone}
          pulse={pulse}
          activeMode={activeMode}
          held={gate === 'held'}
          sweeping={sweeping}
          endSweep={endSweep}
          onSelect={select}
        />
      ) : (
        <svg
          className="carhero-svg"
          viewBox={CAR_VIEWBOX}
          role="group"
          aria-label="Cabin light map. Tap a part of the car to select its zone."
        >
          <defs>
            <filter id={id('glow1')} x="-60%" y="-60%" width="220%" height="220%">
              <feGaussianBlur stdDeviation="5" result="b" />
              <feMerge>
                <feMergeNode in="b" />
                <feMergeNode in="b" />
                <feMergeNode in="SourceGraphic" />
              </feMerge>
            </filter>
            <filter id={id('glow2')} x="-60%" y="-60%" width="220%" height="220%">
              <feGaussianBlur stdDeviation="5" result="b" />
              <feMerge>
                <feMergeNode in="b" />
                <feMergeNode in="b" />
                <feMergeNode in="SourceGraphic" />
              </feMerge>
            </filter>

            {/* Metallic body: light along the flanks, dark at nose and tail */}
            <linearGradient id={id('body')} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#0a0c10" />
              <stop offset="28%" stopColor="#14181f" />
              <stop offset="50%" stopColor="#181c24" />
              <stop offset="72%" stopColor="#12151b" />
              <stop offset="100%" stopColor="#0a0c10" />
            </linearGradient>

            {/* Rim catches more light at the nose, like a real body crease */}
            <linearGradient id={id('rim')} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="rgba(255,255,255,0.28)" />
              <stop offset="45%" stopColor="rgba(255,255,255,0.10)" />
              <stop offset="100%" stopColor="rgba(255,255,255,0.05)" />
            </linearGradient>

            <linearGradient id={id('sheen')} x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor="rgba(255,255,255,0.07)" />
              <stop offset="30%" stopColor="rgba(255,255,255,0)" />
              <stop offset="70%" stopColor="rgba(255,255,255,0)" />
              <stop offset="100%" stopColor="rgba(255,255,255,0.03)" />
            </linearGradient>

            <linearGradient id={id('glass')} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="rgba(160,190,230,0.10)" />
              <stop offset="100%" stopColor="rgba(255,255,255,0.02)" />
            </linearGradient>

            {/* Darker than black is impossible on OLED, so the "shadow" under the
                car is a faint cool light pool that grounds it instead. */}
            <radialGradient id={id('floor')} cx="50%" cy="50%" r="50%">
              <stop offset="0%" stopColor="rgba(140,160,200,0.05)" />
              <stop offset="45%" stopColor="rgba(140,160,200,0.02)" />
              <stop offset="72%" stopColor="rgba(140,160,200,0)" />
            </radialGradient>

            {/* Top to bottom: the sweep runs nose to tail */}
            <linearGradient id={id('sweep')} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="rgba(255,255,255,0)" />
              <stop offset="50%" stopColor="rgba(255,255,255,0.30)" />
              <stop offset="100%" stopColor="rgba(255,255,255,0)" />
            </linearGradient>

            <clipPath id={id('clip')}>
              <path d={BODY_D} />
            </clipPath>
          </defs>

          {/* ---- showroom floor ---- */}
          <ellipse
            className="carhero-floor"
            cx="210"
            cy="354"
            rx="196"
            ry="344"
            fill={`url(#${id('floor')})`}
            aria-hidden="true"
          />

          {/* ---- body shell ---- */}
          <path
            className="chrome-shell"
            d={BODY_D}
            fill={`url(#${id('body')})`}
            stroke={`url(#${id('rim')})`}
            strokeWidth="2"
            aria-hidden="true"
          />

          {/* ---- interior ---- */}
          <g className="carhero-chrome" aria-hidden="true">
            {CABIN_CHROME.filter((s) => s.id !== 'body').map((s) => (
              <Chrome key={s.id} shape={s} glassFill={`url(#${id('glass')})`} />
            ))}
            <path d={BODY_D} fill={`url(#${id('sheen')})`} pointerEvents="none" />
          </g>

          {/* ---- door labels ---- */}
          <g className="carhero-doorlabels" aria-hidden="true">
            {DOORS.map((d) => (
              <text key={d.id} x={d.labelAt.x} y={d.labelAt.y} textAnchor="middle">
                {d.short}
              </text>
            ))}
          </g>

          {/* ---- first-run outline tracer ---- */}
          {intro ? (
            <path
              className="carhero-outline"
              d={BODY_D}
              pathLength="100"
              fill="none"
              stroke="rgba(255,255,255,0.35)"
              strokeWidth="2"
              aria-hidden="true"
              // The outline carries two animations (the draw, then its fade):
              // only the draw ending means the intro is over.
              onAnimationEnd={(e) => {
                if (e.animationName === 'amb-draw') endIntro()
              }}
            />
          ) : null}

          {/* ---- Zone 1: front cabin — ONE filter for all 12 pieces ---- */}
          <g data-zone="1" className={zoneClass(1)}>
            {/* The filter stays on with the power off: at that opacity the bloom
                cannot be seen, and taking it away at the instant of power-off
                made the glow go out before the strips did. */}
            <g className="carhero-glow" filter={`url(#${id('glow1')})`} opacity={o1}>
              {byZone[1].map((p) => (
                <Lit key={p.id} piece={p} color={z1.hex} />
              ))}
            </g>
          </g>

          {/* ---- Zone 2: handles & feet — ONE filter for all 7 pieces ---- */}
          <g data-zone="2" className={zoneClass(2)}>
            <g className="carhero-glow" filter={`url(#${id('glow2')})`} opacity={o2}>
              {byZone[2].map((p) => (
                <Lit key={p.id} piece={p} color={z2.hex} />
              ))}
            </g>
          </g>

          {/* ---- connect sweep: in the page only while it plays ---- */}
          {sweeping ? (
            <g clipPath={`url(#${id('clip')})`} aria-hidden="true">
              <rect
                className="carhero-sweep"
                x="0"
                y="-170"
                width="420"
                height="170"
                fill={`url(#${id('sweep')})`}
                onAnimationEnd={endSweep}
              />
            </g>
          ) : null}

          {/* ---- hit targets: transparent, fattened, focusable ---- */}
          <g className="carhero-hits">
            {PIECES.map((p) => (
              <CarHit
                key={p.id}
                piece={p}
                selected={selectedZone === p.zone}
                onSelect={() => select(p.zone, p.door)}
              />
            ))}
          </g>
        </svg>
      )}

      {/* One line under the car, in a box that never changes height. While an
          effect runs it names the effect: an effect runs across all 19 pieces,
          so the zone's caption has nothing to say then. The two used to be
          separate, and the chip appearing pushed everything below it down.
          is-mode: where the caption is hidden for room (the car screen, a
          phone on its side) the running effect still shows, as it always did. */}
      <p className={`carhero-caption${activeMode ? ' is-mode' : ''}`}>
        {activeMode ? (
          <span key={`mode-${labelFor(activeMode)}`} className="carhero-mode tick-swap" role="status">
            <span className="carhero-mode-dot" aria-hidden="true" />
            Running {labelFor(activeMode)}
          </span>
        ) : (
          <span key="zone" className="tick-swap">
            {ZONE_CAPTION[selectedZone] ?? ZONE_CAPTION[3]}
          </span>
        )}
      </p>
    </div>
  )
}

/* ------------------------------------------------------------------ */

/** How strong the pool of light is. The picture throws its own light around it: behind that one it is only the air, and no
    chosen colour is in the air while an effect runs through others. */
function poolOf(zone, pictured, activeMode) {
  const level = zone.brightness / 9
  if (!pictured) return 0.5 + 0.5 * level
  return activeMode ? 0 : 0.14 + 0.2 * level
}

const Chrome = memo(function Chrome({ shape, glassFill }) {
  const cls = `chrome-${shape.role}`
  const fill = shape.role === 'glass' ? glassFill : undefined

  if (shape.type === 'rect') {
    return (
      <rect
        className={cls}
        x={shape.x}
        y={shape.y}
        width={shape.width}
        height={shape.height}
        rx={shape.rx}
      />
    )
  }
  if (shape.type === 'ellipse') {
    return <ellipse className={cls} cx={shape.cx} cy={shape.cy} rx={shape.rx} ry={shape.ry} />
  }
  return <path className={cls} d={shape.d} fill={fill} />
})

function Lit({ piece, color }) {
  if (piece.kind === 'ring') {
    return (
      <circle
        cx={piece.cx}
        cy={piece.cy}
        r={piece.r}
        fill="none"
        stroke={color}
        strokeWidth={3.5}
        className="lit"
      />
    )
  }
  if (piece.kind === 'ellipse') {
    return (
      <ellipse
        cx={piece.cx}
        cy={piece.cy}
        rx={piece.rx}
        ry={piece.ry}
        fill={color}
        fillOpacity={0.45}
        stroke={color}
        strokeWidth={2.5}
        className="lit"
      />
    )
  }
  return (
    <path
      d={piece.d}
      fill="none"
      stroke={color}
      strokeWidth={piece.w ?? 5}
      strokeLinecap="round"
      className="lit"
    />
  )
}
