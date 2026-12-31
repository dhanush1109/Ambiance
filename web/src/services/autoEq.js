import { create } from 'zustand'
import { registerPlugin } from '@capacitor/core'
import { carCall, carJson, isCarShell, onCarEvent } from './carShell'
import { isIOS, isNative } from './platform'

/**
 * The car's sound: one that suits each song, and heavy bass held back. The app does it (android/.../sound/CarSound.kt);
 * the page has its switch and one line about it.
 *
 * It is called after AutoEQ, an app of its own that used to do this alone. Where that one is still
 * installed and switched on, it has the sound, and the same switch turns it off (sound/SoundCard.kt).
 * Where nobody has a sound to switch, `here` is false and nothing of this shows.
 */
export const useAutoEqStore = create(() => ({
  here: false,
  on: false,
  /** The player's sound is being shaped. Not that anyone hears it: what is shown is `status`, the app's own words. */
  works: false,
  status: '',
  sound: '',
  /** What the switch was just set to, until the app answers; null otherwise */
  turning: null,
}))

/** The app says when it is so: Ambiance at once, AutoEQ within two seconds; it may have to be started first. */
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
    /* an older app around this page: there is no sound to switch */
  }
}

/** At the start, and whenever the page comes back to the front: much may have happened since. */
export function initAutoEq() {
  if (!possible()) return
  native().addListener('changed', hear)
  look()
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') look()
  })
}

/**
 * Turn it on or off. Rejects when nobody answers; the switch then shows how it really stands. Ambiance
 * itself always answers: only AutoEQ, told to switch off, may not. So the words are about that app.
 */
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
