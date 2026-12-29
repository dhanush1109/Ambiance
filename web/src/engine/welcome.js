import { controller } from '../services/controller'
import { autoCeiling } from '../services/smart'
import { useLightStore } from '../state/lightStore'
import { mixHex } from './color'

/**
 * A short fade-up when the car wakes: start warm and dim, arrive at whatever
 * the driver was last using. Steps are 300ms apart, comfortably inside the
 * command queue's 40ms floor.
 *
 * Only the lights see it: the store keeps the look it fades to, so a fade cut short leaves nothing
 * half-lit behind, neither on the screen nor in what is saved. After dark it stops at the night limit.
 */

const STEPS = 8
const STEP_MS = 300
const START_HEX = '#3a241a'

const BARE = { manual: false, show: false }

/** @param {{onLost?: () => void}} [opts] onLost: the link dropped before the fade was over */
export function runWelcome({ onLost } = {}) {
  let cancelled = false
  let timer = null

  const target = useLightStore.getState().zones
  const most = autoCeiling()
  const t1 = { ...target[1], brightness: Math.min(target[1].brightness, most[1]) }
  const t2 = { ...target[2], brightness: Math.min(target[2].brightness, most[2]) }

  const done = (async () => {
    controller.setPower(true, { manual: false })
    controller.setBrightness(1, 1, BARE)
    controller.setBrightness(2, 1, BARE)

    for (let i = 1; i <= STEPS; i += 1) {
      if (cancelled) return
      await new Promise((r) => {
        timer = setTimeout(r, STEP_MS)
      })
      if (cancelled) return

      const t = i / STEPS
      controller.setColor(1, mixHex(START_HEX, t1.hex, t), BARE)
      controller.setColor(2, mixHex(START_HEX, t2.hex, t), BARE)
      controller.setBrightness(1, Math.round(1 + (t1.brightness - 1) * t), BARE)
      controller.setBrightness(2, Math.round(1 + (t2.brightness - 1) * t), BARE)
    }
  })()

  return {
    done,
    stop(reason) {
      const early = timer !== null && !cancelled && reason !== 'finished'
      cancelled = true
      if (timer) clearTimeout(timer)
      timer = null
      // Cut short by a tab change or a touch on one zone: the rest of the look still arrives
      if (!early) return
      if (reason === 'disconnected') onLost?.()
      else controller.replay({ auto: true })
    },
  }
}
