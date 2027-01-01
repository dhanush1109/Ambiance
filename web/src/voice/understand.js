import { ACTS, AMOUNTS, CABIN, AND, COLOURS, DESIGNS, EFFECTS, FILLER, FLASHING, IDEAS, LOOKS, NOT, OTHER, SAYINGS, THEMES, THINGS, ZONES } from './words'
import { MOODS } from '../data/moods'
import { hexToHsl, hslToHex } from '../engine/color'

/**
 * From what someone said to what the lights should do. English, Hindi and Hinglish, on the phone
 * itself, with no model and no internet: a vocabulary (words.js) and a few rules about how people
 * put such wishes. Pure, so every phrase can be a test (test/voice.test.js).
 *
 * It would rather ask than guess. A word it does not know counts against the rest, so talk that only
 * happens to have a colour in it ("call my brother about the red car") does nothing.
 *
 * The phone's own screens read wishes in Kotlin, rule for rule the same (android/.../voice/Understanding.kt, Words.kt):
 * what changes here changes there. scripts/voice-fixture.mjs writes down what the page makes of some thousands of
 * wishes, and UnderstandingTest.kt compares.
 */

// ------------------------------------------------------------------ text

const LETTER = { '\u0958': 'क', '\u0959': 'ख', '\u095a': 'ग', '\u095b': 'ज', '\u095c': 'ड', '\u095d': 'ढ', '\u095e': 'फ', '\u095f': 'य' }

