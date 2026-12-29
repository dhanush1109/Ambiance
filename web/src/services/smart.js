import { create } from 'zustand'
import { registerPlugin } from '@capacitor/core'
import { carJson, isCarShell } from './carShell'
import { isIOS, isNative } from './platform'
import { useSettingsStore } from '../state/settingsStore'

/**
 * What Ambiance has noticed (android/.../smart): when it is dark, the moods really used, and a look
 * that is usually chosen at this time of day. All of it is worked out and kept on the phone.
 */
export const useSmartStore = create(() => ({
  /** Mood ids, most used first. Fixed while the app is open: a row must not reorder under a finger. */
  favourites: [],
  /** {part, key, look} to ask about, or null */
  offer: null,
  /** Minutes after midnight, first and last light; null where the phone cannot say */
  sun: null,
}))

let plugin = null
const native = () => (plugin ??= registerPlugin('Smart'))

export const smartSupported = () => isCarShell() || (isNative() && !isIOS())

async function read() {
  if (isCarShell()) return carJson('smartState', null)
  if (!smartSupported()) return null
  try {
    return await native().state()
  } catch {
    return null
  }
}

let ordered = false

/** At the start, and whenever the app comes back to the front (for a new offer). */
export async function lookAround() {
  const s = await read()
  if (!s) return
  useSmartStore.setState({
    sun: Number.isFinite(s.dusk) ? { dawn: s.dawn, dusk: s.dusk } : null,
    // asked on the phone only: the car screen never asks anything
    offer: isCarShell() ? null : (s.offer ?? null),
    ...(ordered ? null : { favourites: s.favourites ?? [] }),
  })
  ordered = true
}

export function initSmart() {
  if (!smartSupported()) return
  lookAround()
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') lookAround()
  })
}

export async function answerOffer(yes) {
  const { offer } = useSmartStore.getState()
  useSmartStore.setState({ offer: null })
  if (!offer) return
  await native().answer({ part: offer.part, key: offer.key, yes })
}

export async function forgetHabits() {
  await native().forget()
  useSmartStore.setState({ offer: null, favourites: [] })
}

export const openNeverSleeping = () => native().neverSleep()

/** Whether it is dark now, as far as the date can tell; null where the phone did not say when. */
export function isDarkNow(date = new Date()) {
  const { sun } = useSmartStore.getState()
  if (!sun) return null
  const m = date.getHours() * 60 + date.getMinutes()
  return m < sun.dawn || m >= sun.dusk
}

/**
 * How bright automatic light may be now, {1: front, 2: handles & feet}: low after dark, unless that is
 * switched off. The same rule as the greeting's (android/.../smart/SmartSettings.kt).
 */
export function autoCeiling() {
  const { nightDim, nightLevel } = useSettingsStore.getState()
  return nightDim && isDarkNow() ? { 1: nightLevel?.[1] ?? 5, 2: nightLevel?.[2] ?? 3 } : { 1: 9, 2: 9 }
}

/** [moods] with the ones really used in front, the rest as they were. */
export function usedFirst(moods, favourites) {
  const rank = new Map(favourites.map((id, i) => [id, i]))
  return [...moods].sort((a, b) => (rank.get(a.id) ?? 1e6) - (rank.get(b.id) ?? 1e6))
}
