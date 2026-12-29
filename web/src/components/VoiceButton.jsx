import Icon from './Icon'
import { talk, voiceSupported } from '../services/voice'

/** The microphone, beside the link status on every screen: tap, speak, done (services/voice.js). */
export default function VoiceButton() {
  if (!voiceSupported()) return null
  return (
    <button type="button" className="app-settings pressable" aria-label="Tell the lights" onClick={talk}>
      <Icon name="mic" size={20} />
    </button>
  )
}
