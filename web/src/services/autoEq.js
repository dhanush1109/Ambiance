import { create } from 'zustand'
import { registerPlugin } from '@capacitor/core'
import { carCall, carJson, isCarShell, onCarEvent } from './carShell'
import { isIOS, isNative } from './platform'

/**
 * AutoEQ: the app that shapes the car's sound for each song (its own project; android/.../sound/AutoEq.kt).
 *
 * Ambiance has nothing to do with the sound. It has AutoEQ's switch, on the phone and on the car's
 * screen, where Android Auto does not show AutoEQ itself. Where AutoEQ is not installed, `here` is
 * false and nothing of this shows.
 */
export const useAutoEqStore = create(() => ({
  here: false,
  on: false,
  /** AutoEQ has the player's stream. Not that anyone hears it: what is shown is `status`, its own words. */
  works: false,
  status: '',
  sound: '',
  /** What the switch was just set to, until AutoEQ answers; null otherwise */
  turning: null,
}))

/** AutoEQ says when it is so, within two seconds; it may have to be started first. */
const ANSWER_MS = 6000

let taps = 0

/** On the car's screen there is no Capacitor: the same questions go to car/CarWebHost.java. */
const onTheCar = {
  state: async () => carJson('autoEqState', null),
  turn: ({ on }) =>
    new Promise((resolve) => {
      const tap = ++taps
      const off = onCarEvent('autoEqTurned', (answer) => {
        if (answer?.id !== tap) return // the late answer to an earlier one
        off()
        resolve(answer.now)
      })
      carCall('autoEqTurn', on, tap)
    }),
  addListener: (_event, cb) => onCarEvent('autoEq', cb),
}

let plugin = null
const native = () => (isCarShell() ? onTheCar : (plugin ??= registerPlugin('AutoEq')))

const possible = () => isCarShell() || (isNative() && !isIOS())

function hear(s) {
  if (!s) return
  useAutoEqStore.setState({
    here: !!s.here,
    on: !!s.on,
    works: !!s.works,
    status: String(s.status ?? ''),
    sound: String(s.sound ?? ''),
  })
}

async function look() {
  try {
    hear(await native().state())
  } catch {
    /* an older app around this page: there is no AutoEQ to show */
  }
}

/** At the start, and whenever the page comes back to the front: AutoEQ may have been installed since. */
export function initAutoEq() {
  if (!possible()) return
  native().addListener('changed', hear)
  look()
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') look()
  })
}

/** Turn it on or off. Rejects when AutoEQ does not answer; the switch then shows how it really stands. */
export async function turnAutoEq(on) {
  if (useAutoEqStore.getState().turning !== null) return
  useAutoEqStore.setState({ turning: on })
  let late
  try {
    const answer = await Promise.race([
      native().turn({ on }).catch(() => null),
      new Promise((resolve) => {
        late = setTimeout(resolve, ANSWER_MS, null)
      }),
    ])
    if (!answer) {
      // never "look at your phone" to someone who may be driving
      throw new Error(isCarShell() ? 'AutoEQ did not answer. When parked, open it once on your phone.' : 'AutoEQ did not answer. Open the AutoEQ app once, then try again.')
    }
    hear(answer)
    if (!!answer.on !== on) throw new Error('AutoEQ did not switch. Try once more.')
  } finally {
    clearTimeout(late)
    useAutoEqStore.setState({ turning: null })
  }
}
