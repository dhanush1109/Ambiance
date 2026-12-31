import { useEffect, useRef, useState } from 'react'
import Sheet from './Sheet'
import Icon from './Icon'
import { answerTeach, canHear, fetchLanguage, openVoice, pick, stopTalking, talk, type, useVoiceStore } from '../services/voice'
import { useUiStore } from '../state/uiStore'
import { isCarShell } from '../services/carShell'
import { haptics } from '../services/haptics'
import { arrive, motionAllowed } from '../services/motion'
import './VoiceSheet.css'

/** How long the "Remember a phrase" question takes to leave. Matches --dur-fast in the stylesheet. */
const TEACH_EXIT_MS = 140

const EXAMPLES = ['Make it blue', 'Aage laal, peeche neela', 'Thoda kam karo', 'Something romantic', 'Sunset by the sea', 'Follow the music', 'Not green', 'Go back']

const TROUBLE = {
  permission: ['Ambiance may not use the microphone', 'Allow Microphone for Ambiance in your phone’s settings.'],
  microphone: ['The microphone is busy', 'Another app or a call has it. Try again in a moment.'],
  nothing: ['I didn’t hear anything', 'Tap the microphone and speak within a few seconds.'],
  language: ['This phone needs its offline speech', 'Get it once, on Wi-Fi, and it works without internet from then on.'],
  unsupported: ['This phone cannot listen without internet', 'You can still type what you want.'],
  failed: ['That did not work', 'Tap the microphone and try again.'],
}

/** What is said to the lights, and what they made of it. */
export default function VoiceSheet() {
  const { open, phase, level, text, reply, failed, choices, why, can, teach } = useVoiceStore()
  const inCar = isCarShell()
  // The microphone has the floor: nothing to type or choose yet
  const listening = phase === 'listening' || phase === 'thinking'
  const sorry = phase === 'done' && failed
  const hears = canHear()

  return (
    <>
      <Sheet open={open} title="Tell the lights" onClose={stopTalking}>
        <div className={`voice is-${phase}${sorry ? ' is-sorry' : ''}`} aria-live="polite">
          {hears || listening || phase === 'done' ? <button
            type="button"
            className="voice-mic"
            style={{ '--level': level }}
            aria-label={phase === 'listening' ? 'Stop listening' : 'Speak'}
            onClick={() => talk()}
          >
            {/* A check only for what was done */}
            <Icon name={sorry ? 'alert' : phase === 'done' ? 'check' : 'mic'} size={30} />
          </button> : null}

          <p key={headline(phase, reply, why)} className="voice-head tick-swap">{headline(phase, reply, why)}</p>
          {!hears && phase === 'ready' ? (
            <p className="voice-note">Tap the box, then the microphone on your phone’s keyboard.</p>
          ) : null}
          {/* The line is there from the start, empty, and the row to type in keeps
              its place: the sheet stands on the bottom of the screen, so each of
              them coming or going moved the microphone and the answer. */}
          {text || listening ? <p className="voice-text">{text ? `“${text}”` : '\u00a0'}</p> : null}

          {phase === 'trouble' ? <p className="voice-note">{TROUBLE[why]?.[1] ?? TROUBLE.failed[1]}</p> : null}
          {phase === 'trouble' && why === 'language' && !inCar ? <Languages can={can} /> : null}

          {phase === 'unsure' && choices.length ? (
            <div className="voice-choices">
              {choices.map((c) => (
                <button key={c.say} type="button" className="chip" onClick={() => { haptics.tap(); pick(c) }}>{c.say}</button>
              ))}
            </div>
          ) : null}

          {(phase === 'help' || phase === 'ready' || (phase === 'unsure' && !choices.length)) && !inCar ? (
            <div className="voice-choices">
              {EXAMPLES.map((e) => (
                <button key={e} type="button" className="chip" onClick={() => { haptics.tap(); type(e) }}>{e}</button>
              ))}
            </div>
          ) : null}

          {inCar ? null : <TypeIt />}
        </div>
      </Sheet>
      <Teach teach={teach} />
    </>
  )
}

function headline(phase, reply, why) {
  switch (phase) {
    case 'listening': return 'Listening…'
    case 'thinking': return 'One moment…'
    case 'done': return reply
    case 'unsure': return reply || 'I’m not sure what you mean'
    case 'trouble': return (TROUBLE[why] ?? TROUBLE.failed)[0]
    case 'help': return 'Say it your way, in English or Hindi'
    default: return canHear() ? 'Tap and speak, or type' : 'Say it, or type it'
  }
}

function TypeIt() {
  const [value, setValue] = useState('')
  return (
    <form
      className="voice-type"
      onSubmit={(e) => {
        e.preventDefault()
        type(value)
        setValue('')
      }}
    >
      <input
        className="voice-input"
        value={value}
        onChange={(e) => setValue(e.target.value)}
        placeholder={canHear() ? 'or type it here' : 'Make it blue'}
        aria-label="Type what the lights should do"
        enterKeyHint="go"
        autoComplete="off"
      />
      <button type="submit" className="btn" disabled={!value.trim()}>Go</button>
    </form>
  )
}

const NAME = { 'en-IN': 'English (India)', 'hi-IN': 'Hindi' }

/** The languages this phone could hear offline, and does not yet. */
export function Languages({ can }) {
  const showToast = useUiStore((s) => s.showToast)
  const [busy, setBusy] = useState(null)
  const missing = (can?.possible ?? []).filter((l) => NAME[l] && !can.ready.includes(l))
  if (!missing.length) return null
  return (
    <div className="voice-choices">
      {missing.map((l) => (
        <button
          key={l}
          type="button"
          className="btn"
          disabled={busy === l}
          onClick={async () => {
            haptics.tap()
            setBusy(l)
            try {
              await fetchLanguage(l)
              showToast(`${NAME[l]} works offline once it has arrived`, 'ok')
            } catch (err) {
              showToast(err?.message || 'It could not be fetched', 'error')
            } finally {
              setBusy(null)
            }
          }}
        >
          {busy === l ? 'Getting it…' : `Get ${NAME[l]} (about 60 MB)`}
        </button>
      ))}
    </div>
  )
}

/** "When you say X, show this look?", after a miss that was put right by hand. */
function Teach({ teach }) {
  const last = useRef(teach)
  if (teach) last.current = teach
  // it leaves by itself: a question nobody answered is a no
  useEffect(() => {
    if (!teach) return undefined
    const t = setTimeout(() => answerTeach(false), 9000)
    return () => clearTimeout(t)
  }, [teach])

  // Held for its exit, the way a toast is (Toast.jsx)
  const [shown, setShown] = useState(!!teach)
  useEffect(() => {
    if (teach) {
      setShown(true)
      return undefined
    }
    const t = setTimeout(() => setShown(false), motionAllowed() ? TEACH_EXIT_MS : 0)
    return () => clearTimeout(t)
  }, [teach])

  if (!teach && !shown) return null
  return (
    <div
      ref={arrive}
      className={`voice-teach glass-dock${teach ? '' : ' is-leaving'}`}
      // on its way out it is a picture of a question, not one
      {...(teach ? { role: 'dialog' } : { 'aria-hidden': 'true' })}
      aria-label="Remember a phrase"
    >
      <p>Show this look when you say “{last.current.text}”?</p>
      <div className="voice-teach-row">
        <button type="button" className="btn" onClick={() => { haptics.tap(); answerTeach(false) }}>No</button>
        <button type="button" className="btn btn-primary" onClick={() => { haptics.tap(); answerTeach(true) }}>Remember</button>
      </div>
    </div>
  )
}

export { openVoice }
