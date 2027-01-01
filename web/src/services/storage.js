/**
 * Async key/value store: Capacitor Preferences on device, localStorage in a
 * browser. Shaped for zustand's persist middleware.
 *
 * Every method swallows failure. Private-mode browsers, cleared site data and a
 * missing plugin must degrade to "no saved settings", never to a crash.
 */

import { carBridge } from './carShell'

let opening = null // the one opening of the phone's store, shared by everyone who asks

function isNative() {
  const c = typeof window !== 'undefined' ? window.Capacitor : null
  return !!(c && typeof c.isNativePlatform === 'function' && c.isNativePlatform())
}

/**
 * Resolves to { plugin } or null: a wrapper object, never the bare plugin proxy.
 *
 * Everyone waits for the same opening. At start every store reads at once, while
 * the plugin is still loading; only the first used to wait for it, and the others
 * were told there was no phone store. So the last colour, the saved looks and the
 * Afterglow design never came back on a phone (test/restart.test.jsx).
 */
function preferences() {
  opening ??= openPreferences()
  return opening
}

/**
 * Two things matter here:
 *  - Only load Preferences on a real device. Its web shim throws UNIMPLEMENTED,
 *    so on desktop we want localStorage, not a broken plugin.
 *  - Never return the plugin proxy directly from an async function. Awaiting a
 *    value makes JS read `.then` on it, and the Capacitor proxy turns that
 *    property access into a thrown UNIMPLEMENTED error. Boxing it avoids that.
 */
async function openPreferences() {
  const car = carBridge()
  if (car) {
    // The car screen: the same SharedPreferences store Capacitor Preferences
    // uses on the phone, so the car opens on the phone's looks and settings
    return { plugin: carPreferences(car) }
  }
  if (!isNative()) return null
  try {
    const mod = await import('@capacitor/preferences')
    return mod?.Preferences ? { plugin: mod.Preferences, phone: true } : null
  } catch {
    return null
  }
}

/** The car bridge, shaped like Capacitor Preferences. */
function carPreferences(car) {
  return {
    async get({ key }) {
      const value = car.prefsGet(key)
      return { value: value == null ? null : String(value) }
    },
    async set({ key, value }) {
      car.prefsSet(key, value)
    },
    async remove({ key }) {
      car.prefsRemove(key)
    },
  }
}

const memory = new Map()

function localGet(key) {
  try {
    return window.localStorage.getItem(key)
  } catch {
    return memory.has(key) ? memory.get(key) : null
  }
}

function localSet(key, value) {
  try {
    window.localStorage.setItem(key, value)
  } catch {
    memory.set(key, value)
  }
}

function localRemove(key) {
  try {
    window.localStorage.removeItem(key)
  } catch {
    memory.delete(key)
  }
}

/**
 * What the lights show is saved on every move of a colour drag, and on the
 * phone each save is a call through the native bridge. For that one key the
 * newest value waits here and goes at most ten times a second.
 *
 * Only that key. Everything else is written at once: the car screen shares this
 * store and answers to its changes, and native code reads the driver's choice,
 * the settings and the saved looks from disk (services/sharedStores.js,
 * chosenLook.js, android/.../smart). Held back, an older value of the phone's
 * would be read, or written, over a newer one of the car's.
 */
const HELD_KEY = 'ambiance.light'
const HOLD_MS = 100

let held = null // { box, value } not written yet
let holdTimer = null

/**
 * Something chosen elsewhere (on the phone, by the car's buttons) and saved there already is only to be shown here. Saved once
 * more from here, it could arrive after the next choice made there, and take it back.
 */
let shownOnly = null
export function withoutSaving(key, change) {
  shownOnly = key
  try {
    change()
  } finally {
    shownOnly = null
  }
}

async function write(box, key, value) {
  if (box) {
    try {
      await box.plugin.set({ key, value })
      return
    } catch {
      /* fall through */
    }
  }
  localSet(key, value)
}

/** Write what is waiting, now. */
function flushHeld() {
  clearTimeout(holdTimer)
  holdTimer = null
  if (!held) return undefined
  const { box, value } = held
  held = null
  return write(box, HELD_KEY, value)
}

// The app may be gone a moment from now: the last colour goes first
if (typeof document !== 'undefined' && typeof window !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'hidden') flushHeld()
  })
  window.addEventListener('pagehide', () => flushHeld())
}

export const storage = {
  async getItem(key) {
    if (key === HELD_KEY && held) return held.value
    const box = await preferences()
    if (box) {
      try {
        const res = await box.plugin.get({ key })
        return res?.value ?? null
      } catch {
        /* fall through to web storage */
      }
    }
    return localGet(key)
  },

  async setItem(key, value) {
    if (key === shownOnly) return
    const box = await preferences()
    // A browser's own storage, and the car screen's, answer on the spot
    if (key !== HELD_KEY || !box?.phone) return write(box, key, String(value))
    held = { box, value: String(value) }
    holdTimer ??= setTimeout(flushHeld, HOLD_MS)
    return undefined
  },

  async removeItem(key) {
    if (key === HELD_KEY) held = null
    const box = await preferences()
    if (box) {
      try {
        await box.plugin.remove({ key })
        return
      } catch {
        /* fall through */
      }
    }
    localRemove(key)
  },
}

/** Small helpers for things outside zustand (last device, last drop time). */
export async function readJson(key, fallback = null) {
  const raw = await storage.getItem(key)
  if (!raw) return fallback
  try {
    return JSON.parse(raw)
  } catch {
    return fallback
  }
}

export async function writeJson(key, value) {
  await storage.setItem(key, JSON.stringify(value))
}
