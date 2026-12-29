import Card from './Card'
import Icon from './Icon'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import { canCheckLights } from '../services/lightsCheck'

/** Settings: the way into Test my lights (LightsCheck.jsx). */
export default function LightsCheckCard() {
  const open = useUiStore((s) => s.setLightsCheck)
  if (!canCheckLights()) return null
  return (
    <Card className="carinstall">
      <div className="pinned-head">
        <Icon name="sun" size={22} className="pinned-icon" />
        <h3 className="pinned-name">Test my lights</h3>
      </div>
      <p className="pinned-note">
        The controller never says whether it obeyed, so Ambiance shows you a few things and asks what you saw. If the
        cabin does not follow, this finds the way that works.
      </p>
      <div className="pinned-actions">
        <button
          type="button"
          className="btn"
          onClick={() => {
            haptics.tap()
            open(true)
          }}
        >
          Test my lights
        </button>
      </div>
    </Card>
  )
}