/** Lower case, one way of writing each Hindi letter, no punctuation. */
export function normalise(text) {
  return String(text ?? '')
    .toLowerCase()
    .replace(/[\u0958-\u095f]/g, (c) => LETTER[c])
    .normalize('NFC')
    .replace(/\u093c/g, '') // nukta
    .replace(/\u0901/g, '\u0902') // chandrabindu, written either way
    .replace(/[\u0966-\u096f]/g, (d) => String(d.charCodeAt(0) - 0x0966))
    .replace(/['’`]/g, '')
    .replace(/%/g, ' percent ')
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, ' ')
    .trim()
}

// ------------------------------------------------------------ vocabulary

const HINDI = /[\u0900-\u097f]/

/** phrase → {type: id}: one word may mean several things, and the rest of the sentence decides. */
function buildWords() {
  const words = new Map()
  const add = (list, type, id) => {
    for (const w of list.split('|')) {
      const key = normalise(w)
      if (!key) continue
      if (!words.has(key)) words.set(key, {})
      const senses = words.get(key)
      if (!(type in senses)) senses[type] = id
    }
  }
  const addAll = (table, type, pick = (v) => v) => {
    for (const [id, v] of Object.entries(table)) add(pick(v), type, id)
  }
  addAll(SAYINGS, 'saying')
  addAll(COLOURS, 'colour', (v) => v[1])
  addAll(IDEAS, 'idea', (v) => v[4])
  addAll(ZONES, 'zone')
  addAll(ACTS, 'act')
  addAll(AMOUNTS, 'amount')
  addAll(THINGS, 'thing')
  addAll(DESIGNS, 'design')
  addAll(THEMES, 'theme')
  addAll(EFFECTS, 'effect', (v) => v[2])
  add(FLASHING, 'flashing', true)
  add(NOT, 'not', true)
  add(AND, 'and', true)
  add('also | too | bhi | same | same to same | भी | वही', 'also', true)
  add('more | aur | again | और | फिर से | phir se | even more', 'more', true)
  add('half | aadha | aadhi | adha | medium | आधा | आधी | मीडियम', 'half', true)
  add('percent | per cent | level | प्रतिशत | परसेंट | लेवल', 'unit', true)
  const numbers = ['zero | शून्य', 'one | एक नंबर', 'two | do number | दो नंबर', 'three | teen | तीन', 'four | chaar | char | चार', 'five | paanch | panch | पांच', 'six | chhe | chhah | छह | छः', 'seven | saat | सात', 'eight | aath | आठ', 'nine | nau | नौ']
  numbers.forEach((n, i) => add(n, 'number', i))
  for (const [n, w] of [[100, 'hundred | sau | सौ'], [50, 'fifty | pachas | पचास'], [70, 'seventy'], [80, 'eighty'], [30, 'thirty'], [20, 'twenty'], [10, 'ten | das | दस | टेन']]) add(w, 'number', n)
  // not a name made of words that have a meaning here anyway ("Bright White"): see read()
  for (const m of MOODS) if (!normalise(m.name).split(' ').every((w) => words.has(w))) add(m.name, 'look', m.id)
  addAll(LOOKS, 'look')
  add(FILLER, 'filler', true)
  // a mood by its first word alone, where that word means nothing else
  for (const m of MOODS) {
    const first = normalise(m.name).split(' ')[0]
    if (!words.has(first)) add(first, 'look', m.id)
  }
  return words
}

let WORDS = null
let LONGEST = 1
const vocabulary = () => {
  if (!WORDS) {
    WORDS = buildWords()
    LONGEST = Math.max(...[...WORDS.keys()].map((w) => w.split(' ').length))
  }
  return WORDS
}

/** How many letters differ, up to [max]; two swapped neighbours count as one. */
export function distance(a, b, max = 2) {
  if (Math.abs(a.length - b.length) > max) return max + 1
  let before = null
  let row = Array.from({ length: b.length + 1 }, (_, i) => i)
  for (let i = 1; i <= a.length; i += 1) {
    const next = [i]
    for (let j = 1; j <= b.length; j += 1) {
      const same = a[i - 1] === b[j - 1]
      next[j] = Math.min(row[j] + 1, next[j - 1] + 1, row[j - 1] + (same ? 0 : 1))
      if (before && a[i - 1] === b[j - 2] && a[i - 2] === b[j - 1]) next[j] = Math.min(next[j], before[j - 2] + 1)
    }
    before = row
    row = next
  }
  return row[b.length]
}

const OTHERS = new Set(OTHER.split('|').map(normalise))

/** The nearest known single words to one that is not known. */
function near(word, max) {
  const out = []
  if (OTHERS.has(word)) return out
  for (const [w, senses] of vocabulary()) {
    if (w.includes(' ') || senses.filler || w.length < 3 || HINDI.test(w) !== HINDI.test(word)) continue
    const d = distance(word, w, max)
    if (d <= max && d < w.length / 2) out.push([d, w, senses])
  }
  return out.sort((a, b) => a[0] - b[0] || b[1].length - a[1].length)
}

/** Hindi letters carry their vowels, so its words are shorter than they sound. */
const slack = (word) => {
  const n = HINDI.test(word) ? word.length + 1 : word.length
  return n >= 9 ? 2 : n >= 5 ? 1 : 0
}

function read(text, saved) {
  const words = vocabulary()
  const own = new Map((saved ?? []).map((s) => [normalise(s.name), s]).filter(([n]) => n))
  const all = normalise(text).split(' ').filter(Boolean)
  const tokens = []
  for (let i = 0; i < all.length; ) {
    let hit = null
    for (let n = Math.min(Math.max(LONGEST, 6), all.length - i); n > 0 && !hit; n -= 1) {
      const phrase = all.slice(i, i + n).join(' ')
      // the owner's own names for looks come before anything else they may mean
      if (own.has(phrase) && !(n === 1 && words.get(phrase)?.filler)) hit = { senses: { ...words.get(phrase), saved: own.get(phrase) }, text: phrase, n }
      else if (words.has(phrase)) hit = { senses: words.get(phrase), text: phrase, n }
    }
    if (!hit && /^\d+$/.test(all[i])) hit = { senses: { number: Number(all[i]) }, text: all[i], n: 1 }
    if (!hit) {
      const close = near(all[i], slack(all[i]))[0]
      hit = close ? { senses: close[2], text: all[i], n: 1, unsure: true } : { senses: {}, text: all[i], n: 1, unknown: true }
    }
    tokens.push(hit)
    i += hit.n
  }
  // "bright white", and only small words beside it, is the look of that name; "bright white and blue" is two colours
  const rest = tokens.filter((t) => !has(t, 'filler') && t.senses.act !== 'on').map((t) => t.text).join(' ')
  const named = !own.has(rest) && !words.has(rest) && MOODS.find((m) => normalise(m.name) === rest)
  return named ? [{ senses: { look: named.id }, text: rest, n: 2 }] : tokens
}

// --------------------------------------------------------------- meaning

const CONTENT = ['saying', 'colour', 'idea', 'zone', 'act', 'thing', 'effect', 'flashing', 'look', 'saved', 'design', 'theme']
const has = (t, type) => type in t.senses
const isContent = (t) => CONTENT.some((c) => has(t, c))
const clamp = (n) => Math.max(0, Math.min(9, Math.round(n)))
const newClause = () => ({ zones: [], colours: [], ideas: [], looks: [], effects: [], things: [], act: null, amount: 0, number: null, unit: false, percent: false, half: false, more: false, also: false, notColours: [], notIdeas: [], notAct: false, refused: false, isSo: false, moving: false, mode: false, sets: false, flashing: false, saying: null, designs: [], themes: [], text: [] })
const hasWish = (c) => !!(c.colours.length || c.ideas.length || c.looks.length || c.effects.length || c.act || c.saying || c.number !== null || c.half)

/** Told not to, these end. */
const SWITCHED = ['music', 'listen', 'drift', 'afterglow']
/** How it is, and not how it should be: "light kam hai", "kam lag rahi hai" by what follows the word ... */
const IT_IS = /^(?:(?:lag|aa|ho|लग|आ|हो) (?:raha|rahi|rahe|रहा|रही|रहे) )?(?:hai|hain|है|हैं)(?: |$)/
/** ... and "the light is very dim" by what leads up to it. */
const IS_IT = /(?:^| )(?:its|is|are)(?: (?:so|very|really|quite|still|a bit|a little))* (?:very )?(?:dark|dim|bright)$/
const MUCH = 'bahut | bohot | zyada | jyada | बहुत | ज्यादा'.split(' | ')
/** What puts a number to use ("10 kar do", "set it to 4"), and what it may be the number of ("make it two colours"). */
const SETS = 'set | make | put | kar | karo | kardo | karna | kijiye | rakho | rakh | कर | करो | करदो | करना | कीजिए | रखो | रख'.split(' | ')
const COUNTED = 'colour | colours | color | colors | tone | mood | mode | look | time | effect | effects | rang | रंग | कलर | मूड | मोड'.split(' | ')
/** "Party mode" is more than a light for a party. */
const MODE = ['mode', 'मोड']
const MOVING = 'effect | effects | animation | pattern | इफेक्ट | एनिमेशन'.split(' | ')

function clauses(tokens) {
  const texts = tokens.map((t) => t.text)
  const isSo = (i) => IT_IS.test(texts.slice(i + 1).join(' ')) || IS_IT.test(texts.slice(0, i + 1).join(' '))
  // English puts "not" before, Hindi after: "not green", "हरा नहीं"
  const negated = new Set()
  // "no music", "गाने के साथ मत चलाओ"
  const refused = new Set()
  tokens.forEach((t, i) => {
    if (!has(t, 'not')) return
    const skip = (from, step) => {
      let k = from
      while (tokens[k] && !isContent(tokens[k]) && !has(tokens[k], 'not')) k += step
      return k
    }
    const after = skip(i + 1, 1)
    const beforeIt = skip(i - 1, -1)
    const hindi = HINDI.test(t.text) || /^(nahi|nahin|nai|na|naa|mat|ke alawa)$/.test(t.text)
    const order = hindi ? (/^(mat|मत|बिना|bina)$/.test(t.text) ? [after, beforeIt] : [beforeIt, after]) : [after, beforeIt]
    for (const k of order) {
      const s = tokens[k]?.senses
      if (!s) continue
      if (s.colour || s.idea || s.act || s.effect) negated.add(k)
      else if (SWITCHED.includes(s.thing) || s.saying === 'musicOn' || s.saying === 'surprise') refused.add(k)
      else continue
      break
    }
  })
  // "too blue", "bahut neela hai": there is more of it than they like
  tokens.forEach((t, i) => {
    const much = texts[i - 1]
    if (has(t, 'colour') && (much === 'too' || (MUCH.includes(much) && IT_IS.test(texts.slice(i + 1).join(' '))))) negated.add(i)
  })

  const out = [newClause()]
  const last = () => out.at(-1)
  const next = () => { if (hasWish(last()) || last().zones.length) out.push(newClause()) }
  const wantsDesign = tokens.some((t) => ['design', 'afterglow'].includes(t.senses.thing))
  const wantsTheme = tokens.some((t) => t.senses.thing === 'theme')
  // a look the owner called "Red" is that look, but not in "front red and handles green"
  const partOfMore = tokens.some((t) => t.senses.zone) || tokens.filter((t) => t.senses.colour || t.senses.idea).length > 1

  tokens.forEach((t, i) => {
    const s = t.senses
    let c = last()
    if (MOVING.includes(t.text)) c.moving = true
    if (MODE.includes(t.text)) c.mode = true
    if (s.and && !s.more) { if (hasWish(c)) next(); return }
    if (s.not) return
    if (wantsDesign && s.design) { c.designs.push(s.design); return }
    if (wantsTheme && s.theme) { c.themes.push(s.theme); return }
    if (s.saying) { if (hasWish(c)) next(); c = last(); c.saying = s.saying; if (refused.has(i)) c.refused = true; return }
    if (s.zone) {
      // "aage laal | peeche neela", but "laal aage" is one wish
      if (c.zones.length && hasWish(c)) { next(); c = last() }
      if (!c.zones.includes(Number(s.zone))) c.zones.push(Number(s.zone))
      return
    }
    if (s.saved && !(partOfMore && (s.colour || s.idea))) { c.looks.push({ saved: s.saved }); return }
    if (s.look) { c.looks.push({ mood: s.look }); return }
    if (s.colour) {
      if (negated.has(i)) { c.notColours.push(s.colour); return }
      if (c.colours.length && c.zones.length) { next(); c = last() }
      c.colours.push(s.colour)
      return
    }
    // "bright" and "dark" and the like act on a colour or an idea beside them
    if (s.idea && !(s.act && !negated.has(i))) {
      if (negated.has(i)) c.notIdeas.push(s.idea)
      else c.ideas.push(s.idea)
      return
    }
    if (s.effect) { if (!negated.has(i)) c.effects.push(s.effect); else c.act = 'stop'; return }
    if (s.flashing) { c.flashing = true; return }
    if (s.act) {
      if (negated.has(i)) { c.notAct = true; return }
      if (!c.act || c.act === 'on' || ['undo', 'off', 'max', 'min'].includes(s.act)) {
        c.act = s.act
        c.isSo = isSo(i)
      }
      return
    }
    if (s.thing) { c.things.push(s.thing); if (refused.has(i)) c.refused = true; return }
    if (s.number !== undefined && !(s.filler && !tokens.some((x) => x.senses.unit || x.senses.thing === 'brightness'))) { c.number = s.number; return }
    if (s.unit) {
      const percent = /perc|per c|प्रति|पर/.test(t.text)
      if (percent) c.percent = true
      c.unit = c.unit || (percent ? 'percent' : 'level')
      return
    }
    if (s.half) { c.half = true; return }
    if (s.also) { c.also = true; return }
    if (s.more) { c.more = true; if (hasWish(c) && !['up', 'down'].includes(c.act)) next(); return }
    if (s.amount) c.amount = Math.max(c.amount, Number(s.amount))
  })
  // "10 kar do", "set it to 4", "aage 5 karo": how bright, when there is nothing else it could be the number of
  const sets = texts.some((w) => SETS.includes(w)) && tokens.every((t) => has(t, 'number') || has(t, 'zone') || (has(t, 'filler') && !COUNTED.includes(t.text)))
  if (sets) for (const c of out) c.sets = true
  return out.filter((c) => hasWish(c) || c.zones.length || c.things.length || c.more || c.also || c.notColours.length || c.notIdeas.length || c.notAct || c.flashing || c.designs.length || c.themes.length || c.amount)
}

const hueOf = (hex) => hexToHsl(hex)
const hueGap = (a, b) => {
  const d = Math.abs(a - b) % 360
  return Math.min(d, 360 - d)
}

/** [hex] moved out of the way of [colour], far enough to be called something else. */
function away(hex, colour) {
  const { h, s, l } = hueOf(hex)
  const bad = hueOf(COLOURS[colour][0])
  if (s < 12 || hueGap(h, bad.h) >= 35) return hex
  const up = ((h - bad.h + 540) % 360) - 180 >= 0
  return hslToHex((bad.h + (up ? 75 : -75) + 360) % 360, s, l)
}

const ideaLook = (id) => {
  const [z1, z2, b1, b2] = IDEAS[id]
  return { z1: { hex: z1, brightness: b1 }, z2: { hex: z2, brightness: b2 } }
}

const zoneName = { 1: 'front', 2: 'feet', 3: 'whole cabin' }
const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1)
const spoken = (id) => ({ warmwhite: 'warm white', sky: 'sky blue', navy: 'dark blue' })[id] ?? id

