import { hexToRgb } from '../protocol/hex'
import { inkOn } from '../theme/ink'

/**
 * The live cabin colour, as the stylesheet knows it.
 *
 * --accent is the app's fixed premium colour and never changes. --light is the
 * live cabin colour: it drives the car, its previews and the ambient backdrop,
 * and nothing else. Splitting these is what stops the whole interface turning
 * orange whenever the cabin is set to orange. --on-light is the ink that can be
 * read on it.
 *
 * They live on <html>, where everything inherits them. That makes every element
 * on the page be styled again when they change, which is nothing for a tap and a
 * lot for a finger: 21 of the 42ms a colour move took on a slow processor. So
 * while a colour handle is held they are written only on the two things that
 * show them, and the page catches up when it is let go.
 */
const SHOW_IT = '.ambient-backdrop, .dock'
const NAMES = ['--light', '--light-soft', '--light-glow', '--on-light']

let light = null
let held = false

function write(el, hex) {
  const { r, g, b } = hexToRgb(hex)
  el.style.setProperty('--light', hex)
  el.style.setProperty('--light-soft', `rgba(${r}, ${g}, ${b}, 0.18)`)
  el.style.setProperty('--light-glow', `rgba(${r}, ${g}, ${b}, 0.55)`)
  el.style.setProperty('--on-light', inkOn(hex))
}

/** The cabin has this colour now. */
export function showLight(hex) {
  light = hex
  const page = document.documentElement
  if (!held) write(page, hex)
  else for (const el of document.querySelectorAll(SHOW_IT)) write(el, hex)
}

/**
 * A colour handle is picked up, or put down (ColorField.jsx).
 *
 * While it is held nothing that shows the colour fades to it either (glass.css,
 * data-light-held). Some twenty-five fades restarted on every move, so the car
 * trailed the finger and the page went on repainting after it had stopped.
 */
export function holdLight(on) {
  if (on === held) return
  held = on
  const page = document.documentElement
  if (on) {
    page.setAttribute('data-light-held', '')
    return
  }
  if (light) write(page, light)
  for (const el of document.querySelectorAll(SHOW_IT)) {
    for (const name of NAMES) el.style.removeProperty(name)
  }
  // Styled once with the fades still off, or the page would now glide to a
  // colour the finger reached long ago
  void getComputedStyle(page).getPropertyValue('--light')
  page.removeAttribute('data-light-held')
}
