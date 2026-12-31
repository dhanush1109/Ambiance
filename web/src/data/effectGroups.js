import { FAMILIES, modesFor } from '../protocol/catalog.js'
import { motionFor } from './effectGradients.js'

/**
 * The controller's 199 effects, the way a person looks for one: by how it feels, then by colour.
 *
 * The controller sorts them by where they sit in its own menus ("RGB", "Magic Dazzle") and names them
 * for its engineers ("Cyan Yellow Purple Extension"). None of that is on the Effects page any more.
 * Nothing is left out either: every effect is in exactly one group (test/effects.test.jsx). The
 * controller's own name still travels with an effect into the store, the car's menus and saved looks.
 */

const COLOURS = [
  ['red', 'red'], ['orange', 'orange'], ['yellow', 'yellow'], ['green', 'green'], ['cyan', 'aqua'],
  ['blue', 'blue'], ['purple', 'purple'], ['pink', 'pink'], ['white', 'white'],
]
const SAY = new Map(COLOURS)
const ALL_COLOURS = /\b(colou?rful|rainbow|(multi|six|seven) colou?r|colou?r)\b/

/** What the effect does, in a word anyone knows. The first that matches wins. */
const MOVES = [
  ['magic flowing', 'glide'], ['dynamic shadow', 'shimmer'], ['light shadow', 'glow'], ['open close', 'open & close'],
  ['breathing', 'breathing'], ['flash', 'flash'], ['jump', 'jump'], ['chasing', 'chase'], ['trail', 'trail'],
  ['curtain', 'curtain'], ['closing', 'close-in'], ['welcome', 'welcome'], ['wave', 'wave'], ['flow', 'flow'],
  ['gradient', 'fade'], ['fantasy', 'dream'], ['transition', 'blend'], ['stacking', 'build-up'],
  ['spectrum', 'bars'], ['extension', 'stretch'], ['column', 'columns'], ['contraction', 'squeeze'], ['rhythm', 'beat'],
]

const plain = (name) => String(name ?? '').toLowerCase().replace(/[^a-z0-9]+/g, ' ').trim()

/** The colours in an effect, as the filter knows them. An effect in every colour has them all. */
export function coloursIn(name) {
  const words = plain(name).split(' ')
  if (words.includes('rgb')) return ['red', 'green', 'blue']
  const named = [...new Set(words.filter((w) => SAY.has(w)))]
  return ALL_COLOURS.test(plain(name)) ? COLOURS.map(([c]) => c) : named
}

/** "Cyan Yellow Purple Extension" → "Aqua, yellow & purple stretch". Unknown names come back as they are. */
export function friendlyName(name) {
  const p = plain(name)
  const move = MOVES.find(([m]) => p.includes(m))
  if (!move) return String(name ?? '')
  const words = p.split(' ')
  const named = words.includes('rgb') ? ['red', 'green', 'blue'] : [...new Set(words.filter((w) => SAY.has(w)))].map((w) => SAY.get(w))
  const colours = ALL_COLOURS.test(p) && !words.includes('rgb')
    ? ['rainbow', ...named].join(' & ') // "Six-color Transition Red": the rainbow, from red
    : named.length > 1 ? `${named.slice(0, -1).join(', ')} & ${named.at(-1)}` : named[0] ?? ''
  const said = `${colours} ${move[1]}`.trim()
  return said[0].toUpperCase() + said.slice(1)
}

const CALM = new Set(['gradient', 'fantasy', 'transition', 'breathing', 'dynamic shadow', 'light shadow', 'open close'])
const LIVELY = new Set(['jump', 'flash', 'stacking'])

function groupOf(family, name) {
  if (family === 'music') return 'music'
  const move = MOVES.find(([m]) => plain(name).includes(m))?.[0]
  if (LIVELY.has(move)) return 'party'
  return CALM.has(move) ? 'calm' : 'flowing'
}

/** Shown first: a varied handful, so nobody has to go through sixty. `family:index`, best first. */
const PICKS = {
  calm: ['rgb:1', 'shadow:48', 'shadow:43', 'shadow:56', 'shadow:2', 'shadow:27', 'shadow:33', 'rgb:30'],
  flowing: ['dazzle:1', 'dazzle:53', 'dazzle:4', 'dazzle:7', 'dazzle:63', 'dazzle:21', 'dazzle:28', 'dazzle:36'],
  party: ['dazzle:43', 'dazzle:46', 'shadow:57', 'dazzle:49', 'rgb:13', 'shadow:58', 'dazzle:48', 'rgb:24'],
  music: ['music:1', 'music:36', 'music:16', 'music:18', 'music:24', 'music:40', 'music:34', 'music:14'],
}
export const FIRST = 8

const TITLES = [
  ['calm', 'Calm', 'Slow and gentle.'],
  ['flowing', 'Flowing', 'Light that travels around the cabin.'],
  ['party', 'Party', 'Quick changes and flashes. Best when parked.'],
  ['music', 'Music', 'Moves with any sound in the car.'],
]

export const GROUPS = (() => {
  const all = FAMILIES.flatMap(({ key: family }) => modesFor(family).map((m) => ({ ...m, family, id: `${family}:${m.index}` })))
  return TITLES.map(([key, title, about]) => {
    const mine = all.filter((e) => groupOf(e.family, e.name) === key)
    const place = new Map(PICKS[key].map((id, i) => [id, i]))
    mine.sort((a, b) => (place.get(a.id) ?? 99) - (place.get(b.id) ?? 99))
    const times = new Map()
    return {
      key,
      title,
      about,
      effects: mine.map((e) => {
        const said = friendlyName(e.name)
        const n = (times.get(said) ?? 0) + 1
        times.set(said, n)
        return { ...e, label: n > 1 ? `${said} ${n}` : said, colours: coloursIn(e.name), motion: motionFor(e.name) }
      }),
    }
  })
})()

const LABELS = new Map(GROUPS.flatMap((g) => g.effects.map((e) => [e.id, { label: e.label, group: g.key }])))

/** What the page calls an effect that is running, whoever started it. */
export const labelFor = (mode) => (mode ? LABELS.get(`${mode.family}:${mode.index}`)?.label ?? friendlyName(mode.name) : '')
export const groupFor = (mode) => (mode ? LABELS.get(`${mode.family}:${mode.index}`)?.group ?? (mode.family === 'mic' ? 'music' : null) : null)

/** The colour filter. Aqua goes with blue and pink with purple: eight dots, each a full thumb wide. */
export const SHADES = [
  { key: 'any', name: 'Any colour' },
  { key: 'red', name: 'Red', hex: '#ff2d2d', has: ['red'] },
  { key: 'orange', name: 'Orange', hex: '#ff8a2b', has: ['orange'] },
  { key: 'yellow', name: 'Yellow', hex: '#ffd426', has: ['yellow'] },
  { key: 'green', name: 'Green', hex: '#26e06b', has: ['green'] },
  { key: 'blue', name: 'Blue', hex: '#2e6bff', has: ['blue', 'cyan'] },
  { key: 'purple', name: 'Purple', hex: '#a855f7', has: ['purple', 'pink'] },
  { key: 'white', name: 'White', hex: '#f2f5fa', has: ['white'] },
]

/** The effects with this colour. One in every colour is not a blue one. */
export function inShade(effects, key) {
  const shade = SHADES.find((s) => s.key === key)
  if (!shade?.has) return effects
  return effects
    .filter((e) => e.colours.length < COLOURS.length && shade.has.some((c) => e.colours.includes(c)))
    .sort((a, b) => a.colours.length - b.colours.length) // "blue": the ones that are only blue first
}