/**
 * @param {ReturnType<typeof clauses>} list
 * @param {{look?: object, last?: object, moods?: object[]}} ctx  look: {zones, mode}; last: what was done before
 */
function mean(list, ctx) {
  const did = []
  const say = []
  const add = (action, words) => { did.push(action); if (words) say.push(words) }
  const zonesNow = ctx.look?.zones ?? { 1: { hex: '#ffffff', brightness: 5 }, 2: { hex: '#ffffff', brightness: 5 } }

  const painted = (c) => c.colours.length + c.ideas.length > 0

  // "surprise me with something red" is no surprise
  if (list.some((c) => painted(c) || c.looks.length)) list = list.filter((c) => c.saying !== 'surprise' || painted(c) || c.looks.length)
  // two bare colours or ideas in one breath are for the two parts: "red and blue"
  const bare = list.filter((c) => !c.zones.length && painted(c))
  if (bare.length > 1 && !list.some((c) => c.zones.length && hasWish(c))) {
    bare[0].colours.push(...bare.slice(1).flatMap((c) => c.colours))
    bare[0].ideas.push(...bare.slice(1).flatMap((c) => c.ideas))
    for (const c of bare.slice(1)) {
      bare[0].act ??= c.act
      list.splice(list.indexOf(c), 1)
    }
  } else if (bare.length === 1 && list.length > 1) {
    // "blue in front and green": the one left over is the other part's
    const used = list.filter((c) => c !== bare[0] && painted(c)).flatMap((c) => c.zones)
    if (used.length === 1 && used[0] !== 3) bare[0].zones.push(3 - used[0])
  }

  for (const c of list) {
    const zone = c.zones.includes(3) || (c.zones.includes(1) && c.zones.includes(2)) ? 3 : c.zones[0]
    const at = zone && zone !== 3 ? `, ${zoneName[zone]}` : ''
    const thing = (t) => c.things.includes(t)
    const step = c.amount || 2
    const over = c.act === 'off' || c.act === 'stop'
    const music = (on) => add({ do: 'music', on }, on ? 'The lights follow the music' : 'The lights are yours again')
    const putOut = () => (zone && zone !== 3 ? add({ do: 'bright', zone, to: 0 }, `Off${at}`) : add({ do: 'power', on: false }, 'Lights off'))

    if (c.notAct) { add({ do: 'nothing' }, 'Left as it is'); continue }
    if (c.act === 'help') { add({ do: 'help' }); continue }
    if (c.act === 'undo') { add({ do: 'undo' }, 'Back to the look before'); continue }
    if (c.flashing) { add({ do: 'nothing' }, 'No flashing by voice: not while someone may be driving'); continue }
    if (c.designs.length) { add({ do: 'design', id: c.designs[0] }, 'Afterglow design changed'); continue }
    if (c.themes.length) { add({ do: 'theme', id: c.themes[0] }, 'Afterglow theme changed'); continue }
    if (c.saying === 'musicOn') { music(c.act !== 'off' && !c.refused); continue }
    if (c.saying === 'dimmer') { add({ do: 'bright', zone: zone ?? 3, by: -3 }, 'Dimmer' + at); continue }
    if (c.saying === 'brighter') { add({ do: 'bright', zone: zone ?? 3, by: 3 }, 'Brighter' + at); continue }

    // "turn off the blue light", "party mode off": no wish for blue, nor for a party
    if (c.act === 'off' && list.length === 1 && c.colours.length + c.ideas.length + c.looks.length === 1 && !c.effects.length && c.things.every((t) => t === 'lights')) {
      const [look] = c.looks
      if (c.colours.length || c.things.length) putOut()
      else if (ctx.look?.power === false) add({ do: 'nothing' }, 'Left as it is') // dark already
      else {
        const { z1, z2 } = look?.saved ?? (look ? MOODS.find((x) => x.id === look.mood) : ideaLook(c.ideas[0]))
        add({ do: 'leave', colours: [z1.hex.toLowerCase(), z2.hex.toLowerCase()] }, 'Back to the look before')
      }
      continue
    }

    if (c.looks.length) {
      const l = c.looks[0]
      if (l.saved) add({ do: 'saved', id: l.saved.id }, l.saved.name)
      else {
        const m = MOODS.find((x) => x.id === l.mood)
        add({ do: 'mood', id: m.id, zone: zone ?? 3 }, m.name + at)
      }
    }

    // colours and ideas, and what is not wanted
    const parts = [
      ...c.colours.map((id) => ({ hex: COLOURS[id][0], name: spoken(id) })),
      ...c.ideas.map((id) => ({ idea: id, name: id })),
    ]
    const louder = { up: 9, max: 9, down: 3, min: 1 }[c.act]
    const asked = c.number !== null || c.half
    const level = asked ? levelOf(c) : null
    // "party mode": all of the cabin, when nothing else is said of it
    const cabin = c.mode && list.length === 1 && c.ideas.length === 1 && parts.length === 1 && !c.looks.length && (zone ?? 3) === 3 && !asked &&
      !c.notColours.length && !c.notIdeas.length && (!c.act || c.act === 'on') && !c.things.length && !c.more && !c.also && !c.amount && CABIN[c.ideas[0]]
    if (cabin) { add({ do: 'cabin', id: cabin[0], idea: c.ideas[0] }, cabin[1]); continue }
    if (parts.length) {
      const put = (z, hex, brightness, name, of) => add({ do: 'colour', zone: z, hex: c.notColours.reduce(away, hex), ...(brightness == null ? null : { brightness: clamp(brightness) }), ...(of && !c.notColours.length ? { of } : null) }, name)
      const [a, b] = parts
      const tune = (n) => (level ?? (c.act === 'max' ? 9 : c.act === 'min' ? 1 : c.act === 'up' ? Math.min(9, n + 2) : c.act === 'down' ? Math.max(1, n - 2) : n))
      const front = (p) => (p.idea ? IDEAS[p.idea][0] : p.hex)
      if (b) {
        // two at once: the front has the first, the handles and feet the second
        put(1, front(a), a.idea ? tune(IDEAS[a.idea][2]) : level ?? louder, `Front ${a.name}`, a.idea ?? c.colours[0])
        put(2, front(b), b.idea ? tune(Math.max(2, IDEAS[b.idea][2] - 2)) : level ?? louder, `feet ${b.name}`, b.idea ?? c.colours[1])
      } else if (a.idea) {
        const l = ideaLook(a.idea)
        if (zone !== 2) put(1, l.z1.hex, tune(l.z1.brightness), cap(a.name) + at, a.idea)
        if (zone !== 1) put(2, l.z2.hex, tune(l.z2.brightness), zone === 2 ? cap(a.name) + at : null, a.idea)
      } else put(zone ?? 3, a.hex, level ?? louder, cap(a.name) + at, c.colours[0])
      continue
    }
    if (c.looks.length) {
      if (['up', 'down'].includes(c.act)) add({ do: 'bright', zone: zone ?? 3, by: c.act === 'up' ? step : -step })
      continue
    }

    if (c.notColours.length || c.notIdeas.length) {
      const bad = [...c.notColours, ...c.notIdeas.filter((i) => COLOURS[i])]
      let moved = false
      for (const z of zone && zone !== 3 ? [zone] : [1, 2]) {
        const hex = bad.reduce(away, zonesNow[z].hex)
        if (hex === zonesNow[z].hex) continue
        add({ do: 'colour', zone: z, hex })
        moved = true
      }
      if (moved) say.push(`Less ${spoken(bad[0])}`)
      else add({ do: 'nothing' }, `There is no ${spoken(bad[0] ?? 'such colour')} now`)
      continue
    }

    if (c.effects.length) {
      if (over) { add({ do: 'still' }, 'Still again'); continue }
      const [family, index, words] = EFFECTS[c.effects[0]]
      add({ do: 'effect', family, index, name: cap(words.split('|')[0].trim()) }, cap(c.effects[0]))
      continue
    }
    const off = over || c.refused
    if (c.saying === 'surprise') {
      if (c.refused) add({ do: 'nothing' }, 'Left as it is')
      else add({ do: 'surprise', zone: zone ?? 3 }) // act.js tells which look it was
      continue
    }
    if (thing('drift')) { add({ do: 'drift', on: !off }, off ? 'Still again' : 'Wandering'); continue }
    if (thing('afterglow') && !off) { add({ do: 'afterglow' }, 'Afterglow'); continue }
    if (thing('music') && !['up', 'down', 'max', 'min'].includes(c.act)) { music(!off); continue }
    if (thing('listen')) { add({ do: off ? 'still' : 'listen' }, off ? 'Still again' : 'The lights are listening'); continue }
    if (thing('afterglow')) { add({ do: 'nothing' }, 'Left as it is'); continue } // it has a screen of its own to be closed on

    // "effect band karo" is about the effect, not the light
    if (c.act === 'stop' || (c.act === 'off' && c.moving && !zone && !thing('lights'))) { add({ do: 'still' }, 'Still again'); continue }
    if (c.act === 'off') { putOut(); continue }
    // "light kam hai": they would have it otherwise
    const act = (c.isSo && { up: 'down', down: 'up', min: 'up' }[c.act]) || c.act
    const pace = { faster: 1, slower: -1, ...(thing('speed') ? { up: 1, down: -1, max: 5, min: -5 } : null) }[act]
    if (pace) { add({ do: 'speed', by: pace * (c.amount === 4 ? 2 : 1) }, pace > 0 ? 'Faster' : 'Slower'); continue }
    if (asked && (c.unit || c.act || thing('brightness') || thing('lights') || c.half || c.sets)) { add({ do: 'bright', zone: zone ?? 3, to: level }, `Brightness ${level}${at}`); continue }
    if (act === 'max' || act === 'min') { add({ do: 'bright', zone: zone ?? 3, to: act === 'max' ? 9 : 1 }, (act === 'max' ? 'Full brightness' : 'As dim as it goes') + at); continue }
    if (act === 'up' || act === 'down') { add({ do: 'bright', zone: zone ?? 3, by: act === 'up' ? step : -step }, (act === 'up' ? 'Brighter' : 'Dimmer') + at); continue }
    if (c.act === 'on') {
      // after "turn off the back lights" they have no brightness to come back with
      const dark = (zone && zone !== 3 ? [zone] : [1, 2]).every((z) => zonesNow[z].brightness === 0)
      add({ do: 'power', on: true }, dark ? `Lights on${at}` : 'Lights on')
      if (dark) add({ do: 'bright', zone: zone ?? 3, to: 5 })
      continue
    }

    // "a bit more", "the back too": more of what was just done
    const was = ctx.last
    if (zone && was?.colour) { add({ do: 'colour', zone, hex: was.colour }, cap(zoneName[zone]) + ' too'); continue }
    if ((c.more || c.amount) && was?.by) add({ do: 'bright', zone: zone ?? was.zone ?? 3, by: Math.sign(was.by) * step }, was.by > 0 ? 'Brighter' : 'Dimmer')
  }
  return { did, say: say.join(' · ') }
}

