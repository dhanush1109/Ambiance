/**
 * What the page makes of some thousands of wishes, for the phone's own reading of them to be compared with
 * (android/.../voice/Understanding.kt, in UnderstandingTest.kt). The car's screen is the page, the phone's is not, and both
 * must take the same words the same way.
 *
 *   node scripts/voice-fixture.mjs      after a change to src/voice/, src/data/moods.js or the phrases in src/test/voice.test.js
 *
 * src/test/voiceFixture.test.js fails if the file is stale. Nothing here is left to chance: the same sources give the same file.
 */
import { readFileSync, writeFileSync } from 'node:fs'
import { registerHooks } from 'node:module'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

// The page's modules name each other without ".js", which Vite allows and Node does not
registerHooks({
  resolve: (name, context, next) => next(/^\.\.?\/(.*\/)?[^./]+$/.test(name) ? `${name}.js` : name, context),
})
const { distance, normalise, remember, understand } = await import('../src/voice/understand.js')
// by name: Node and Vite list what a module holds in orders of their own
const words = Object.fromEntries(Object.entries(await import('../src/voice/words.js')).sort(([a], [b]) => (a < b ? -1 : 1)))
const { MOODS } = await import('../src/data/moods.js')

const here = dirname(fileURLToPath(import.meta.url))
const source = (path) => readFileSync(resolve(here, '../src', path), 'utf8').replace(/\r\n/g, '\n')
export const FIXTURE_PATH = resolve(here, '../android/app/src/test/resources/voice/wishes-as-the-page-reads-them.json')

// ---------------------------------------------------------------- what is known as a wish is read

const show = (hex1, brightness1, hex2, brightness2, more) => ({
  power: true,
  zones: { 1: { hex: hex1, brightness: brightness1 }, 2: { hex: hex2, brightness: brightness2 } },
  mode: null,
  moodId: null,
  speed: 3,
  ...more,
})
const saved = (...names) => names.map((name, i) => ({ id: `f${i + 1}`, name, z1: { hex: `#0A0B${i}0`, brightness: 6 }, z2: { hex: `#0c0d${i}0`, brightness: 3 } }))
const taught = (...phrases) => Object.fromEntries(phrases.map(([text, look, say = text]) => [normalise(text), { look, say }]))
const none = remember([])

const CONTEXTS = [
  // nothing yet
  {},
  // as in voice.test.js
  { look: show('#12e060', 5, '#1c55ff', 3), last: none, saved: saved('Papa ka mood', 'Red', 'Goa trip'), taught: {} },
  // just after "front red"; the owner's names for looks mean something else as well
  {
    look: show('#ff1a2e', 6, '#8a2bff', 2, { moodId: 'velvet-hour' }),
    last: remember([{ do: 'colour', zone: 1, hex: '#ff1a2e' }]),
    saved: saved('Blue Night', 'Party', 'पापा का मूड', 'The', 'Velvet Hour', '!!!', '7', 'नीला', 'My very own look for the long way home'),
    taught: taught(
      ['nanis house', show('#010203', 4, '#040506', 2)],
      ['नानी का घर', show('#010203', 4, '#040506', 2)],
      ['warm', show('#ffaa00', 3, '#aa5500', 1, { mode: { family: 'rgb', index: 25, name: 'Breathing' }, speed: 5 })],
      ['purple', show('#000001', 1, '#000002', 0, { power: false, moodId: 'ash-rose', speed: 1 }), ''],
    ),
  },
  // just after "dim the front"
  { look: show('#d8a02a', 1, '#ffffff', 9, { mode: { family: 'rgb', index: 1, name: 'Rainbow' } }), last: remember([{ do: 'bright', zone: 1, by: -2 }]), saved: [], taught: {} },
  // just after "brighter", with colours that are not quite those that have names
  { look: show('#A08070', 5, '#ff4400', 5), last: remember([{ do: 'colour', zone: 2, hex: '#ff4400' }, { do: 'bright', zone: 3, by: 3 }]), saved: saved('Look 1', 'aage'), taught: {} },
  // just after "turn off the back lights"
  { look: show('#12e060', 5, '#1c55ff', 0), last: remember([{ do: 'bright', zone: 2, to: 0 }]), saved: [], taught: {} },
  // in the dark, after a party
  { look: show('#ff1fb0', 9, '#2b3cff', 7, { power: false }), last: none, saved: saved('Goa trip'), taught: {} },
]

