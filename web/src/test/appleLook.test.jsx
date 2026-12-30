/**
 * The third motion pass, part three: the look, held to Apple's numbers.
 *
 * Small text needs 4.5:1 against what is really behind it, an icon 3:1, nothing
 * is under 11px, and "less glass" has to mean all of the glass. Each was once
 * wrong somewhere without anyone noticing, so each is computed here from the
 * stylesheets themselves.
 */
// @vitest-environment jsdom
import { readFileSync, readdirSync, statSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach } from 'vitest'
import { render, cleanup, fireEvent } from '@testing-library/react'
import { act } from 'react'

import App from '../App'
import ColorButton from '../components/ColorButton'
import { inkOn, luminance } from '../theme/ink'
import { mockTransport } from '../services/mockTransport'
import { _setTransport } from '../services/transport'
import { useUiStore } from '../state/uiStore'
import { useSettingsStore } from '../state/settingsStore'

const srcDir = path.resolve(process.cwd(), 'src')
const src = (p) => readFileSync(path.join(srcDir, p), 'utf8')
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
const block = (css, selector) =>
  css.match(new RegExp(`(?:^|\\n)[ \\t]*${esc(selector)}\\s*\\{[^}]*\\}`))?.[0] ?? ''

const tokens = src('theme/tokens.css')
const token = (name) => tokens.match(new RegExp(`\\n\\s*${esc(name)}:\\s*([^;]+);`))?.[1].trim()

/* ---------------- colour arithmetic, as WCAG defines it ---------------- */

const parse = (css) => {
  if (css.startsWith('#')) return [1, 3, 5].map((i) => parseInt(css.slice(i, i + 2), 16)).concat(1)
  const n = css.match(/[\d.]+/g).map(Number)
  return n.length === 3 ? [...n, 1] : n
}
/** Paint the layers in order, the first one solid. */
const paint = (...layers) =>
  layers.map(parse).reduce((under, [r, g, b, a]) => [
    r * a + under[0] * (1 - a), g * a + under[1] * (1 - a), b * a + under[2] * (1 - a), 1,
  ])
const hex = ([r, g, b]) => '#' + [r, g, b].map((v) => Math.round(v).toString(16).padStart(2, '0')).join('')
const contrast = (a, b) => {
  const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p)
  return (x + 0.05) / (y + 0.05)
}

const bg = token('--bg')
const white = '#ffffff'

beforeEach(() => {
  _setTransport(mockTransport)
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  useSettingsStore.setState({ autoReconnect: false, haptics: false })
  window.matchMedia = (q) => ({
    matches: false, media: q, onchange: null, addEventListener() {}, removeEventListener() {},
    addListener() {}, removeListener() {}, dispatchEvent: () => false,
  })
})
afterEach(() => {
  cleanup()
  Object.defineProperty(window, 'scrollY', { value: 0, configurable: true })
  document.documentElement.removeAttribute('data-scrolled')
})

/* ------------------------------------------------------------------ */

