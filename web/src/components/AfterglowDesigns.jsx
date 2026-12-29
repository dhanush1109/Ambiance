import Icon from './Icon'
import { AFTERGLOW_DESIGNS, useAfterglowDesignStore } from '../state/afterglowDesignStore'
import { haptics } from '../services/haptics'
import './AfterglowThemes.css'

/**
 * Afterglow's designs, on the Saved screen: what moves behind the lyrics, on the phone and in
 * the car. One is always chosen, so they are a set of pressed/unpressed buttons, as the themes
 * below them are, each with a small picture of itself.
 */
export default function AfterglowDesigns() {
  const design = useAfterglowDesignStore((s) => s.design)
  const setDesign = useAfterglowDesignStore((s) => s.setDesign)

  return (
    <section className="ag-themes" aria-labelledby="ag-designs-title">
      <h2 id="ag-designs-title" className="section-head">
        Afterglow design
      </h2>
      <p className="ag-themes-sub">
        What moves behind the lyrics, on your phone and in the car. You can also change it while
        Afterglow is open: tap the screen.
      </p>
      <div className="ag-theme-grid ag-design-grid" role="group" aria-labelledby="ag-designs-title">
        {AFTERGLOW_DESIGNS.map((d) => {
          const on = d.id === design
          return (
            <button
              key={d.id}
              type="button"
              className={`ag-theme pressable${on ? ' is-on' : ''}`}
              aria-pressed={on}
              onClick={() => {
                if (on) return
                haptics.tick()
                setDesign(d.id)
              }}
            >
              <DesignPicture id={d.id} />
              <span className="ag-theme-text">
                <span className="ag-theme-name">{d.name}</span>
                <span className="ag-theme-sub">{d.sub}</span>
              </span>
              {on && (
                <span className="ag-theme-check" aria-hidden="true">
                  <Icon name="check" size={14} />
                </span>
              )}
            </button>
          )
        })}
      </div>
    </section>
  )
}

// The full mix's particles and the galaxy's stars: fixed places, so the pictures never change
const MOTES = [[18, 20, 2.4], [40, 66, 3.4], [58, 14, 1.8], [96, 76, 2.6], [118, 22, 3], [140, 58, 2], [30, 44, 1.6], [128, 72, 1.8], [84, 10, 2]]
const STARS = Array.from({ length: 78 }, (_, i) => {
  const d = 0.06 + 0.94 * (((i * 37) % 78) / 78)
  const a = (i % 3) * 2.094 + d * 4.6 + Math.sin(i * 12.9) * 0.22
  return [80 + Math.cos(a) * d * 62, 38 + Math.sin(a) * d * 28, 0.5 + ((i * 7) % 5) * 0.18]
})
const wave = (k) => {
  let p = ''
  for (let x = 0; x <= 160; x += 4) {
    const u = x / 160
    const y = 68 + Math.sin(Math.PI * u) * (10 - k * 2) * Math.sin(u * Math.PI * (2.2 + k * 0.7) + k * 1.3)
    p += `${x ? 'L' : 'M'}${x} ${y.toFixed(1)}`
  }
  return p
}

/** The sung line among its neighbours, as every design has it; the Words design, larger and alone. */
function Lyric({ big, y = 34 }) {
  const h = big ? 13 : 8
  return (
    <g>
      {!big && <rect x="50" y={y - 11} width="60" height="4" rx="2" className="agp-dim" />}
      <rect x={big ? 18 : 32} y={y} width={big ? 124 : 96} height={h} rx={h / 2} fill="#fff" fillOpacity={big ? 0.28 : 0.4} />
      <rect x={big ? 18 : 32} y={y} width={big ? 70 : 52} height={h} rx={h / 2} fill="#fff" fillOpacity="0.95" />
      {!big && <rect x="44" y={y + 15} width="72" height="4" rx="2" className="agp-dim" />}
    </g>
  )
}

