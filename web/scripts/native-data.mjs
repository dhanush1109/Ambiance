/**
 * What version 2's screens offer, taken from the page's own lists, so that the phone and the car's page
 * can never name or colour a look differently. Writes android/app/src/main/assets/ambiance.json.
 *
 *   node scripts/native-data.mjs
 *
 * The commands themselves stay in car-catalog.json (scripts/car-catalog.mjs).
 */
import { writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { MOODS } from '../src/data/moods.js'
import { COLOR_PRESETS, CAR_EXTRA_COLORS } from '../src/data/colorPresets.js'
import { GROUPS, SHADES, FIRST } from '../src/data/effectGroups.js'
import { colorsFor } from '../src/data/effectGradients.js'

const out = {
  about: 'Written by web/scripts/native-data.mjs from the page. Do not edit by hand.',
  moods: MOODS.map(({ id, name, subtitle, z1, z2, tags }) => ({ id, name, about: subtitle, front: z1, feet: z2, tags })),
  colours: [...COLOR_PRESETS, ...CAR_EXTRA_COLORS].map(([name, hex]) => ({ name, hex })),
  shades: SHADES.map(({ key, name, hex, has }) => ({ key, name, hex: hex ?? null, has: has ?? [] })),
  first: FIRST,
  groups: GROUPS.map((g) => ({
    key: g.key,
    title: g.title,
    about: g.about,
    effects: g.effects.map((e) => ({
      family: e.family,
      index: e.index,
      name: e.name,
      label: e.label,
      motion: e.motion,
      colours: colorsFor(e.name),
      has: e.colours,
    })),
  })),
}

const count = out.groups.reduce((n, g) => n + g.effects.length, 0)
const path = fileURLToPath(new URL('../android/app/src/main/assets/ambiance.json', import.meta.url))
writeFileSync(path, `${JSON.stringify(out)}\n`)
console.log(`${out.moods.length} moods, ${out.colours.length} colours, ${count} effects in ${out.groups.length} groups -> ${path}`)