// ---------------------------------------------------------------- what is said

/** Always the same numbers, 0–1. */
function dice(seed) {
  let a = seed
  return () => {
    a = (a + 0x6d2b79f5) | 0
    let t = Math.imul(a ^ (a >>> 15), 1 | a)
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296
  }
}

const list = (s) => s.split('|').map((w) => w.trim()).filter(Boolean)
const texts = (table) => (typeof table === 'string' ? list(table) : Object.values(table).flatMap((v) => list(Array.isArray(v) ? v.at(-1) : v)))
/** Everything in quotes: the phrases, and a few things that are none and do no harm. */
const quoted = (text) => [...text.matchAll(/'((?:[^'\\\n]|\\.)+)'/g)].map((m) => m[1].replaceAll("\\'", "'"))

const VOCABULARY = {
  ...Object.fromEntries(Object.entries(words).map(([name, table]) => [name, texts(table)])),
  MOODS: MOODS.map((m) => m.name.toLowerCase()),
  // the short lists that are written in understand.js itself
  SMALL: quoted(source('voice/understand.js')).filter((s) => s.includes(' | ')).flatMap(list),
}
/** What the page's own tests say to it, and what its sheet says one could say. */
const TESTED = [...new Set(quoted([
  source('test/voice.test.js'), source('test/paintIt.test.js'), source('components/VoiceSheet.jsx').match(/const EXAMPLES = .*/)[0],
].join('\n')))]

const SAID = {
  POLITE: ['please', 'can you', 'could you please', 'i want', 'hey', 'ok', 'lets have', 'zara', 'plz', 'bhai', 'मुझे', 'प्लीज', 'just'],
  MAKE: ['make it', 'turn it', 'set the lights to', 'paint it', 'change the colour to', 'put on', 'give me', 'go', 'show me', 'light', 'लाइट', 'gaadi'],
  TAIL: ['please', 'karo', 'kar do', 'lagao', 'wala mood', 'mode', 'yaar', 'bro', 'कर दो', 'करो', 'लगाओ', 'वाला मूड', 'now', 'effect', 'light'],
  IN: ['in the', 'at the', 'on the', 'to the', 'by the', 'for the', 'me', 'mein', 'में', 'ki', 'की', ''],
  JOIN: ['and', 'then', 'with', 'plus', 'aur', 'phir', 'और', 'फिर', ',', ';', 'but', 'or'],
  NOT: ['not', 'dont', 'no', 'without', 'less', 'nahi', 'mat', 'नहीं', 'मत', 'बिना', 'never', 'anything but'],
  LEVEL: ['5', '7', '0', '9', '10', '12', '50', '99', '100', '250', '५', '७०', '३०', 'four', 'saat', 'पांच', 'fifty', 'pachas', 'half', 'aadha', 'आधी', '0.5', '3000000000000000000000'],
  UNIT: ['percent', '%', 'per cent', 'level', 'लेवल', 'प्रतिशत', 'परसेंट', 'brightness', ''],
  STRANGE: [
    'brother', 'weather', 'airport', 'seven oclock', 'biryani', 'kal', 'mausam', 'office', 'zxcv', 'wqrt', 'table', 'mummy', 'phone', 'tomorrow', 'cricket', 'petrol',
    'मौसम', 'दफ्तर', 'कल', 'खाना', 'मम्मी', 'क्रिकेट', 'पेट्रोल', 'शनिवार', 'lamb', 'grand', 'windw', 'bleh', 'orangish', 'purplish', 'bluey', 'dimly', 'तेजाब', 'नीलम',
  ],
}

