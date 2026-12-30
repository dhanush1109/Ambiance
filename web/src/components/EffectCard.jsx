import Icon from './Icon'
import { useSheen } from '../hooks/useSheen'
import { colorsFor, gradientFor, motionFor } from '../data/effectGradients'
import './cards.css'

/**
 * One effect: its colours, moving roughly as it does, and its name in plain words. The picture is
 * parsed from the controller's own name for it, so it is an honest hint, not a simulation.
 */
export default function EffectCard({ effect, active = false, disabled = false, onPress }) {
  const { index, name, label } = effect
  const [sheen, fireSheen] = useSheen()

  return (
    <button
      type="button"
      className={`effectcard card card-interactive${active ? ' card-active' : ''}`}
      aria-pressed={active}
      disabled={disabled}
      onClick={() => {
        fireSheen()
        onPress?.(effect)
      }}
    >
      {sheen ? <span key={sheen} className="card-sheen" aria-hidden="true" /> : null}

      <span className="effectcard-art">
        {/* The strip is the window; the gradient is a wider child that slides
            behind it on transform (cards.css). --n spreads neighbouring cards
            across the loop, so a screenful does not move in step. */}
        <span
          className={`effectcard-strip motion-${motionFor(name)}`}
          aria-hidden="true"
          style={{ backgroundColor: colorsFor(name)[0], '--n': index % 7 }}
        >
          <span className="effectcard-paint" style={{ backgroundImage: gradientFor(name) }} />
        </span>
        {active ? (
          <span className="effectcard-check">
            <Icon name="check" size={14} />
          </span>
        ) : null}
      </span>

      <span className="effectcard-body">
        <span className="effectcard-name">{label ?? name}</span>
      </span>
    </button>
  )
}
