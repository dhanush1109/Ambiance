import { registerPlugin } from '@capacitor/core'
import { controller, onHandsOn } from './controller'
import { reachForLights, startAutoReconnect, stopAutoReconnect } from './reconnect'
import { isIOS } from './platform'
import { carCall, carJson, isCarShell, onCarEvent } from './carShell'
import { ambient } from '../engine/ambientEngine'
import { repaintWhenLinked } from './cabin'
import { getTransport, transportKind } from './transport'
import { useLightStore } from '../state/lightStore'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'

/**
 * Music Sync: the cabin follows the music.
 *
 * The native side does the work (android/.../afterglow): it sees which song the
 * phone plays, casts its cover's colours in the song's mood, and lifts the
 * brightness with every beat, with Afterglow on screen or without. Night songs
 * stay still. All of it is inside Ambiance; no other app is needed.
 *
 * All of it goes through one native link (android/.../lights/LightsLink.kt), which this page uses too.
 * While Music Sync is on, the music leads and the page sends nothing; the moment a control is
 * touched here, Music Sync ends and the choice goes out.
 *
 * Android shows what is playing only to an app with notification access, so
 * that is asked for once (`musicAccess`, `askMusicAccess`).
 *
 * Android only: an iPhone does not tell an app what another one is playing.
 */

/**
 * On the car screen there is no Capacitor: the same calls go to the car's
 * native side (android/.../car/CarWebHost.java), where Afterglow opens over
 * the page rather than on the phone.
 */
const CarMusicSync = {
  async state() {
    return carJson('musicSyncState', {})
  },
  async remember({ on }) {
    carCall('musicSyncRemember', !!on)
  },
  async start() {
    carCall('musicSyncStart')
  },
  async stop() {
    carCall('musicSyncStop')
  },
  async open() {
    carCall('musicSyncOpen')
  },
  addListener(_event, cb) {
    return onCarEvent('musicSync', cb)
  },
}

const MusicSync = isCarShell() ? CarMusicSync : registerPlugin('MusicSync')

export function musicSyncSupported() {
  const kind = transportKind()
  return kind === 'car' || (kind === 'native' && !isIOS())
}

/** Whether Android lets Ambiance see what the phone is playing; null if it did not say. */
export async function musicAccess() {
  return (await musicSyncNow()).access
}

/**
 * {access, linked, trouble}: as above, and whether the car's lights are taking the music's colours,
 * or why not: 'quiet' (no music), 'away' (out of reach, or something else has them), 'bluetooth'
 * (off), 'permission'. null: not known.
 */
export async function musicSyncNow() {
  if (!musicSyncSupported()) return { access: false, linked: null, trouble: null }
  try {
    const s = await MusicSync.state()
    return { access: s?.access ?? null, linked: s?.linked ?? null, trouble: s?.trouble ?? null }
  } catch {
    return { access: null, linked: null, trouble: null }
  }
}

/** Open Android's screen for that. On the phone only: never while driving. */
export async function askMusicAccess() {
  await MusicSync.askAccess()
}

/**
 * Counts what this page switched itself. The native side's answer to "is it on?" can be older than a
 * tap here: coming back from Afterglow and switching Music Sync off at once, the old "yes" arrived
 * after the tap, was taken for the car's doing, and turned the page's switch on again.
 */
let turns = 0
let turning = 0 // startMusicSync() is on its way: native does not know yet

export async function startMusicSync() {
  if ((await musicAccess()) === false) {
    throw new Error('Allow Ambiance to see what is playing first')
  }
  turns += 1
  turning += 1
  try {
    await takeForMusic()
  } finally {
    turns += 1
    turning -= 1
  }
}

async function takeForMusic() {
  ambient.stop('music-sync')
  stopAutoReconnect()
  controller.handsOff()
  leadByMusic()
  try {
    await controller.disconnect()
  } catch {
    /* already apart */
  }
  try {
    await MusicSync.start()
  } catch (err) {
    // it did not take the lights: they are the page's again
    useSettingsStore.getState().set('musicSync', false)
    repaintWhenLinked()
    startAutoReconnect()
    throw err
  }
}

/** The music has the lights: they are on, and whatever effect ran is over. The driver's look stays kept (chosenLook.js). */
function leadByMusic() {
  useSettingsStore.getState().set('musicSync', true)
  useLightStore.getState().setPower(true)
  useLightStore.getState().clearMode()
}

/** @param {{touched?: boolean}} [how] touched: something was just chosen by hand, and is what goes out */
export async function stopMusicSync({ touched = false } = {}) {
  turns += 1
  if (!touched) repaintWhenLinked()
  useSettingsStore.getState().set('musicSync', false)
  try {
    await MusicSync.stop()
  } catch {
    /* nothing holds the controller */
  }
  if (getTransport().selfHealing) {
    reachForLights()
  } else if (useSettingsStore.getState().autoReconnect) {
    startAutoReconnect()
  } else {
    try {
      await controller.connectPinned()
    } catch {
      /* the Connect button is there */
    }
  }
}

// A colour, a mood, an effect, the power: reaching for any of them takes the lights back
onHandsOn(async () => {
  const off = stopMusicSync({ touched: true })
  useUiStore.getState().showToast('Music Sync off', 'info')
  await off
})

/** Bring Afterglow up again without changing who has the lights. */
export async function openAfterglow() {
  await MusicSync.open()
}

// The car screen (Android Auto) turns Music Sync on and off too, natively, with no page running
// (android/.../MusicSyncBridge.java). The native side is the truth; the page keeps in step with it.
let following = null

/**
 * Keep the page in step with the car screen: once at start (resolving when done, so the app
 * reconnects only after knowing whether Music Sync has the lights), whenever the app comes back to
 * the front, and as the car changes it while the page runs.
 */
export function followMusicSyncElsewhere() {
  if (following) return following
  if (!musicSyncSupported()) {
    following = Promise.resolve()
    return following
  }
  try {
    MusicSync.addListener('changed', (ev) => align(!!ev?.on, ev?.by))
  } catch {
    /* an older native build: the checks below still keep it in step */
  }
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState !== 'visible') return
    // back in front: in step with the car again, and linked again if it was let go or lost meanwhile
    check().then(startAutoReconnect)
  })
  following = hydrated().then(check)
  return following
}

function hydrated() {
  const saved = useSettingsStore.persist
  if (!saved || saved.hasHydrated()) return Promise.resolve()
  return new Promise((resolve) => {
    const unsub = saved.onFinishHydration(() => {
      unsub?.()
      resolve()
    })
  })
}

async function check() {
  if (turning) return // it is being switched on right here
  const asked = turns
  try {
    const r = await MusicSync.state()
    if (asked !== turns) {
      await check() // switched here meanwhile: that answer is from before
      return
    }
    if (r?.known === false) {
      // nothing written down natively yet (just updated): the page's setting is the truth; share it
      await MusicSync.remember({ on: !!useSettingsStore.getState().musicSync })
      return
    }
    await align(!!r?.on, 'native')
  } catch {
    /* no native state (older build): the page's own setting stands */
  }
}

async function align(on, by) {
  const settings = useSettingsStore.getState()
  if (on && !settings.musicSync) {
    // the car turned Music Sync on: let go, and don't take the lights back
    ambient.stop('music-sync')
    stopAutoReconnect()
    leadByMusic()
    try {
      await controller.disconnect()
    } catch {
      /* already apart */
    }
  } else if (!on && settings.musicSync) {
    // the other screen turned it off, and paints what comes next: this one only follows
    settings.set('musicSync', false)
    startAutoReconnect()
  }
}
