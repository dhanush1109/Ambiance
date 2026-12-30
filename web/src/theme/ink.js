import { hexToRgb } from '../protocol/hex'

const channel = (v) => {
  const c = v / 255
  return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4
}

/** Relative luminance of a colour, 0 (black) to 1 (white), as WCAG defines it. */
export function luminance(hex) {
  const { r, g, b } = hexToRgb(hex)
  return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
}

/**
 * Black or white, whichever can be read on this colour.
 *
 * The cabin can be any colour at all, and black on a deep blue is 2.4:1. At a
 * luminance of 0.179 the two are equally good, 4.58:1, so the better of them is
 * never worse than that: always over the 4.5:1 small text needs.
 */
export const inkOn = (hex) => (luminance(hex) >= 0.179 ? '#000000' : '#ffffff')
