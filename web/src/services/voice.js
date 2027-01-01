import { create } from 'zustand'
import { registerPlugin } from '@capacitor/core'
import { carCall, isCarShell, onCarEvent } from './carShell'
import { isIOS, isNative } from './platform'
import { lookNow } from './chosenLook'
import { haptics } from './haptics'
import { act } from '../voice/act'
import { remember, SURE, understand } from '../voice/understand'
import { useFavoritesStore } from '../state/favoritesStore'
import { useLaunchStore } from '../state/launchStore'
import { useLightStore } from '../state/lightStore'
import { usePhrasesStore } from '../state/phrasesStore'
import { useSettingsStore } from '../state/settingsStore'

/**
 * Telling the lights what to do, by voice or by typing.
 *
 * The native side (android/.../voice/Ears.kt) records one wish and writes it down, on the phone, with
 * no internet. This side makes sense of it (voice/understand.js) and does it (voice/act.js). A wish
 * may be in English or Hindi: when one language makes no sense of it, the same recording is read in
 * the other, so nobody has to say which they speak or say it twice.
 */

const LANGS = ['en-IN', 'hi-IN']
/** How long an answer stays before the sheet closes by itself. */
const DONE_MS = 1700
const MISSED_MS = 2600
/** Opened by voice, Google says that it opens Ambiance: listening starts when it has. */
const SAYING_MS = 1500
/** ... and if it had not, those words are not a wish. */
const SAYING = /^(ok(ay)?|sure|all ?right|got it)?[\s,.]*(opening|open|launching|starting)( the| up)?( app)? ambi\w*( app)?\W*$/i
/** A look chosen by hand this soon after a miss is probably what was meant. */
const TEACH_MS = 45_000

export const useVoiceStore = create((set) => ({
  open: false,
  /** ready | listening | thinking | done | unsure | trouble | help */
  phase: 'ready',
  level: 0,
  text: '', // what was heard or typed
  reply: '',
  /** With 'done': it was understood, and could not be done. The reply says why. */
  failed: false,
  choices: [],
  why: null,
  /** {here, ready: [lang], possible: [lang]} once the phone has said; null before */
  can: null,
  /** A phrase that was not understood, and the look then chosen by hand: {text, look} */
  teach: null,
  set,
}))

const voice = () => useVoiceStore.getState()
const put = (v) => useVoiceStore.setState(v)

let native = null
let last = remember([])
let first = null // the language that made sense last time
let turn = null // { lang, other, best }
let timer = null
let missed = null

/** Ambiance can listen here itself: in the Android app, and on the car screen. */
export const canHear = () => isCarShell() || (isNative() && !isIOS())

function bridge() {
  if (native) return native
  if (isCarShell()) {
    native = {
      state: () => carCall('voiceState'),
      listen: (lang) => carCall('voiceListen', lang),
      again: (lang) => carCall('voiceAgain', lang),
      stop: () => carCall('voiceStop'),
      fetch: async () => {
        throw new Error('Do this on your phone, when parked')
      },
    }
    onCarEvent('voice', heard)
    // the car's own microphone button (car/CarWebScreen.java)
    onCarEvent('talk', () => talk())
    onCarEvent('opened', listenOnOpening)
    onCarEvent('screen', (ev) => { if (!ev?.shown) openings += 1 })
    document.addEventListener('pointerdown', () => { openings += 1 }, { capture: true, passive: true })
  } else {
    const V = registerPlugin('Voice')
    native = {
      state: () => V.state(),
      listen: (lang) => V.listen({ lang }),
      again: (lang) => V.again({ lang }),
      stop: () => V.stop(),
      allow: () => V.allow(),
      fetch: (lang) => V.fetch({ lang }),
    }
    V.addListener('voice', heard)
  }
  return native
}

/** Ready the native side, and hear which languages it has. Once, as the app starts. */
export function initVoice() {
  if (!canHear()) return
  Promise.resolve(bridge().state()).catch(() => {})
  if (!isCarShell()) return
  showInTheCabin()
  listenOnOpening()
}

/**
 * While someone speaks to this page the cabin shows it, by a soft light at the feet (android/.../smart/Signs.kt); and whoever
 * reaches for the lights here has them back at once.
 */
function showInTheCabin() {
  let hears = false
  useVoiceStore.subscribe((s) => {
    const now = s.open && (s.phase === 'listening' || s.phase === 'thinking')
    if (now !== hears) carCall('listening', (hears = now))
  })
  useLightStore.subscribe((s, prev) => {
    if (s.lastManualAt !== prev.lastManualAt) carCall('handsOn')
  })
}

