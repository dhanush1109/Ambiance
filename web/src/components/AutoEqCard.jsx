import Card from './Card'
import { useUiStore } from '../state/uiStore'
import { turnAutoEq, useAutoEqStore } from '../services/autoEq'
import { haptics } from '../services/haptics'

/**
 * Settings: the switch of AutoEQ, the app that shapes the car's sound (services/autoEq.js), and what
 * AutoEQ says of itself, in its own words. Not there at all where AutoEQ is not installed.
 */
export default function AutoEqCard() {
  const { here, on, status, sound, turning } = useAutoEqStore()
  const showToast = useUiStore((s) => s.showToast)
  if (!here) return null

  const busy = turning !== null
  const shown = turning ?? on // the switch answers the finger; AutoEQ follows in a moment

  return (
    <section className="section">
      <h2 className="section-head">Sound</h2>
      <Card>
        <div className="row">
          <label className="row-label" htmlFor="autoeq">
            {/* The song's sound stands beside the name, not in the line below: that line then fits in one
                row, and the card does not grow and shrink from song to song */}
            <span className="row-title">
              <span id="autoeq-name">AutoEQ</span>
              {sound ? (
                <span key={sound} id="autoeq-sound" className="autoeq-sound tick-swap">{sound}</span>
              ) : null}
            </span>
            <span className="row-hint" id="autoeq-what">Tunes the sound to each song and holds back heavy bass.</span>
            {/* There while it is off too, for the same reason. No live region: a screen reader would read
                it out at every song. It describes the switch instead. */}
            <span className="row-hint autoeq-now" id="autoeq-now">{status}</span>
          </label>
          <button
            id="autoeq"
            type="button"
            role="switch"
            aria-checked={shown}
            aria-busy={busy || undefined}
            aria-labelledby="autoeq-name"
            aria-describedby="autoeq-sound autoeq-what autoeq-now"
            className={`switch${shown ? ' is-on' : ''}${busy ? ' is-busy' : ''}`}
            onClick={() => {
              haptics.tick()
              turnAutoEq(!shown).catch((err) => showToast(err.message, 'error'))
            }}
          >
            <span className="switch-knob" />
          </button>
        </div>
      </Card>
    </section>
  )
}