/** Sentences by the kind of word in each place. A name in capitals is one of the lists above, the rest is said as it is. */
const SHAPES = [
  'MAKE COLOURS', 'POLITE MAKE COLOURS', 'COLOURS TAIL', 'POLITE COLOURS TAIL', 'ZONES COLOURS TAIL', 'COLOURS IN ZONES', 'COLOURS IN ZONES JOIN COLOURS IN ZONES',
  'ZONES COLOURS JOIN ZONES COLOURS', 'COLOURS JOIN COLOURS', 'COLOURS COLOURS', 'COLOURS JOIN COLOURS JOIN COLOURS', 'COLOURS IN ZONES JOIN COLOURS', 'ZONES COLOURS ZONES COLOURS',
  'ACTS COLOURS', 'COLOURS JOIN ACTS', 'COLOURS at LEVEL UNIT', 'COLOURS LEVEL', 'AMOUNTS COLOURS', 'more COLOURS',
  'MAKE IDEAS', 'IDEAS TAIL', 'POLITE IDEAS TAIL', 'IDEAS JOIN IDEAS', 'IDEAS by the IDEAS', 'IDEAS IN ZONES', 'IDEAS but NOT COLOURS', 'ACTS IDEAS', 'IDEAS LEVEL UNIT', 'COLOURS JOIN IDEAS',
  'ACTS', 'ACTS the lights', 'ACTS IN ZONES', 'ZONES ACTS', 'ZONES ki light ACTS', 'AMOUNTS ACTS', 'AMOUNTS ACTS TAIL', 'ZONES AMOUNTS ACTS', 'ACTS ZONES JOIN ACTS ZONES', 'ACTS JOIN ACTS',
  'NOT COLOURS', 'COLOURS NOT', 'NOT IDEAS', 'NOT ACTS', 'ACTS NOT TAIL', 'NOT ACTS THINGS', 'COLOURS NOT COLOURS', 'ZONES NOT COLOURS', 'NOT EFFECTS', 'NOT THINGS', 'NOT too ACTS',
  'brightness LEVEL UNIT', 'LEVEL UNIT', 'level LEVEL', 'ZONES brightness LEVEL', 'ZONES LEVEL UNIT', 'set brightness to LEVEL', 'रोशनी LEVEL करो', 'lights LEVEL UNIT IN ZONES',
  'THINGS', 'THINGS ACTS', 'ACTS THINGS', 'ACTS the THINGS', 'THINGS TAIL', 'THINGS JOIN COLOURS', 'THINGS LEVEL', 'SAYINGS', 'SAYINGS ACTS', 'SAYINGS IN ZONES', 'SAYINGS JOIN COLOURS',
  'DESIGNS THINGS', 'THINGS DESIGNS', 'DESIGNS design', 'afterglow DESIGNS', 'THEMES theme', 'theme THEMES', 'DESIGNS', 'THEMES',
  'EFFECTS', 'EFFECTS effect', 'ACTS EFFECTS', 'EFFECTS ACTS', 'EFFECTS JOIN ACTS', 'FLASHING', 'COLOURS FLASHING', 'MAKE MOODS', 'MOODS IN ZONES', 'MOODS ACTS', 'MOODS', 'MOODS JOIN COLOURS',
  'light ACTS hai', 'ZONES AMOUNTS ACTS hai', 'ACTS lag rahi hai', 'its ACTS', 'the light is AMOUNTS ACTS', 'too COLOURS', 'bahut COLOURS hai', 'IDEAS aa rahi hai', 'IDEAS but NOT too bright',
  'LEVEL kar do', 'set it to LEVEL', 'level LEVEL UNIT', 'brightness level LEVEL UNIT', 'dim it to LEVEL', 'COLOURS level LEVEL UNIT', 'ZONES LEVEL karo', 'LEVEL पर कर दो', 'make it LEVEL colours', 'speed ACTS', 'ACTS the speed', 'speed LEVEL karo', 'effect ACTS', 'ACTS the animation',
  'IDEAS mode off', 'MOODS mode off', 'goa trip off', 'THINGS ko band karo', 'start THINGS', 'its IDEAS in here', 'bahut IDEAS hai', 'COLOURS light band karo', 'turn off the COLOURS IN ZONES', 'ZONES light on karo', 'NOT SAYINGS', 'COLOURS JOIN NOT THINGS', 'SAYINGS NOT', 'OTHER', 'OTHER COLOURS',
  'SMALL', 'SMALL SMALL', 'ZONES SMALL', 'AMOUNTS SMALL', 'SMALL ZONES', 'the ZONES too', 'a bit more', 'ZONES bhi', 'AMOUNTS more ZONES', 'SMALL ACTS', 'SMALL COLOURS',
  'STRANGE COLOURS', 'COLOURS STRANGE STRANGE', 'STRANGE ACTS', 'STRANGE', 'STRANGE STRANGE THINGS', 'IDEAS STRANGE', 'POLITE STRANGE COLOURS IN ZONES',
  'papa ka mood', 'red JOIN COLOURS', 'blue night IN ZONES', 'goa trip JOIN ACTS', 'ZONES party', 'nanis house', 'nanis house TAIL', 'warm', 'warm ZONES', 'purple', 'purple ACTS', 'the', 'नीला TAIL',
  'velvet hour', 'my very own look for the long way home', 'my very own look for the long way', '7', 'brightness 7', 'look 1', 'aage COLOURS', 'aage',
]