describe('words can be read', () => {
  const pad = token('--accent-soft')
  const bar = token('--glass-thick')

  it('in the lighter indigo, wherever it is used', () => {
    const ink = token('--accent-text')
    const under = {
      'the page': paint(bg),
      'a card': paint(token('--surface')),
      'a raised card': paint(token('--surface-2')),
      "a tab's pad, on the bar": paint(bg, bar, bar, pad),
      "a zone's pad": paint(bg, pad),
      "a tab's pad, with Reduce blur on": paint(token('--surface-2'), pad),
    }
    for (const [where, colour] of Object.entries(under)) {
      expect(contrast(ink, hex(colour)), where).toBeGreaterThanOrEqual(4.5)
    }
    // Apple's own, for Increase Contrast, clears 7 on the page
    const more = src('theme/glass.css').match(/--accent-text:\s*(#[\da-f]{6})/i)[1]
    expect(contrast(more, bg)).toBeGreaterThan(7)
  })

  it('and never in the fixed one, which is for fills, rings and icons', () => {
    expect(contrast(token('--accent'), bg)).toBeLessThan(4.5)
    expect(block(src('components/NavBar.css'), '.nav-item.is-active')).toMatch(/color:\s*var\(--accent-text\)/)
    expect(block(src('components/ZoneChips.css'), '.zonechip.is-active .zonechip-count')).toMatch(/var\(--accent-text\)/)
    expect(block(src('components/StatusPill.css'), '.statuspill-cta')).toMatch(/var\(--accent-text\)/)
  })

  it('on the small buttons, with a white effect strip passing under them', () => {
    const firm = hex(paint(white, token('--glass-firm')))
    expect(block(src('App.css'), '.app-settings')).toMatch(/background:\s*var\(--glass-firm\)/)
    expect(block(src('components/StatusPill.css'), '.statuspill.is-micro')).toMatch(/background:\s*var\(--glass-firm\)/)
    expect(contrast(token('--text-muted'), firm), 'the gear').toBeGreaterThanOrEqual(4.5)
    for (const tone of ['--ok', '--gold', '--text-muted']) {
      expect(contrast(token(tone), firm), tone).toBeGreaterThanOrEqual(4.5)
    }
  })

  it('on the number of an effect, over the brightest strip', () => {
    const badge = block(src('components/cards.css'), '.effectcard-check').match(/background:\s*(rgba\([^)]+\))/)[1]
    expect(contrast(white, hex(paint(white, badge)))).toBeGreaterThanOrEqual(4.5)
  })

  it('on any colour the cabin can have', () => {
    let worst = 21
    for (let r = 0; r <= 255; r += 17) {
      for (let g = 0; g <= 255; g += 17) {
        for (let b = 0; b <= 255; b += 17) {
          const c = hex([r, g, b])
          worst = Math.min(worst, contrast(inkOn(c), c))
        }
      }
    }
    expect(worst).toBeGreaterThanOrEqual(4.5)
    expect(inkOn('#0000ff')).toBe('#ffffff') // black was 2.4:1
    expect(inkOn('#ff8a3d')).toBe('#000000') // as it has always been
    expect(block(src('components/PowerButton.css'), '.power.is-on')).toMatch(/color:\s*var\(--on-light/)

    const { container } = render(<ColorButton hex="#1a1aff" />)
    expect(container.querySelector('.colorbtn').style.getPropertyValue('--on-c')).toBe('#ffffff')
  })
})

/* ------------------------------------------------------------------ */

describe('small text stays small, and never too small', () => {
  /** max(11px, 0.75rem), clamp(11px, 0.6875rem, 12px), at a given root size */
  const size = (value, root) => {
    const px = (v) => (v.trim().endsWith('rem') ? parseFloat(v) * root : parseFloat(v))
    const args = value.slice(value.indexOf('(') + 1, -1).split(',').map(px)
    if (value.startsWith('max(')) return Math.max(...args)
    if (value.startsWith('clamp(')) return Math.max(args[0], Math.min(args[1], args[2]))
    return px(value)
  }

  it('is 11px or more at every text size a phone can be set to', () => {
    for (const root of [14, 15, 16, 17, 23, 28, 40, 53]) {
      for (const name of ['--t-tab', '--t-caps', '--t-caption', '--t-label', '--t-body']) {
        expect(size(token(name), root), `${name} at ${root}px`).toBeGreaterThanOrEqual(11)
      }
      // the cap was in rem, and grew with what it was there to stop
      expect(size(token('--t-tab'), root), `a tab name at ${root}px`).toBeLessThanOrEqual(12)
    }
  })

  it('wraps a zone name rather than cutting it off', () => {
    const name = block(src('components/ZoneChips.css'), '.zonechip-name')
    expect(name).not.toMatch(/nowrap|ellipsis|overflow/)
  })
})

/* ------------------------------------------------------------------ */

describe('less glass means all of the glass', () => {
  const files = []
  const walk = (dir) => {
    for (const name of readdirSync(dir)) {
      const p = path.join(dir, name)
      if (statSync(p).isDirectory()) walk(p)
      else if (name.endsWith('.css')) files.push(p)
    }
  }
  walk(srcDir)

  /** Every selector that blurs what is behind it, by its last class. */
  const blurred = new Set()
  for (const f of files) {
    const css = readFileSync(f, 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')
    for (const [, sel, body] of css.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
      if (!/(?:^|[\s;])backdrop-filter:\s*blur/.test(body)) continue
      for (const one of sel.split(',')) {
        const last = one.trim().split(/\s+/).at(-1)
        // .statuspill.is-micro is a .statuspill
        blurred.add(last.replace(/^(\.[\w-]+)(?:\.[\w-]+)*(::[\w-]+)?$/, '$1$2'))
      }
    }
  }

  const glass = src('theme/glass.css').replace(/\/\*[\s\S]*?\*\//g, '')
  /** The selectors whose blur is taken away inside `from`..`to`. */
  const cleared = (from, to) => {
    const part = glass.slice(glass.indexOf(from), to ? glass.indexOf(to) : undefined)
    const rule = [...part.matchAll(/([^{}]+)\{([^{}]*)\}/g)].find(([, , b]) => /(?:^|[\s;])backdrop-filter:\s*none/.test(b))
    return rule[1].split(',').map((s) => s.trim().split(/\s+/).at(-1))
  }
  const ways = {
    'the Reduce blur switch': cleared("html body[data-reduce-glass='1'] .glass-nav", '@media (prefers-reduced-motion'),
    'Reduce Transparency': cleared('@media (prefers-reduced-transparency', '@media (prefers-contrast'),
    'Increase Contrast': cleared('@media (prefers-contrast', '@media (forced-colors'),
  }

  it('finds the surfaces it is about', () => {
    for (const known of ['.glass-nav', '.toast', '.statuspill', '.app-settings', '.dock-panel::before', '.nav-bottom']) {
      expect([...blurred], known).toContain(known)
    }
  })

  for (const [way, list] of Object.entries(ways)) {
    it(`${way} takes the blur from every one of them`, () => {
      for (const surface of blurred) expect(list, surface).toContain(surface)
    })
  }

  it('makes the fill solid with it, or it would only be a window', () => {
    for (const from of ["body[data-reduce-glass='1'] {", '@media (prefers-reduced-transparency']) {
      const part = glass.slice(glass.indexOf(from)).slice(0, 420)
      for (const fill of ['--glass-thick', '--glass-firm', '--glass']) {
        expect(part, `${from} ${fill}`).toMatch(new RegExp(`${fill}:\\s*var\\(--surface-2\\)`))
      }
    }
  })

  it('still says what is chosen, with Increase Contrast', () => {
    const more = glass.slice(glass.indexOf('@media (prefers-contrast'), glass.indexOf('@media (forced-colors'))
    // Settings is no tab: its gear is the only thing that says it is open
    expect(block(more, ':root:root .app-settings.is-active')).toMatch(/border-color:\s*var\(--accent-text\)/)
    expect(block(more, ':root:root .dock-panel')).toMatch(/border-color:\s*var\(--text\)/)
  })

  it('is not spent on what lies in the page, over plain black', () => {
    for (const inPage of ['.chip', '.home-quickchip', '.home-banner', '.seg', '.search-input', '.advanced']) {
      expect([...blurred], inPage).not.toContain(inPage)
    }
  })
})

/* ------------------------------------------------------------------ */

describe('the colour picker is on top, whole, and solid', () => {
  const dock = src('components/ControlDock.css')
  const sheet = src('components/Sheet.css')

  it('lies over the zone chips and the quick moods of the pane', () => {
    const z = (css, sel) => Number(block(css, sel).match(/z-index:\s*(\d+)/)?.[1])
    expect(z(dock, '.dock-panel')).toBeGreaterThan(z(src('components/ZoneChips.css'), '.zonechip'))
    expect(block(dock, '.dock-panel')).toMatch(/position:\s*relative/)
  })

  it('hangs from the screen on a wide layout, not from a panel that blurs', () => {
    // A blur or a transform on the panel makes it the box a fixed element is
    // measured against: in the car the hue strip was below the screen's edge
    expect(block(dock, '.dock-panel')).not.toMatch(/backdrop-filter|transform|(?:^|\s)filter:/)
    expect(block(dock, '.dock')).not.toMatch(/backdrop-filter|transform|(?:^|\s)filter:/)
    const wide = sheet.slice(sheet.indexOf('@media (min-width: 900px)'))
    expect(block(wide, '.sheet-layer.is-anchored .sheet')).toMatch(/max-height:\s*calc\(100dvh/)
  })

  it('stands on the dock on a phone, blur or no blur', () => {
    expect(block(dock, '.dock-floating')).toMatch(/transform:\s*translateZ\(0\)/)
  })

  it('rises over everything on a phone held sideways, where the dock lies in the page', () => {
    // Its X was under the gear there, and a tap on it opened Settings. A z-index
    // counts on a flex item, static or not, so that has to go as well.
    const flat = block(dock.slice(dock.indexOf('@media (orientation: landscape)')), '.dock-floating')
    for (const off of [/position:\s*static/, /z-index:\s*auto/, /transform:\s*none/, /(?:^|\s)backdrop-filter:\s*none/]) {
      expect(flat).toMatch(off)
    }
  })

  it('keeps the bright edge of the wide dock on its glass', () => {
    // painted on the panel it lay under the layer that holds the glass
    expect(block(dock, '.dock-panel::before')).toMatch(/inset 0 1px 0 0 var\(--lens-top\)/)
  })

  it('does not let the page show through it', () => {
    expect(block(sheet, '.is-anchored .sheet')).toMatch(/background-color:\s*#[\da-f]{6}/i)
  })

  it('scrolls out to its own edges, so no ring is cut and nothing slides sideways', () => {
    const body = block(sheet, '.sheet-body')
    expect(body).toMatch(/margin:\s*calc\(var\(--s3\) \* -1\) calc\(var\(--s5\) \* -1\)/)
    expect(body).toMatch(/padding:\s*var\(--s3\) var\(--s5\)/)
  })
})

/* ------------------------------------------------------------------ */

describe('nothing runs along an edge, or under a button', () => {
  it('gives the Dash Cam cards room inside', () => {
    expect(src('screens/dashcam.css')).toMatch(/\.dc-hero,\s*\.dc-sync\s*\{[^}]*padding:\s*var\(--s4\)/)
  })

  it("starts a title below the corner buttons on the car's half screen", () => {
    const app = src('App.css')
    const narrow = app.slice(app.indexOf('@media (max-width: 899px)'))
    expect(block(narrow, "html[data-shell='car'] .screen")).toMatch(/padding-top:\s*calc\(var\(--sat\) \+ 50px/)
    const home = src('screens/HomeScreen.css')
    expect(block(home, '.home-car-narrow .home-head')).toMatch(/min-height:\s*44px/)
  })
})

/* ------------------------------------------------------------------ */

describe('under the phone\'s clock', () => {
  it('darkens only once something has scrolled there', async () => {
    await act(async () => { render(<App />) })
    const page = document.documentElement
    const scroll = (y) => {
      Object.defineProperty(window, 'scrollY', { value: y, configurable: true })
      fireEvent.scroll(window)
    }
    expect(page.hasAttribute('data-scrolled')).toBe(false)
    scroll(120)
    expect(page.hasAttribute('data-scrolled')).toBe(true)
    scroll(0)
    expect(page.hasAttribute('data-scrolled')).toBe(false)
  })

  it('lies over the page and under the buttons, and the car has none', () => {
    const app = src('App.css')
    const fade = block(app, "html:not([data-shell='car']) .app::before")
    const z = Number(fade.match(/z-index:\s*(\d+)/)[1])
    expect(z).toBeGreaterThan(Number(block(src('components/NavBar.css'), '.nav').match(/z-index:\s*(\d+)/)[1]))
    expect(z).toBeLessThan(Number(block(app, '.app-link').match(/z-index:\s*(\d+)/)[1]))
    expect(fade).toMatch(/pointer-events:\s*none/)
    expect(fade).toMatch(/opacity:\s*0/)
    expect(block(app, 'html[data-scrolled] .app::before')).toMatch(/opacity:\s*1/)
  })
})
