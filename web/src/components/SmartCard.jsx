import { useState } from 'react'
import Card from './Card'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'
import { forgetHabits, openNeverSleeping, smartSupported } from '../services/smart'
import { haptics } from '../services/haptics'
import { isCarShell } from '../services/carShell'

const SWITCHES = [
  {
    key: 'startByItself',
    label: 'Lights start by themselves',
    hint: 'When this phone connects to Android Auto, the cabin fades up in your look, with Ambiance closed. If Music Sync is on, the first song takes over.',
  },
  {
    key: 'nightDim',
    label: 'Lower after dark',
    hint: 'What Ambiance lights by itself, and Music Sync, stays gentle on your eyes at night. If you set the brightness yourself after dark, that becomes the limit.',
  },
  {
    key: 'signs',
    label: 'Glow at your feet',
    hint: 'A soft light there while Ambiance listens to you, and while your phone rings or you are on a call in the car. Then your light is back.',
  },
  {
    key: 'specialDays',
    label: 'Festive light on special days',
    hint: 'On Diwali, Holi and the like, and on your own days, the cabin greets you in that day’s light. Your own light is back the day after. You choose the days on your phone.',
  },
  {
    key: 'learn',
    label: 'Learn what I like',
    hint: 'Quick moods shows the looks you really use, and now and then Ambiance asks whether to start with one. Kept on this phone only.',
  },
]

/** Settings: what the lights do by themselves. */
export default function SmartCard() {
  const settings = useSettingsStore()
  const showToast = useUiStore((s) => s.showToast)
  const [forgotten, setForgotten] = useState(false)
  if (!smartSupported()) return null
  return (
    <section className="section">
      <h2 className="section-head">Smart</h2>
      <Card>
        {SWITCHES.map((m, i) => (
          <div key={m.key} className={`row${i ? ' row-divided' : ''}`}>
            <label className="row-label" htmlFor={`smart-${m.key}`}>
              <span className="row-title">{m.label}</span>
              <span className="row-hint">{m.hint}</span>
            </label>
            <button
              id={`smart-${m.key}`}
              type="button"
              role="switch"
              aria-checked={!!settings[m.key]}
              className={`switch${settings[m.key] ? ' is-on' : ''}`}
              onClick={() => {
                settings.toggle(m.key)
                haptics.tick()
              }}
            >
              <span className="switch-knob" />
            </button>
          </div>
        ))}
        {!isCarShell() ? (
          <div className="row row-divided">
            <span className="row-label">
              <span className="row-title">Keep Ambiance awake</span>
              <span className="row-hint">
                Samsung puts apps to sleep that you rarely open. Add Ambiance to Never sleeping apps, so the lights can go
                on starting by themselves.
              </span>
            </span>
            <button type="button" className="btn" onClick={() => { haptics.tap(); openNeverSleeping().catch(() => showToast('Look for Never sleeping apps under Battery in your phone’s settings', 'info')) }}>
              Open
            </button>
          </div>
        ) : null}
        {!isCarShell() ? (
          <div className="row row-divided">
            <span className="row-label">
              <span className="row-title">Forget what you learned</span>
              <span className="row-hint">Your habits, and the colours and sound of songs you have played.</span>
            </span>
            <button
              type="button"
              className="btn"
              disabled={forgotten}
              onClick={() => {
                haptics.tap()
                forgetHabits().then(() => { setForgotten(true); showToast('Forgotten', 'ok') }, () => {})
              }}
            >
              {forgotten ? 'Forgotten' : 'Forget'}
            </button>
          </div>
        ) : null}
      </Card>
    </section>
  )
}
