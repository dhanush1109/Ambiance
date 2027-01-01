import { controller } from './controller'
import { getTransport } from './transport'
import { CHOSEN_KEY, recall } from './chosenLook'
import { carJson, onCarEvent } from './carShell'
import { onSaved } from './savedElsewhere'
import { ambient } from '../engine/ambientEngine'
import { useConnectionStore } from '../state/connectionStore'
import { useLightStore } from '../state/lightStore'
import { useSettingsStore } from '../state/settingsStore'

/**
 * What the cabin gets when a link opens.
 *
 * Usually nothing: the lights already show the driver's look, and painting it again would only make
 * them jump. They are painted for a look chosen while there was no link, after Music Sync, and at
 * the start of a drive, when the first screen to ask fades them up. Lights that were switched off
 * stay off, and an effect that was running comes back as itself.
 */

let repaint = false

/** Music Sync has just been turned off here: the lights go back to the driver's look when they are ours. */
export function repaintWhenLinked() {
  repaint = true
}

async function linked() {
  const settings = useSettingsStore.getState()
  const before = useLightStore.getState().lastManualAt
  // A look chosen by hand while the lights were not ours: that look, at once. But a colour is no brightness: after dark the
  // one it is given may have been chosen by day.
  const took = controller.tookOver()
  if (took) {
    repaint = false
    controller.replay({ auto: took === 'colour' })
    return
  }
  await recall({ here: true }) // the other screen may have chosen since

  const t = getTransport()
  const fresh = t.selfHealing ? await t.welcome() : (await controller.lastDropAge()) >= 60_000
  const painted = repaint
  repaint = false
  // Touched in the moment that took: that is the look now, whole, and nothing is painted over it.
  // (What was touched has gone out by itself, but not that the lights are on: they were thought to be.)
  if (useLightStore.getState().lastManualAt !== before) {
    const late = controller.tookOver()
    if (late || painted || fresh) controller.replay({ auto: late === 'colour' })
    return
  }

  // What the phone's side has put there by the hour is what this screen shows, and what comes back after the music
  if (!fresh) showHour(carJson('hour', null))
  const { power, activeMode } = useLightStore.getState()
  if (fresh && settings.welcomeAnimation && power && !activeMode) ambient.start('welcome', { onLost: repaintWhenLinked })
  else if (painted || ((fresh || !t.selfHealing) && settings.restoreLastState)) controller.replay({ auto: true }) // after the music too: nobody has just asked for it bright
  if ((fresh || !t.selfHealing) && settings.timeOfDayTheme && power && !activeMode) {
    // after the fade, not instead of it
    if (ambient.current() === 'welcome') ambient.after(() => ambient.start('timeOfDay'))
    else ambient.start('timeOfDay')
  }
}

/**
 * In the car the phone's side puts the light of the hour in the cabin, once a drive has begun and as the day goes on
 * (android/.../cabin/CabinCore.kt, theDay). Nobody chose it, so it is not among the saved looks, and this screen went on
 * showing the last one; one touch of the brightness here then gave the white cabin that other colour.
 */
function showHour(light) {
  if (!light?.[1]?.hex || !light[2]?.hex) return
  const { lastManualAt, applyPair } = useLightStore.getState()
  if (Date.now() - lastManualAt < 2000) return // someone has just chosen here: that is on its way
  applyPair(light[1], light[2])
}

let following = false

/** Lives as long as the app does. */
export function paintWhenLinked() {
  if (following) return
  following = true
  onCarEvent('hour', showHour)
  // Back from another app, or something saved elsewhere: the chosen look has just been read again (chosenLook.js)
  onSaved(CHOSEN_KEY, () => recall().then(() => showHour(carJson('hour', null))))
  // The look you chose, from the start: what is touched before the lights answer builds on it
  const saved = useLightStore.persist
  if (saved.hasHydrated()) recall()
  else {
    const unsub = saved.onFinishHydration(() => {
      unsub?.()
      recall()
    })
  }
  useConnectionStore.subscribe((s, prev) => {
    if (s.status === 'connected' && prev.status !== 'connected') linked().catch(() => {})
  })
}

/** Resolves once the controller is linked; rejects if it is not within [ms]. */
export function whenLinked(ms = 20_000) {
  if (useConnectionStore.getState().status === 'connected') return Promise.resolve()
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      unsub()
      reject(new Error('The controller did not answer'))
    }, ms)
    const unsub = useConnectionStore.subscribe((s) => {
      if (s.status !== 'connected') return
      clearTimeout(timer)
      unsub()
      resolve()
    })
  })
}

/** Drift, taking the lights from Music Sync first if it has them. */
export async function startDrift() {
  if (useConnectionStore.getState().status === 'connected') {
    ambient.start('drift')
    return
  }
  controller.handsOn()
  await whenLinked()
  // let the look go out first: Drift wanders on from it
  await new Promise((r) => setTimeout(r, 0))
  ambient.start('drift')
}
