import { create } from 'zustand'
import { carBridge, carCall, onCarEvent } from './carShell'
import { CABIN, IDEAS } from '../voice/words'

/**
 * Moods of the whole cabin on the car's screen: the light, what moves behind Afterglow's words, and the sound, with one tap or
 * one word. The phone's side sets all of it and gives it back (android/.../cabin/MoodCore.kt); this page shows which is on,
 * and hears of the light as it hears of any look chosen on the phone (chosenLook.js).
 */
export const CABIN_MOODS = Object.entries(CABIN).map(([idea, [id, name]]) => ({ id, name, front: IDEAS[idea][0], feet: IDEAS[idea][1] }))

/** The one that is on. */
export const useCabinMood = create(() => ({ id: null }))

export const canCabinMood = () => typeof carBridge()?.cabinMood === 'function'

let following = false
export function followCabinMood() {
  if (following || !canCabinMood()) return
  following = true
  useCabinMood.setState({ id: carCall('cabinMoodNow') ?? null })
  onCarEvent('cabinMood', (e) => useCabinMood.setState({ id: e?.id ?? null }))
}

/** False where there is no phone's side to do it. */
export function setCabinMood(id) {
  if (!canCabinMood()) return false
  carCall('cabinMood', id)
  return true
}

/**
 * The mood that is on is over, and all is as it was before it. False when none is.
 * @param {string[]} [colours] only the one with these two
 */
export function leaveCabinMood(colours) {
  const mood = canCabinMood() && CABIN_MOODS.find((m) => m.id === carCall('cabinMoodNow'))
  if (!mood || (colours && colours.join() !== [mood.front, mood.feet].join())) return false
  carCall('cabinMoodOver')
  return true
}
