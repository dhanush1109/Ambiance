import Icon from './Icon'
import { AFTERGLOW_THEMES, useAfterglowThemeStore } from '../state/afterglowThemeStore'
import { haptics } from '../services/haptics'
import './AfterglowThemes.css'

/**
 * Afterglow's themes, on the Saved screen: what Show Afterglow puts on the car screen.
 * One is always chosen, so they are a set of pressed/unpressed buttons, each with a small
 * picture of the car screen it gives, the song's colours behind it as in the car.
 */
export default function AfterglowThemes() {
  const theme = useAfterglowThemeStore((s) => s.theme)
  const setTheme = useAfterglowThemeStore((s) => s.setTheme)

  return (
    <section className="ag-themes" aria-labelledby="ag-themes-title">
      <h2 id="ag-themes-title" className="section-head">
        Afterglow themes
      </h2>
      <p className="ag-themes-sub">
        What <b>Show Afterglow</b> puts on the car screen. The song’s colours and light move behind
        every one; the trip counts from when Ambiance opens on the car screen. The speed is your car’s
        own, or your phone’s GPS where the car does not share it (allow Location for Ambiance).
      </p>
      <div className="ag-theme-grid" role="group" aria-labelledby="ag-themes-title">
        {AFTERGLOW_THEMES.map((t) => {
          const on = t.id === theme
          return (
            <button
              key={t.id}
              type="button"
              className={`ag-theme pressable${on ? ' is-on' : ''}`}
              aria-pressed={on}
              onClick={() => {
                if (on) return
                haptics.tick()
                setTheme(t.id)
              }}
            >
              <ThemePicture id={t.id} />
              <span className="ag-theme-text">
                <span className="ag-theme-name">{t.name}</span>
                <span className="ag-theme-sub">{t.sub}</span>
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

/** A dial three quarters round, centre (cx, cy), filled to `frac`. */
function dial(cx, cy, r, frac) {
  const at = (f) => {
    const a = ((135 + 270 * f) * Math.PI) / 180
    return [cx + r * Math.cos(a), cy + r * Math.sin(a)]
  }
  const [x0, y0] = at(0)
  const [x1, y1] = at(frac)
  return `M${x0.toFixed(1)} ${y0.toFixed(1)}A${r} ${r} 0 ${270 * frac > 180 ? 1 : 0} 1 ${x1.toFixed(1)} ${y1.toFixed(1)}`
}

/** The lyrics as lines: dim, the sung line bright and part lit, dim. */
function Lines({ y, sung }) {
  return (
    <g>
      <rect x="45" y={y} width="70" height="5" rx="2.5" className="agp-dim" />
      <rect x="28" y={y + 12} width="104" height="9" rx="4.5" fill="#fff" fillOpacity="0.92" />
      <rect x="28" y={y + 12} width="46" height="9" rx="4.5" fill={`url(#${sung})`} />
      <rect x="40" y={y + 28} width="80" height="5" rx="2.5" className="agp-dim" />
    </g>
  )
}

/** A small picture of the car screen each theme gives. Decoration: the button carries the name. */
function ThemePicture({ id }) {
  // each picture's own gradient names: a reference resolves to the first match in the page
  const g = (n) => `agp-${id}-${n}`
  return (
    <svg className="ag-theme-pic" viewBox="0 0 160 90" aria-hidden="true" focusable="false">
      <defs>
        <radialGradient id={g('a')} cx="0.25" cy="0.3" r="0.7">
          <stop offset="0" stopColor="#e24b66" stopOpacity="0.75" />
          <stop offset="1" stopColor="#e24b66" stopOpacity="0" />
        </radialGradient>
        <radialGradient id={g('b')} cx="0.8" cy="0.8" r="0.7">
          <stop offset="0" stopColor="#6d5cff" stopOpacity="0.7" />
          <stop offset="1" stopColor="#6d5cff" stopOpacity="0" />
        </radialGradient>
        <linearGradient id={g('edge')} x1="0" y1="0" x2="1" y2="1">
          <stop offset="0" stopColor="#ff8aa0" />
          <stop offset="0.5" stopColor="#ffc46b" />
          <stop offset="1" stopColor="#8f7bff" />
        </linearGradient>
        <linearGradient id={g('sung')} x1="0" y1="0" x2="1" y2="0">
          <stop offset="0" stopColor="#ffb0be" />
          <stop offset="1" stopColor="#b9adff" />
        </linearGradient>
      </defs>
      <rect width="160" height="90" rx="9" fill="#0d0b14" />
      <rect width="160" height="90" rx="9" fill={`url(#${g('a')})`} />
      <rect width="160" height="90" rx="9" fill={`url(#${g('b')})`} />
      <rect x="0.75" y="0.75" width="158.5" height="88.5" rx="8.5" fill="none" stroke={`url(#${g('edge')})`} strokeWidth="1.5" />

      {id === 'music' && <Lines y={23} sung={g('sung')} />}

      {id === 'speed' && (
        <g>
          <path d={dial(80, 38, 23, 1)} className="agp-track" />
          <path d={dial(80, 38, 23, 0.42)} className="agp-fill" />
          <text x="80" y="44" className="agp-num" fontSize="19">62</text>
          <text x="80" y="53" className="agp-unit">KM/H</text>
          <text x="40" y="80" className="agp-mini">48</text>
          <text x="80" y="80" className="agp-mini">12.4</text>
          <text x="120" y="80" className="agp-mini">42</text>
        </g>
      )}

      {id === 'trip' && (
        <g>
          <line x1="80" y1="14" x2="80" y2="76" className="agp-rule" />
          <line x1="24" y1="45" x2="136" y2="45" className="agp-rule" />
          <text x="48" y="36" className="agp-num" fontSize="15">12.4</text>
          <text x="112" y="36" className="agp-num" fontSize="15">42</text>
          <text x="48" y="68" className="agp-num" fontSize="15">48</text>
          <text x="112" y="68" className="agp-num" fontSize="15">92</text>
        </g>
      )}

      {id === 'mix' && (
        <g>
          <Lines y={12} sung={g('sung')} />
          <rect x="54" y="62" width="52" height="16" rx="8" fill="#000" fillOpacity="0.5" stroke="#fff" strokeOpacity="0.22" />
          <text x="80" y="73.5" className="agp-chip">62 KM/H</text>
        </g>
      )}
    </svg>
  )
}
