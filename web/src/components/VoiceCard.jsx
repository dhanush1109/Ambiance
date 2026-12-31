import Card from './Card'
import Icon from './Icon'
import { Languages } from './VoiceSheet'
import { useSettingsStore } from '../state/settingsStore'
import { usePhrasesStore } from '../state/phrasesStore'
import { allowMicrophone, canHear, talk, useVoiceStore } from '../services/voice'
import { useUiStore } from '../state/uiStore'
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
  const hears = canHear()
  const carListens = useSettingsStore((s) => !!s.carListens)
  const showToast = useUiStore((s) => s.showToast)
  return (
    <Card className="carinstall voicecard">
      <div className="pinned-head">
        <Icon name="mic" size={22} className="pinned-icon" />
        <h3 className="pinned-name">Tell the lights</h3>
      </div>
      <p className="pinned-note">
        {hears
          ? 'Tap the microphone, on the phone or on the car screen, and say what you want in your own words. It is understood on your phone, without internet. Ambiance listens only after a tap, or when it opens in the car if you switch that on below. It keeps no sound.'
          : 'Say what you want in your own words, in English or Hindi. Tap the box, then the microphone on your phone’s keyboard, and speak. You can type too.'}
      </p>
      {hears ? <div className="zonechips" role="radiogroup" aria-label="Language you speak">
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
      </div> : null}
      {can && !can.here ? (
        <p className="pinned-note">This phone cannot listen without internet, so here you can only type.</p>
      ) : null}
      {!isCarShell() ? <Languages can={can} /> : null}
      {hears ? (
        <div className="row row-divided">
          <label className="row-label" htmlFor="car-listens">
            <span className="row-title">Listen when it opens in the car</span>
            <span className="row-hint">
              Open Ambiance on the car screen and say what you want when Listening appears, with no second tap. Your
              song waits a few seconds each time.
            </span>
          </label>
          <button
            id="car-listens"
            type="button"
            role="switch"
            aria-checked={carListens}
            className={`switch${carListens ? ' is-on' : ''}`}
            onClick={async () => {
              haptics.tick()
              set('carListens', !carListens)
              if (!carListens && !(await allowMicrophone().catch(() => true))) {
                showToast('Allow Microphone for Ambiance in your phone’s settings, or it cannot listen in the car', 'error')
              }
            }}
          >
            <span className="switch-knob" />
          </button>
        </div>
      ) : null}
      <div className="pinned-actions">
        <button type="button" className="btn" onClick={() => talk()}>Try it</button>
        {taught ? (
          <button type="button" className="btn" onClick={() => { haptics.tap(); forget() }}>
            Forget my {taught === 1 ? 'phrase' : `${taught} phrases`}
          </button>
        ) : null}
      </div>
    </Card>
  )
}