/** A small picture of each design. Decoration: the button carries the name. */
function DesignPicture({ id }) {
  // each picture's own gradient names: a reference resolves to the first match in the page
  const g = (n) => `agd-${id}-${n}`
  const lit = { all: 0.75, glow: 0.35, words: 0.12, aurora: 0.2, waves: 0.3, galaxy: 0.15 }[id]
  return (
    <svg className="ag-theme-pic" viewBox="0 0 160 90" aria-hidden="true" focusable="false">
      <defs>
        <clipPath id={g('clip')}>
          <rect width="160" height="90" rx="9" />
        </clipPath>
        <radialGradient id={g('a')} cx="0.25" cy="0.3" r="0.7">
          <stop offset="0" stopColor="#e24b66" stopOpacity={lit} />
          <stop offset="1" stopColor="#e24b66" stopOpacity="0" />
        </radialGradient>
        <radialGradient id={g('b')} cx="0.8" cy="0.8" r="0.7">
          <stop offset="0" stopColor="#6d5cff" stopOpacity={lit} />
          <stop offset="1" stopColor="#6d5cff" stopOpacity="0" />
        </radialGradient>
        {['#ff8aa0', '#8f7bff', '#ffc46b'].map((c, i) => (
          <linearGradient key={c} id={g(`l${i}`)} x1="0" y1={id === 'aurora' ? 1 : 0} x2="0" y2={id === 'aurora' ? 0 : 1}>
            <stop offset="0" stopColor={c} stopOpacity="0.8" />
            <stop offset="1" stopColor={c} stopOpacity="0" />
          </linearGradient>
        ))}
        <radialGradient id={g('core')}>
          <stop offset="0" stopColor="#ffd7ec" stopOpacity="0.75" />
          <stop offset="1" stopColor="#c27bff" stopOpacity="0" />
        </radialGradient>
      </defs>
      <g clipPath={`url(#${g('clip')})`}>
        <rect width="160" height="90" fill="#0b0911" />
        <rect width="160" height="90" fill={`url(#${g('a')})`} />
        <rect width="160" height="90" fill={`url(#${g('b')})`} />

        {id === 'all' &&
          MOTES.map(([x, y, r], i) => (
            <circle key={x} cx={x} cy={y} r={r} fill={['#ffd59a', '#ff9fb4', '#b9adff'][i % 3]} fillOpacity="0.8" />
          ))}

        {id === 'glow' &&
          [[18, 58, 0], [52, 40, 1], [84, 100, 2], [112, 88, 0], [142, 104, 1]].map(([x, to, c]) => (
            <path key={x} d={`M${x} -2L${to - 13} 92H${to + 13}Z`} fill={`url(#${g(`l${c}`)})`} />
          ))}

        {id === 'aurora' &&
          [['M-4 40Q36 18 80 34T164 26V-14H-4Z', 0], ['M-4 54Q44 66 84 48T164 52V2H-4Z', 1], ['M-4 66Q30 52 78 66T164 62V26H-4Z', 2]].map(([d, c]) => (
            <path key={d} d={d} fill={`url(#${g(`l${c}`)})`} />
          ))}

        {id === 'waves' &&
          [0, 1, 2, 3].map((k) => (
            <path key={k} d={wave(k)} fill="none" stroke={['#ff8aa0', '#8f7bff', '#ffc46b', '#ffb0be'][k]} strokeWidth="1.6" strokeOpacity="0.9" />
          ))}

        {id === 'galaxy' && (
          <>
            <ellipse cx="80" cy="38" rx="30" ry="14" fill={`url(#${g('core')})`} />
            {STARS.map(([x, y, r], i) => (
              <circle key={i} cx={x.toFixed(1)} cy={y.toFixed(1)} r={r} fill={i % 3 ? '#fff' : '#c9b8ff'} fillOpacity="0.85" />
            ))}
          </>
        )}

        <Lyric big={id === 'words'} y={{ words: 38, waves: 26 }[id]} />
      </g>
    </svg>
  )
}