/** [count] wishes, each with the number of its context: [context, said]. */
function* made(count, seed) {
  const roll = dice(seed)
  const one = (from) => from[Math.floor(roll() * from.length)]
  const lists = { ...VOCABULARY, ...SAID }
  const anyList = Object.keys(VOCABULARY)
  const letters = [...'abcdefghijklmnopqrstuvwxyz']
  const signs = [...'ािीुूेैोौंक्रतनल']

  /** One letter wrong, the way fingers and recognisers get them wrong. */
  const slip = (text) => {
    const at = Math.floor(roll() * text.length)
    const c = /[\u0900-\u097f]/.test(text) ? one(signs) : one(letters)
    switch (Math.floor(roll() * 5)) {
      case 0: return text.slice(0, at) + text.slice(at + 1)
      case 1: return text.slice(0, at) + text[at] + text.slice(at)
      case 2: return text.slice(0, at) + (text[at + 1] ?? '') + (text[at] ?? '') + text.slice(at + 2)
      case 3: return text.slice(0, at) + c + text.slice(at + 1)
      default: return text.slice(0, at) + c + text.slice(at)
    }
  }
  const dress = (text) => {
    switch (Math.floor(roll() * 24)) {
      case 0: return text.toUpperCase()
      case 1: return text.charAt(0).toUpperCase() + text.slice(1) + one(['.', '!', '?', '…', ' :)', ' 🙂', '।'])
      case 2: return `  ${text.replace(/ /g, '  ')} `
      case 3: return text.replace(/ /g, one([', ', ' - ', '\u00a0', '\u200d ', '/', '\n']))
      case 4: return text.normalize('NFD')
      default: return text
    }
  }
  const shaped = () => one(SHAPES).split(' ').map((w) => (lists[w] ? one(lists[w]) : w)).filter(Boolean).join(' ')
  /** Any words at all, in any order. */
  const soup = () => Array.from({ length: 1 + Math.floor(roll() * 6) }, () => (roll() < 0.12 ? one(SAID.STRANGE) : one(lists[one(anyList)]))).join(' ')
  const phrase = () => {
    let text = roll() < 0.72 ? shaped() : soup()
    while (roll() < 0.22 && text) text = slip(text)
    return dress(text)
  }

  for (let i = 0; i < count; i += 1) {
    const guesses = roll() < 0.06 ? Array.from({ length: 2 + Math.floor(roll() * 4) }, phrase) : phrase()
    yield [Math.floor(roll() * CONTEXTS.length), guesses]
  }
}

function* everything(count, seed) {
  for (const w of Object.values(VOCABULARY).flat()) yield [0, w]
  for (const c of [1, 2, 4, 5, 6]) for (const t of TESTED) yield [c, t]
  yield* made(count, seed)
}

// ---------------------------------------------------------------- and what comes of it

const lookLine = ({ power, zones, mode, moodId, speed }) =>
  [power ? 'on' : 'off', zones[1].hex, zones[1].brightness, zones[2].hex, zones[2].brightness, mode ? `${mode.family}/${mode.index}/${mode.name}` : '-', moodId ?? '-', speed ?? '-'].join(' ')

