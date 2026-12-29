import { useEffect, useRef, useState } from 'react'
import Sheet from './Sheet'
import Icon from './Icon'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import { shareText } from '../services/share'
import { isCarShell } from '../services/carShell'
import { checkLights, STEP_COUNT } from '../services/lightsCheck'
import './LightsCheck.css'

const RESULT = {
  ok: ['check', 'Your lights do everything', 'The way that worked is remembered, for the phone, the car screen and Music Sync.'],
  partly: ['info', 'They obey, but not in everything', 'Share the report, so it can be put right.'],
  dark: ['alert', 'The lights do not obey', 'Every way of sending was tried. Close Cardi Magic on all phones, switch the car off and on, and test again. If it stays like this, share the report.'],
  unlinked: ['bluetooth', 'The lights did not answer', 'Switch the car on, sit in it with this phone, and close Ambiance and Cardi Magic on other phones. Then test again.'],
}

/** Test my lights (services/lightsCheck.js), in a sheet opened from Settings or the Music Sync card. */
export default function LightsCheck() {
  const open = useUiStore((s) => s.lightsCheck)
  const close = () => useUiStore.getState().setLightsCheck(false)
  const showToast = useUiStore((s) => s.showToast)
  const [now, setNow] = useState(null) // the question
  const [end, setEnd] = useState(null) // the result
  const answer = useRef(null)
  const inCar = isCarShell()

  const reply = (value) => {
    haptics.tap()
    const r = answer.current
    answer.current = null
    r?.(value)
  }

  const run = async () => {
    haptics.tap()
    setEnd(null)
    const result = await checkLights((q) => {
      setNow(q)
      if (q.working) return undefined
      return new Promise((resolve) => {
        answer.current = resolve
      })
    })
    setNow(null)
    if (result.result === 'stopped') return
    setEnd(result)
    if (result.result === 'ok') haptics.success()
    else haptics.error()
  }

  // closed in the middle: the test ends and your look comes back
  useEffect(() => {
    if (open) return
    answer.current?.(null)
    answer.current = null
    setNow(null)
    setEnd(null)
  }, [open])

  const [icon, title, text] = end ? RESULT[end.result] : []

  let body
  let footer = null
  if (inCar) {
    body = <p className="sheet-text">Do this on your phone, when parked: Settings, then Test my lights.</p>
  } else if (end) {
    body = (
      <div className="lightscheck-end" role="status">
        <Icon name={icon} size={28} className={`lightscheck-icon is-${end.result}`} />
        <h3 className="lightscheck-title">{title}</h3>
        <p className="sheet-text">{text}</p>
      </div>
    )
    footer = (
      <>
        <button type="button" className="btn" onClick={() => shareText(end.report).catch((err) => showToast(err?.message || 'Could not share', 'error'))}>
          Share the report
        </button>
        <button type="button" className="btn btn-primary" onClick={end.result === 'ok' ? close : run}>
          {end.result === 'ok' ? 'Done' : 'Test again'}
        </button>
      </>
    )
  } else if (now) {
    body = (
      <div className="lightscheck-ask" aria-live="polite">
        <p className="caps-label">{now.step ? `Step ${now.step} of ${STEP_COUNT}` : 'One moment'}</p>
        <h3 key={now.ask} className="lightscheck-title tick-swap">{now.ask}</h3>
      </div>
    )
    if (now.step) {
      footer = (
        <>
          <button type="button" className="btn lightscheck-answer" disabled={now.working} onClick={() => reply(false)}>No</button>
          <button type="button" className="btn btn-primary lightscheck-answer" disabled={now.working} onClick={() => reply(true)}>Yes</button>
        </>
      )
    }
  } else {
    body = (
      <p className="sheet-text">
        Sit in the parked car with it switched on. The lights will do a few plain things, and after each one you say
        whether you saw it. If they do not obey, Ambiance tries another way of talking to them and remembers what works.
        It takes about a minute, and your look comes back at the end.
      </p>
    )
    footer = (
      <button type="button" className="btn btn-primary" onClick={run}>Start</button>
    )
  }

  return (
    <Sheet open={open} title="Test my lights" onClose={close} footer={footer}>
      {body}
    </Sheet>
  )
}