/** Ask for the microphone while the phone is in the hand: in the car Android cannot ask. */
export async function allowMicrophone() {
  if (!canHear() || isCarShell()) return true
  return (await bridge().allow())?.ok !== false
}

let openings = 0 // counts whatever calls a start off: the screen was left, or touched

/**
 * Someone opened Ambiance on the car screen, by hand or with "Hey Google, open Ambiance", and has asked
 * for this (settings, carListens): listen for one wish at once. Not when Android Auto put it back on the
 * screen by itself as the car started (car/CarWebHost.java, voiceOpened). A touch in the meantime is what
 * they want instead, and if nobody speaks it goes away without a word.
 */
async function listenOnOpening() {
  await settingsLoaded()
  if (!useSettingsStore.getState().carListens || !carCall('voiceOpened')) return
  openings += 1
  const mine = openings
  await filmOver()
  await new Promise((r) => setTimeout(r, SAYING_MS))
  if (mine !== openings || voice().open) return
  talk({ byItself: true })
}

function settingsLoaded() {
  const saved = useSettingsStore.persist
  if (!saved || saved.hasHydrated()) return Promise.resolve()
  return new Promise((resolve) => {
    const unsub = saved.onFinishHydration(() => {
      unsub?.()
      resolve()
    })
  })
}

/** The opening film covers the page the first time (LaunchOverlay.jsx). */
function filmOver() {
  if (useLaunchStore.getState().gate === 'open') return Promise.resolve()
  return new Promise((resolve) => {
    const unsub = useLaunchStore.subscribe((s) => {
      if (s.gate !== 'open') return
      unsub()
      resolve()
    })
  })
}

/** The languages to try, best first: the chosen one, or both with the one that worked last in front. */
function languages() {
  const want = useSettingsStore.getState().voiceLanguage ?? 'both'
  const ready = voice().can?.ready
  const list = want === 'both' ? [first ?? LANGS[0], ...LANGS] : [want]
  return [...new Set(list)].filter((l) => !ready?.length || ready.includes(l))
}

/** @param {{byItself?: boolean, twice?: boolean}} [how] byItself: nobody tapped, so no fuss when nothing is said */
export function talk({ byItself = false, twice = false } = {}) {
  // On an iPhone or in a browser the keyboard's own microphone does the hearing (VoiceSheet.jsx)
  if (!canHear()) {
    haptics.tap()
    openVoice()
    return
  }
  if (['listening', 'thinking'].includes(voice().phase) && voice().open) {
    stopTalking()
    return
  }
  clearTimeout(timer)
  const [lang, other] = languages()
  if (!lang) {
    put({ open: true, phase: 'trouble', why: 'language', text: '', reply: '', choices: [] })
    return
  }
  turn = { lang, other, best: null, byItself, twice }
  if (!byItself) haptics.tap()
  put({ open: true, phase: 'listening', level: 0, text: '', reply: '', choices: [], why: null, teach: null })
  Promise.resolve(bridge().listen(lang)).catch(() => heard({ type: 'trouble', why: 'failed' }))
}

export function stopTalking() {
  turn = null
  clearTimeout(timer)
  if (canHear()) Promise.resolve(bridge().stop()).catch(() => {})
  put({ open: false, phase: 'ready', level: 0 })
}

/** What the native side says. */
function heard(ev) {
  if (ev?.type === 'can') {
    put({ can: { here: !!ev.here, ready: ev.ready ?? [], possible: ev.possible ?? [] } })
    return
  }
  if (!turn) return
  if (ev?.type === 'level') put({ level: ev.level })
  else if (ev?.type === 'partial') put({ text: ev.text })
  else if (ev?.type === 'heard') make(ev.guesses ?? [], ev.lang)
  else if (ev?.type === 'trouble' && ev.why === 'stopped') {
    // the screen was left, or the other one is being spoken to: nobody is listening here
    turn = null
    put({ open: false, phase: 'ready', level: 0 })
  } else if (ev?.type === 'trouble') {
    // the second language has nothing to say about it: what the first made of it stands
    if (turn.best) {
      settle(turn.best)
      return
    }
    const quiet = turn.byItself && !['permission', 'language'].includes(ev.why)
    turn = null
    if (quiet) {
      putAway()
      return
    }
    haptics.error()
    put({ phase: 'trouble', why: ev.why, level: 0 })
    if (isCarShell()) closeSoon(MISSED_MS)
  }
}

const context = () => ({
  look: lookNow(),
  last,
  saved: useFavoritesStore.getState().items.map(({ id, name, z1, z2 }) => ({ id, name, z1, z2 })),
  taught: usePhrasesStore.getState().taught,
})

