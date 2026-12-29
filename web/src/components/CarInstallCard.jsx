import { useCallback, useEffect, useState } from 'react'
import Card from './Card'
import Icon from './Icon'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import { carInstallState, carInstallSupported, installForCar } from '../services/carInstall'

/**
 * Settings, on the Android phone: whether Ambiance shows in the car, and one button that makes
 * it so (services/carInstall.js): it installs Ambiance over itself.
 */
export default function CarInstallCard() {
  const showToast = useUiStore((s) => s.showToast)
  const supported = carInstallSupported()
  const [state, setState] = useState(null) // null: not known yet
  const [busy, setBusy] = useState(false)

  const go = useCallback(async () => {
    setBusy(true)
    try {
      await installForCar()
    } catch (err) {
      showToast(err?.message || 'The phone’s installer did not open', 'error')
    } finally {
      setBusy(false)
    }
  }, [showToast])

  useEffect(() => {
    if (!supported) return undefined
    let live = true
    const look = async () => {
      if (document.visibilityState !== 'visible') return
      const s = await carInstallState()
      if (live) setState(s)
    }
    look()
    document.addEventListener('visibilitychange', look)
    return () => {
      live = false
      document.removeEventListener('visibilitychange', look)
    }
  }, [supported])

  if (!supported || !state) return null

  return (
    <section className="section">
      <h2 className="section-head">Android Auto</h2>
      <Card className="carinstall">
        <div className="pinned-head">
          <Icon name={state.ready ? 'check' : 'car'} size={22} className="pinned-icon" />
          <h3 className="pinned-name">{state.ready ? 'Ambiance shows in your car' : 'Your car hides Ambiance'}</h3>
        </div>
        <p className="pinned-note">
          {state.ready
            ? 'Connect this phone to the car and open Ambiance from its app list. If you install a new version from a file, come back here.'
            : state.failed
              ? 'This phone did not keep the change. It needs your PC once: connect the phone and run tools\\install-for-car.ps1.'
              : 'Android Auto only shows apps installed the way the Play Store does it. This installs Ambiance over itself that way. Your looks and settings stay. If Android asks to allow installs from Ambiance, allow it and tap the button again.'}
        </p>
        {!state.ready && (
          <div className="pinned-actions">
            <button
              type="button"
              className="btn btn-primary"
              disabled={busy}
              onClick={() => {
                haptics.tap()
                go()
              }}
            >
              {state.failed ? 'Try again' : 'Show Ambiance in the car'}
            </button>
          </div>
        )}
      </Card>
    </section>
  )
}
