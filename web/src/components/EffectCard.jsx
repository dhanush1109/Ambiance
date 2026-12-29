import Icon from './Icon'
import { useSheen } from '../hooks/useSheen'
import { colorsFor, gradientFor, motionFor } from '../data/effectGradients'
import './cards.css'

/**
 * One firmware animation. The gradient is parsed from the mode's own name, so
 * "Red-Blue Chasing" previews red and blue — an honest hint, not a simulation.
 */
export default function EffectCard({ index, name, active = false, disabled = false, onPress }) {
  const motion = motionFor(name)
  const colors = colorsFor(name)
  const [sheen, fireSheen] = useSheen()

  return (
    <button
      type="button"
      className={`effectcard card card-interactive${active ? ' card-active' : ''}`}
      aria-pressed={active}
      disabled={disabled}
      onClick={() => {
        fireSheen()
        onPress?.({ index, name })
      }}
    >
      {sheen ? <span key={sheen} className="card-sheen" aria-hidden="true" /> : null}

      {/* The gradient, its badges, and a scrim that lets the strip meet the
          label row instead of colliding with it. */}
      <span className="effectcard-art">
        {/* The strip is the window; the gradient is a wider child that slides
            behind it on transform (cards.css). --n spreads neighbouring cards
            across the loop, so a screenful does not move in step. */}
        <span
          className={`effectcard-strip motion-${motion}`}
          aria-hidden="true"
          style={{ backgroundColor: colors[0], '--n': index % 7 }}
        >
          <span className="effectcard-paint" style={{ backgroundImage: gradientFor(name) }} />
        </span>
        {/* Plain translucent fill, not glass — this sits on content */}
        <span className="effectcard-index tnum" aria-hidden="true">
          {index}
        </span>
        {active ? (
          <span className="effectcard-check">
            <Icon name="check" size={14} />
          </span>
        ) : null}
      </span>

      <span className="effectcard-body">
        <span className="effectcard-name">{name}</span>
      </span>
    </button>
  )
}