/** A brightness the way people say one: "5", "level 7", "50 percent", "half". "10" is all of it, but not in "level 10 percent", nor in "dim it to 10". */
function levelOf(c) {
  if (c.half) return 5
  const most = c.percent || (c.act === 'down' && !c.isSo) ? 9 : 10
  if (c.unit === 'percent' || c.number > most) return clamp((Math.min(100, c.number) / 100) * 9)
  return clamp(c.number)
}

// ------------------------------------------------------------- the whole

/** From here up it is done without asking; above MAYBE it is offered. */
export const SURE = 0.6
const MAYBE = 0.3

function understandOne(text, ctx) {
  const key = normalise(text)
  if (!key) return { sure: 0, did: [], say: '', text }
  const taught = ctx.taught?.[key]
  if (taught) return { sure: 1, did: [{ do: 'look', look: taught.look }], say: taught.say || cap(String(text).trim()), text }
  const tokens = read(text, ctx.saved)
  const known = tokens.filter((t) => !t.unknown && !(has(t, 'filler') && !isContent(t)))
  const unknown = tokens.filter((t) => t.unknown).length
  const { did, say } = mean(clauses(tokens), ctx)
  const weight = known.reduce((n, t) => n + (t.unsure ? 0.7 : 1) * (t.n > 1 ? 1.5 : 1), 0)
  // each word it has never heard counts as much as one it knows, and a little more
  const sure = did.length ? weight / (weight + unknown * 1.2 + (tokens.some((t) => t.unsure) ? 0.25 : 0)) : 0
  return { sure, did, say, text, tokens }
}