/** An action in a line. UnderstandingTest.kt writes its own in the same way. */
function line(d) {
  switch (d.do) {
    case 'colour': return `colour ${d.zone} ${d.hex} ${d.brightness ?? '-'} ${d.of ?? '-'}`
    case 'bright': return `bright ${d.zone} ${d.to != null ? `to ${d.to}` : `by ${d.by}`}`
    case 'power': case 'music': case 'drift': return `${d.do} ${d.on ? 'on' : 'off'}`
    case 'mood': return `mood ${d.id} ${d.zone}`
    case 'surprise': return `surprise ${d.zone}`
    case 'leave': return `leave ${d.colours.join(' ')}`
    case 'saved': case 'design': case 'theme': case 'cabin': return `${d.do} ${d.id}`
    case 'look': return `look ${lookLine(d.look)}`
    case 'effect': return `effect ${d.family} ${d.index} ${d.name}`
    case 'speed': return `speed ${d.by}`
    case 'listen': case 'still': case 'afterglow': case 'undo': case 'nothing': case 'help': return d.do
    default: throw new Error(`An action this does not know: ${d.do}`)
  }
}
const lines = (did) => did.map(line).join(' + ')

/** [context, said, how sure, what is said of it, what is done, [[a choice, what it does]]] */
export function* cases(count, seed) {
  const seen = new Set()
  for (const [context, said] of everything(count, seed)) {
    const key = JSON.stringify([context, said])
    if (seen.has(key)) continue
    seen.add(key)
    const r = understand(said, CONTEXTS[context])
    yield [context, said, r.sure, r.say, lines(r.did), ...(r.choices.length ? [r.choices.map((c) => [c.say, lines(c.did)])] : [])]
  }
}

const ODD = [
  '', ' ', '   \n', '...', '50%', '५०%', 'Nani’s house!', "nani's house", 'rock`n`roll', 'ज़्यादा, बढ़ा दो!', 'पाँच', 'पांच', 'क़ ख़ ग़ ज़ ड़ ढ़ फ़ य़', '\u0958\u0959\u095a\u095b\u095c\u095d\u095e\u095f', 'ऩ ऱ ऴ', '\u0928\u093c',
  'क्‍या', 'क्\u200cया', 'प्\u200dयार', 'ÀÉÎ', 'e\u0301te\u0301', 'İstanbul', 'STRASSE straße', 'ΣΑΣ', 'ﬁre', '５０', '٥٠', '𝐁𝐥𝐮𝐞', '😀 blue 😀', 'a\u0000b', 'बत्ती\u0964 बंद', 'x²', 'Ⅷ', '½', 'ₓ', '\ud83d', 'blue\ufeff', '\u0085blue',
]

export function fixture() {
  const roll = dice(11)
  const all = Object.values(VOCABULARY).flat().map(normalise)
  const one = () => all[Math.floor(roll() * all.length)]
  const pairs = [['blue', 'bleu'], ['romantic', 'romantik'], ['red', 'romantic'], ['', 'ab'], ['ab', ''], ['', ''], ['ab', 'ba'], ['abcd', 'badc'], ['नीला', 'नीली']]
  for (let i = 0; i < 400; i += 1) {
    const a = one()
    pairs.push([a, roll() < 0.5 ? one() : a.slice(1) + a.slice(0, 1)])
  }
  const rows = (name, of) => `"${name}": [\n${of.map((row) => JSON.stringify(row)).join(',\n')}\n]`
  return `{
"about": "Written by web/scripts/voice-fixture.mjs from the page's own src/voice. Do not edit.",
"words": ${JSON.stringify(words)},
"moods": ${JSON.stringify(Object.fromEntries(MOODS.map((m) => [m.id, [m.name, m.z1.hex, m.z2.hex]])))},
${rows('contexts', CONTEXTS)},
${rows('normalised', [...ODD, ...new Set(TESTED)].map((t) => [t, normalise(t)]))},
${rows('distances', pairs.map(([a, b], i) => [a, b, i % 4, distance(a, b, i % 4)]))},
${rows('cases', [...cases(7000, 7)])}
}
`
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const text = fixture()
  writeFileSync(FIXTURE_PATH, text)
  console.log(`${JSON.parse(text).cases.length} wishes, ${Math.round(Buffer.byteLength(text) / 1024)} KB`)
}