function putAway() {
  clearTimeout(timer)
  put({ open: false, phase: 'ready', level: 0 })
}

function make(guesses, lang) {
  if (turn.byItself && !turn.twice && guesses.some((g) => SAYING.test(g.trim()))) {
    turn = null
    putAway()
    talk({ byItself: true, twice: true })
    return
  }
  const r = { ...understand(guesses, context()), lang }
  // both languages' versions of it, so a phrase that is taught is known in either
  const all = [...(turn.best?.all ?? []), r.text.trim()].filter(Boolean)
  const best = { ...(!turn.best || r.sure > turn.best.sure + 0.1 ? r : turn.best), all }
  if (r.sure < SURE && turn.other) {
    const other = turn.other
    turn = { ...turn, lang: other, other: null, best }
    put({ phase: 'thinking', level: 0, text: best.text || voice().text })
    Promise.resolve(bridge().again(other)).catch(() => heard({ type: 'trouble', why: 'failed' }))
    return
  }
  settle(best)
}

async function settle(r) {
  const byItself = !!turn?.byItself
  turn = null
  put({ level: 0, text: r.text.trim() })
  if (r.did.some((d) => d.do === 'help')) {
    put({ phase: 'help' })
    return
  }
  if (byItself && (r.sure < SURE || !r.did.length)) {
    putAway() // people talk in cars, and it was not to the lights
    return
  }
  if (r.sure < SURE || !r.did.length) {
    haptics.error()
    missed = { text: r.text.trim(), all: r.all ?? [r.text.trim()], at: Date.now() }
    // while driving nothing is asked: it was not caught, and that is all
    put({ phase: 'unsure', choices: isCarShell() ? [] : r.choices, reply: isCarShell() ? 'Didn’t catch that' : '' })
    if (isCarShell()) closeSoon(MISSED_MS)
    return
  }
  if (r.lang) first = r.lang
  await perform(r)
}

/** Do it, say so, and put the sheet away. */
async function perform(r) {
  missed = null
  try {
    const told = await act(r.did)
    last = remember(r.did)
    haptics.success()
    const reply = [told, r.say].filter(Boolean).join(' · ')
    put({ phase: 'done', failed: false, reply })
    if (isCarShell()) carCall('say', reply)
    closeSoon(DONE_MS)
  } catch (err) {
    haptics.error()
    put({ phase: 'done', failed: true, reply: err?.message || 'That did not work' })
    closeSoon(MISSED_MS)
  }
}

function closeSoon(ms) {
  clearTimeout(timer)
  timer = setTimeout(() => put({ open: false, phase: 'ready' }), ms)
}

/** One of the things it might have been, tapped. It is remembered: next time it is done at once. */
export function pick(choice) {
  const text = voice().text
  perform(choice).then(() => {
    if (text && !choice.did.some((d) => ['undo', 'leave', 'nothing', 'help', 'music', 'power', 'surprise', 'cabin'].includes(d.do))) {
      usePhrasesStore.getState().teach(text, { ...lookNow(), at: 0 })
    }
  })
}

/** Typed instead of spoken. */
export function type(text) {
  if (!text.trim()) return
  clearTimeout(timer)
  put({ text })
  settle(understand(text, context()))
}

export function openVoice() {
  put({ open: true, phase: 'ready', text: '', reply: '', choices: [], why: null })
}

/** Ask Android to fetch a language for offline use (it asks the owner first). */
export async function fetchLanguage(lang) {
  await bridge().fetch(lang)
}

// Not understood, and then a look is chosen by hand: perhaps that is what was meant. Asked on the
// phone only, once, and only for a look (services/chosenLook.js keeps the choice itself).
let asking = null
useLightStore.subscribe((s, prev) => {
  if (s.lastManualAt === prev.lastManualAt || !missed || isCarShell()) return
  if (Date.now() - missed.at > TEACH_MS || !missed.text) {
    missed = null
    return
  }
  const { text, all } = missed
  clearTimeout(asking)
  asking = setTimeout(() => {
    missed = null
    if (!voice().open) put({ teach: { text, all, look: { ...lookNow(), at: 0 } } })
  }, 1500)
})

export function answerTeach(yes) {
  const t = voice().teach
  put({ teach: null })
  if (yes && t) for (const text of t.all) usePhrasesStore.getState().teach(text, t.look)
}

/** Test seam. */
export function _resetVoice() {
  native = null
  turn = null
  missed = null
  first = null
  last = remember([])
  clearTimeout(timer)
  clearTimeout(asking)
  useVoiceStore.setState({ open: false, phase: 'ready', text: '', reply: '', choices: [], why: null, can: null, teach: null, level: 0 })
}
