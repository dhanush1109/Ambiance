import { useCallback, useEffect, useRef, useState } from 'react'
import { useConnectionStore } from '../state/connectionStore'

/** How long a selection pulse holds its dip. The fade either side is the stylesheet's. */
export const PULSE_MS = 90

/** How long the connect sweep runs. Matches --dur-sheen; a floor, as CarHero's DRAW_MS is. */
export const SWEEP_MS = 700

/**
 * The two things on the car that are events, not states.
 *
 * Both used to hang off a state in the stylesheet, and a state keeps saying
 * its piece: the selection pulse ran whenever .is-selected was applied again
 * (every return to the Home tab) and never when a piece of an already-selected
 * zone was tapped, and the "just connected" sweep stayed in the page for the
 * rest of the session, sweeping again each time Home came back. Here each is
 * raised by what actually happened, and is taken away by a timer.
 *
 * @param {object} p
 * @param {number} p.selectedZone
 * @param {boolean} p.drawn  the car has finished drawing itself this launch
 */
export function useHeroMoments({ selectedZone, drawn }) {
  /* ---- the pulse: a zone was chosen, or one of its pieces tapped ---- */

  const [pulse, setPulse] = useState(0) // 0 = none, else the zone id
  const pulseTimer = useRef(null)

  const ping = useCallback((zone) => {
    clearTimeout(pulseTimer.current)
    setPulse(zone)
    pulseTimer.current = setTimeout(() => setPulse(0), PULSE_MS)
  }, [])

  // Compared with the last zone rather than "skip the first run": StrictMode
  // runs effects twice on mount, and a first-run flag would pulse then.
  const lastZone = useRef(selectedZone)
  useEffect(() => {
    if (lastZone.current === selectedZone) return
    lastZone.current = selectedZone
    ping(selectedZone)
  }, [selectedZone, ping])

  useEffect(() => () => clearTimeout(pulseTimer.current), [])

  /* ---- the sweep: the link came up ---- */

  const status = useConnectionStore((s) => s.status)
  const lastStatus = useRef(status)
  // Connected, but the car is still behind the launch or still drawing itself.
  // The sweep waits its turn, so a launch reads: draw, lights, then "linked".
  const [waiting, setWaiting] = useState(false)
  const [sweeping, setSweeping] = useState(false)

  useEffect(() => {
    if (status === 'connected' && lastStatus.current !== 'connected') setWaiting(true)
    // Lost before it could play: there is nothing left to announce
    if (status !== 'connected') setWaiting(false)
    lastStatus.current = status
  }, [status])

  useEffect(() => {
    if (!waiting || !drawn) return
    setWaiting(false)
    setSweeping(true)
  }, [waiting, drawn])

  useEffect(() => {
    if (!sweeping) return undefined
    const timer = setTimeout(() => setSweeping(false), SWEEP_MS)
    return () => clearTimeout(timer)
  }, [sweeping])

  const endSweep = useCallback(() => setSweeping(false), [])

  return { pulse, ping, sweeping, endSweep }
}
