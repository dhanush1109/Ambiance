import { controller } from '../services/controller'
import { adopt, choose, lookBefore, lookNow } from '../services/chosenLook'
import { startDrift } from '../services/cabin'
import { openAfterglow, startMusicSync, stopMusicSync } from '../services/musicSync'
import { ambient } from '../engine/ambientEngine'
import { carJson } from '../services/carShell'
import { MOODS } from '../data/moods'
import { useLightStore } from '../state/lightStore'
import { useSettingsStore } from '../state/settingsStore'
import { useFavoritesStore } from '../state/favoritesStore'
import { useAfterglowDesignStore } from '../state/afterglowDesignStore'
import { useAfterglowThemeStore } from '../state/afterglowThemeStore'
import { leaveCabinMood, setCabinMood } from '../services/cabinMoods'
import { IDEAS } from './words'

/**
 * Doing what was understood (understand.js), through the same calls a finger makes, so a spoken wish
 * behaves like a touch: it takes the lights back from Music Sync, waits for the controller if it has
 * to, and becomes the chosen look.
 */

const clamp = (n) => Math.max(0, Math.min(9, Math.round(n)))

/** What says how bright the lights are to be, besides a colour that has its own brightness. */
const SETS_LEVEL = ['bright', 'mood', 'saved', 'look', 'surprise', 'undo', 'leave']

/**
 * @param {{1?: number, 2?: number}} lit how bright the parts really are, where that is known. After dark, light that came by
 *   itself is held below the look that was chosen: counted from that, "dimmer" would make it brighter.
 */
function brightness(d, lit) {
  // The music has the lights: it is the music's light that is too bright, not a reason to end it
  if (useSettingsStore.getState().musicSync) {
    const { musicLevel, set } = useSettingsStore.getState()
    set('musicLevel', Math.max(2, Math.min(9, d.to ?? (musicLevel ?? 9) + d.by)))
    return
  }
  const { zones, power } = useLightStore.getState()
  for (const z of d.zone === 3 ? [1, 2] : [d.zone]) {
    // "dimmer" is never "off"
    const to = d.to ?? Math.max(1, (lit[z] ?? zones[z].brightness) + d.by)
    controller.setBrightness(z, clamp(to))
  }
  // "full brightness" in a dark car
  if (!power && (d.by > 0 || d.to > 0)) controller.setPower(true)
}

/**
 * The colours wander no more. Where this page does not move them it may be the phone, which goes on with its screen off:
 * it stands down at a colour from here (cabin/CabinCore.kt, told).
 */
function endDrift() {
  const { power, zones, activeMode } = useLightStore.getState()
  if (ambient.isRunning()) ambient.stop('user')
  else if (power && !activeMode && !useSettingsStore.getState().musicSync) {
    for (const z of [1, 2]) controller.setColor(z, zones[z].hex, { manual: false, show: false })
  }
}

/** For lookBefore: whether a look is the one of these two colours, however bright, or still has one of them. */
function partOf(colours) {
  const shown = (look) => [look.zones[1].hex, look.zones[2].hex].map((hex) => hex.toLowerCase())
  const isIt = (look) => shown(look).join() === colours.join()
  let been = isIt(lookNow()) // from there on, a look that only shares a colour with it is another one
  return (look) => {
    const it = isIt(look)
    been ||= it
    return it || (!been && shown(look).some((hex) => colours.includes(hex)))
  }
}

function goTo(look) {
  if (!look) throw new Error('There is no earlier look to go back to')
  show(look)
}

const ACTIONS = {
  colour: (d) => (d.brightness == null ? controller.setColor(d.zone, d.hex) : controller.setLight(d.zone, d.hex, d.brightness)),
  bright: brightness,
  power: (d) => controller.setPower(d.on),
  mood: (d) => {
    const m = MOODS.find((x) => x.id === d.id)
    if (m) controller.applyMood(m, { zone: d.zone ?? 3 })
  },
  // a mood of the whole cabin is the phone's side's to set; where there is none, the light of the word
  cabin: (d) => {
    if (setCabinMood(d.id)) return
    const [front, feet, frontLevel, feetLevel] = IDEAS[d.idea]
    controller.setLight(1, front, frontLevel)
    controller.setLight(2, feet, feetLevel)
  },
  saved: (d) => {
    const f = useFavoritesStore.getState().items.find((x) => x.id === d.id)
    if (f) controller.applyFavorite(f)
  },
  look: (d) => show(d.look),
  effect: (d) => (d.family === 'rgb' ? controller.setRgbMode(d.index, d.name) : controller.setSymphony(d.family, d.index, d.name)),
  listen: () => controller.setListening(),
  music: (d) => (d.on ? startMusicSync() : stopMusicSync()),
  afterglow: () => openAfterglow(),
  drift: (d) => (d.on ? startDrift() : endDrift()),
  still: async () => {
    endDrift()
    if (useSettingsStore.getState().musicSync) await stopMusicSync()
    else if (useLightStore.getState().activeMode) controller.returnToStatic()
  },
  speed: (d) => controller.setSpeed(useLightStore.getState().speed + d.by),
  design: (d) => useAfterglowDesignStore.getState().setDesign(d.id),
  theme: (d) => useAfterglowThemeStore.getState().setTheme(d.id),
  undo: () => leaveCabinMood() || goTo(lookBefore()),
  // after "party mode" and "too bright", one step back is the party again, only brighter
  leave: (d) => leaveCabinMood(d.colours) || goTo(lookBefore(partOf(d.colours))),
  nothing: () => {},
  help: () => {},
}

/** A whole look at once, as if chosen by hand. */
function show(look) {
  if (!adopt(look)) return
  controller.takeAsChosen()
  choose()
}

const any = (list) => list[Math.floor(Math.random() * list.length)]

/** A ready-made look, and not the one there is. Not the bright white one either: that is for finding things. */
function surprise(d, draw) {
  const { moodId } = lookNow()
  const m = draw(MOODS.filter((x) => x.id !== moodId && x.id !== 'clear-cabin'))
  controller.applyMood(m, { zone: d.zone ?? 3 })
  return m.name
}

/**
 * @param {object[]} did
 * @param {(looks: object[]) => object} [draw]  picks the look for "surprise me"
 * @returns {Promise<string>} what only the doing tells: which look the surprise was. Otherwise nothing.
 */
export async function act(did, draw = any) {
  const told = []
  // only the car's screen can ask, and only before this wish has changed it
  const lit = { ...carJson('lit', null) }
  // a colour for one part must not be repainted by a sheet of others: in the order they were said
  for (const d of did) {
    if (d.do === 'surprise') told.push(surprise(d, draw))
    else await ACTIONS[d.do]?.(d, lit)
    if (d.brightness != null || SETS_LEVEL.includes(d.do)) for (const z of [1, 2]) if (d.zone !== 3 - z) delete lit[z]
  }
  return told.join(' · ')
}
