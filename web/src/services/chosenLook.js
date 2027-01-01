import { readJson, writeJson } from './storage'
import { onSaved } from './savedElsewhere'
import { useLightStore } from '../state/lightStore'

/**
 * The look the driver chose, kept apart from what the lights last showed.
 *
 * The light store follows everything that is sent, so an effect the app runs (Drift, the time of
 * day) ends up in it as if someone had picked it. This is written only for a choice made by hand or
 * by voice. It is what comes back at the next drive, after Music Sync, and what the greeting shows
 * (android/.../smart/CarArrival.kt reads the same key).
 *
 * The phone and the car screen run two copies of this page. Each hears of the other's choice here,
 * so both show the same look and neither paints an old one over a new one.
 */
export const CHOSEN_KEY = 'ambiance.chosen'
const SAVE_MS = 250

let timer = null
let newest = null // when the look here was chosen, on whichever screen
let looked = false // what is saved has been read once
const earlier = [] // the looks before this one, newest last ("go back")
const KEEP = 10

export function lookNow() {
  const { power, zones, activeMode, activeMoodId, speed } = useLightStore.getState()
  return {
    power,
    zones: { 1: { ...zones[1] }, 2: { ...zones[2] } },
    mode: activeMode ? { ...activeMode } : null,
    moodId: activeMode ? null : activeMoodId,
    speed,
  }
}

const same = (a, b) => JSON.stringify({ ...a, at: 0 }) === JSON.stringify({ ...b, at: 0 })

/** Something was just chosen: keep it, once the store has all of it and the finger has stopped. */
export function choose() {
  if (!earlier.length) earlier.push({ ...lookNow(), at: 0 }) // the look this one takes over from
  if (timer) clearTimeout(timer)
  timer = setTimeout(saveNow, SAVE_MS)
}

export function saveNow() {
  if (timer) clearTimeout(timer)
  timer = null
  const look = { ...lookNow(), at: Date.now() }
  newest = look.at
  if (!earlier.length || !same(earlier.at(-1), look)) earlier.push(look)
  if (earlier.length > KEEP) earlier.shift()
  return writeJson(CHOSEN_KEY, look)
}

/**
 * The look before the last one, and forget the last; null when there is none, and then nothing is forgotten.
 * @param {(look: object) => boolean} [past] go further back over such looks; asked from the newest on
 */
export function lookBefore(past = () => false) {
  if (timer) saveNow()
  let at = earlier.length - 2
  while (at >= 0 && past(earlier[at])) at -= 1
  if (at < 0) return null
  earlier.length = at + 1
  return earlier[at]
}

function valid(look) {
  const ok = (z) => z && /^#[\da-f]{6}$/i.test(z.hex) && Number.isFinite(z.brightness)
  return !!look && ok(look.zones?.[1]) && ok(look.zones?.[2])
}

/** Put a look in the store, sending nothing. */
export function adopt(look) {
  if (!valid(look)) return false
  const { 1: z1, 2: z2 } = look.zones
  useLightStore.setState({
    power: !!look.power,
    zones: {
      1: { ...z1 },
      2: { ...z2 },
      3: { ...z1 },
    },
    activeMode: look.mode ?? null,
    activeMoodId: look.moodId ?? null,
    ...(look.speed ? { speed: look.speed } : null),
  })
  return true
}

/**
 * Read the saved choice back into the store. False when nothing was ever chosen, or something was just now.
 *
 * One made on the other screen while this page was running is a choice by hand here too: Drift, the time
 * of day and a fade stand down for it, or they would go on painting over it from here.
 * @param {{here?: boolean}} [how] here: the page itself is only getting ready
 */
export async function recall({ here = false } = {}) {
  if (timer) return true // chosen a moment ago, on its way to storage: the store is the newer
  const look = await readJson(CHOSEN_KEY, null)
  if (timer) return true
  const again = looked
  looked = true
  const ok = adopt(look)
  if (ok && look.at) {
    const news = again && look.at !== newest && look.by !== 'greeting'
    newest = look.at
    if (news && !here) useLightStore.getState().markManual()
  }
  if (ok && !earlier.length) earlier.push(look)
  return ok
}

// Chosen on the other screen, while this one is up
onSaved(CHOSEN_KEY, () => recall())
