import Card from './Card'
import Icon from './Icon'
import { Languages } from './VoiceSheet'
import { useSettingsStore } from '../state/settingsStore'
import { usePhrasesStore } from '../state/phrasesStore'
import { talk, useVoiceStore, voiceSupported } from '../services/voice'
import { haptics } from '../services/haptics'
import { isCarShell } from '../services/carShell'
import './VoiceSheet.css'

const CHOICES = [
  ['both', 'Both'],
  ['en-IN', 'English'],
  ['hi-IN', 'हिन्दी'],
]

/** Settings: telling the lights by voice. */
export default function VoiceCard() {
  const lang = useSettingsStore((s) => s.voiceLanguage)
  const set = useSettingsStore((s) => s.set)
  const can = useVoiceStore((s) => s.can)
  const taught = usePhrasesStore((s) => Object.keys(s.taught).length)
  const forget = usePhrasesStore((s) => s.forget)
  if (!voiceSupported()) return null
  return (
    <Card className="carinstall voicecard">
      <div className="pinned-head">
        <Icon name="mic" size={22} className="pinned-icon" />
        <h3 className="pinned-name">Tell the lights</h3>
      </div>
      <p className="pinned-note">
        Tap the microphone, on the phone or on the car screen, and say what you want in your own words. It is understood
        on your phone, without internet. Ambiance listens only after a tap, and keeps no sound.
      </p>
      <div className="zonechips" role="radiogroup" aria-label="Language you speak">
        {CHOICES.map(([id, name]) => (
          <button
            key={id}
            type="button"
            role="radio"
            aria-checked={lang === id}
            className={`chip${lang === id ? ' is-active' : ''}`}
            onClick={() => {
              if (lang !== id) haptics.tick()
              set('voiceLanguage', id)
            }}
          >
            {name}
          </button>
        ))}
      </div>
      {can && !can.here ? (
        <p className="pinned-note">This phone cannot listen without internet, so here you can only type.</p>
      ) : null}
      {!isCarShell() ? <Languages can={can} /> : null}
      <div className="pinned-actions">
        <button type="button" className="btn" onClick={talk}>Try it</button>
        {taught ? (
          <button type="button" className="btn" onClick={() => { haptics.tap(); forget() }}>
            Forget my {taught === 1 ? 'phrase' : `${taught} phrases`}
          </button>
        ) : null}
      </div>
    </Card>
  )
}
