import { registerPlugin } from '@capacitor/core'
import { controller } from './controller'
import { startAutoReconnect, stopAutoReconnect } from './reconnect'
import { transportKind } from './transport'
import { carCall, carJson, isCarShell, onCarEvent } from './carShell'
import { ambient } from '../engine/ambientEngine'
import { useSettingsStore } from '../state/settingsStore'
import { PINNED_DEVICE } from '../config/device'

/**
 * Music Sync: the cabin follows the music.
 *
 * Afterglow — the lyrics and ambience in the Phone Server app, on the phone and
 * on the car screen — already knows everything about the song: its cover's
 * colours cast in the song's mood, and every beat it shows. So Music Sync does
 * not try to work any of that out here. It hands Afterglow the controller:
 * the front cabin and the handles & feet take the song's colours, and the
 * brightness lifts with each beat and settles again, the way the glow on
 * screen does. Night songs stay still.
 *
 * The controller accepts ONE connection at a time. So the order matters:
 * Ambiance lets go first, then asks Phone Server to open Afterglow and take the
 * lights. Turning it off asks Phone Server to let go (a broadcast, so it works
 * even when Phone Server is not running), waits a moment, and connects again.
 * While it is on, Ambiance never reconnects by itself — that would snatch the
 * link back mid-song.
 *
 * Android only: Phone Server is an Android app, and the hand-over is an
 * Android intent (android/.../MusicSyncPlugin.java).
 */

/**
 * On the car screen there is no Capacitor: the same calls go to the car's
 * native side (android/.../car/CarWebHost.java), which hands Phone Server the
 * controller with the car flag, so Afterglow is offered on the car screen
 * rather than opened on the phone.
 */
const CarMusicSync = {
  async available() {
    return carJson('musicSyncState', {})
  },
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

/** Long enough for Phone Server to close its link before Ambiance opens one. */
const HANDOVER_MS = 900

export function musicSyncSupported() {
  const kind = transportKind()
  return kind === 'native' || kind === 'car'
}

/** Whether Phone Server (which has Afterglow) is on this phone. */
export async function phoneServerReady() {
  if (!musicSyncSupported()) return false
  try {
    const r = await MusicSync.available()
    return !!r?.installed
  } catch {
    return false
  }
}

export async function startMusicSync() {
  if (!(await phoneServerReady())) {
    throw new Error('Music Sync needs the Phone Server app (Afterglow) on this phone')
  }
  ambient.stop('music-sync')
  stopAutoReconnect()
  // Set before letting go, so the drop is read as the hand-over it is, not a fault
  useSettingsStore.getState().set('musicSync', true)
  try {
    await controller.disconnect()
  } catch {
    /* already apart */
  }
  await MusicSync.start({ mac: PINNED_DEVICE.mac, hw: PINNED_DEVICE.hw, name: PINNED_DEVICE.name })
}

export async function stopMusicSync() {
  useSettingsStore.getState().set('musicSync', false)
  try {
    await MusicSync.stop()
  } catch {
    /* Phone Server gone: nothing holds the controller */
  }
  await new Promise((r) => setTimeout(r, HANDOVER_MS))
  if (useSettingsStore.getState().autoReconnect) {
    startAutoReconnect()
  } else {
    try {
      await controller.connectPinned()
    } catch {
      /* the Connect button is there */
    }
  }
}

/** Bring Afterglow up again without changing who has the lights. */
export async function openAfterglow() {
  await MusicSync.open()
}

// The car screen (Android Auto) turns Music Sync on and off too, natively, with no page running
// (android/.../MusicSyncBridge.java). The native side is the truth; the page keeps in step with it.
let following = null
let reconnectOwed = false

/**
 * Keep the page in step with the car screen: once at start (resolving when done, so the app
 * reconnects only after knowing whether Afterglow has the lights), whenever the app comes back to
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
    check().then(() => {
      if (!reconnectOwed || useSettingsStore.getState().musicSync) return
      reconnectOwed = false
      startAutoReconnect()
    })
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
  try {
    const r = await MusicSync.state()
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
    // the car handed Afterglow the lights: let go, and don't take them back
    ambient.stop('music-sync')
    stopAutoReconnect()
    settings.set('musicSync', true)
    try {
      await controller.disconnect()
    } catch {
      /* already apart */
    }
  } else if (!on && settings.musicSync) {
    settings.set('musicSync', false)
    // Turned off in the car, which is setting the lights itself: reconnecting now would snatch the
    // controller from it. The phone takes them back once the car has let go (it does after 20 s
    // idle), and only while the phone is in front; otherwise when it is next.
    if (by === 'car') {
      reconnectOwed = true
      setTimeout(() => {
        if (!reconnectOwed || document.visibilityState !== 'visible') return
        if (useSettingsStore.getState().musicSync) return
        reconnectOwed = false
        startAutoReconnect()
      }, CAR_LETS_GO_MS)
    } else if (settings.autoReconnect) {
      startAutoReconnect()
    }
  }
}

/** The car screen's link closes after 20 s with nothing to send (car/LightsController.java). */
const CAR_LETS_GO_MS = 25_000