/**
 * @param {string|string[]} heard  what was said, or the recogniser's guesses at it, best first
 * @param {{look?: object, last?: object, saved?: Array<{id: string, name: string, z1: {hex: string}, z2: {hex: string}}>, taught?: object}} [ctx]
 * @returns {{sure: number, did: object[], say: string, text: string, choices: Array<{did: object[], say: string}>}}
 */
export function understand(heard, ctx = {}) {
  const guesses = [heard].flat().filter(Boolean)
  let best = { sure: 0, did: [], say: '', text: guesses[0] ?? '' }
  guesses.forEach((g, i) => {
    const r = understandOne(g, ctx)
    r.rank = r.sure - i * 0.04 // a later guess has to make clearly more sense
    if (r.did.length && r.rank > (best.rank ?? 0)) best = r
  })
  const choices = best.sure >= SURE ? [] : guessAt(best.did.length ? best : understandOne(guesses[0] ?? '', ctx), ctx)
  return { sure: best.sure, did: best.did, say: best.say, text: best.text, choices }
}

/** Up to three things it might have been. */
function guessAt(r, ctx) {
  const out = []
  const offer = (c) => { if (c.did.length && c.say && !out.some((o) => o.say === c.say) && out.length < 3) out.push({ did: c.did, say: c.say }) }
  if (r.did.length && r.sure >= MAYBE && r.did.some((d) => d.do !== 'nothing')) offer(r)
  // talk that has little to do with the lights gets no suggestions either
  const strange = (r.tokens ?? []).filter((x) => x.unknown)
  if (strange.length > 2 || strange.length > (r.tokens ?? []).length / 2) return out
  for (const t of strange.filter((x) => x.text.length > 3)) {
    for (const [, w] of near(t.text, t.text.length >= 7 ? 2 : 1).slice(0, 3)) offer(understandOne(w, ctx))
  }
  return out
}

/** What of [did] a next wish can build on ("a bit more", "the back too"). */
export function remember(did) {
  const colour = [...did].reverse().find((d) => d.do === 'colour')
  const bright = [...did].reverse().find((d) => d.do === 'bright' && d.by)
  return { colour: colour?.hex ?? null, by: bright?.by ?? 0, zone: bright?.zone }
}
