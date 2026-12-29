import Card from './Card'
import Icon from './Icon'
import './ListenCard.css'

/** The controller's own microphone, above the patterns that use it (EffectsScreen, Music Rhythm). */
export default function ListenCard({ active, disabled, onPress }) {
  return (
    <Card className="listen" active={active}>
      <Icon name="mic" size={24} className="listen-icon" />
      <div className="listen-body">
        <h2 className="listen-title">Let the lights listen</h2>
        <p className="listen-text">
          They move with any sound in the cabin: the radio, a USB stick, a clap. The microphone is in the controller. It
          hears sound, not words.
        </p>
      </div>
      <button type="button" className="btn" aria-pressed={active} disabled={disabled} onClick={onPress}>
        {active ? 'Listening' : 'Listen'}
      </button>
    </Card>
  )
}
