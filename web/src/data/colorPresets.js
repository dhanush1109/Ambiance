/**
 * One-tap colours.
 *
 * COLOR_PRESETS are the classics under the phone's colour pad (ColorField).
 * The car screen has no pad (Android Auto cannot draw one), so it offers these
 * plus CAR_EXTRA_COLORS, the plain colours a driver reaches for that the
 * presets leave out. scripts/car-catalog.mjs copies both into the car app.
 *
 * @type {Array<[string, string]>} [name, '#rrggbb']
 */
export const COLOR_PRESETS = [
  ['Amber', '#ff8a3d'],
  ['Ice blue', '#9fe4ff'],
  ['Rose', '#ff6fa5'],
  ['Violet', '#a341ff'],
  ['Green', '#63e6a4'],
  ['Warm white', '#fff4e6'],
  ['Gold', '#d8b34a'],
  ['Red', '#ff2436'],
]

/** @type {Array<[string, string]>} */
export const CAR_EXTRA_COLORS = [
  ['Blue', '#2e6bff'],
  ['Cyan', '#1fc8ff'],
  ['Orange', '#ff5a0a'],
  ['Pink', '#ff3fb4'],
]
