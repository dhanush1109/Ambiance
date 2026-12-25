import { describe, it, expect } from 'vitest'
import { readFileSync } from 'node:fs'
import path from 'node:path'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')

/**
 * A sheet opened on a tab (Delete this look?, Rename look) has to sit over the tab bar. A tab
 * whose entrance animation stays in force after it ends is a stacking context, and everything in
 * it, the sheet included, then sits under the tab bar: the Delete button could not be tapped on
 * the phone or in the car's half-screen view.
 */
describe('sheets on a tab sit over the tab bar', () => {
  it("lets go of the tab's entrance animation once it ends", () => {
    const css = src('App.css')
    const rule = css.match(/\.app-screen:not\(\[hidden\]\)\s*\{([^}]*)\}/)
    expect(rule).toBeTruthy()
    const anim = rule[1].match(/animation:\s*([^;]+);/)
    expect(anim).toBeTruthy()
    expect(anim[1]).not.toMatch(/\b(both|forwards)\b/)
  })

  it('stacks sheets above the tab bar', () => {
    const z = (file, sel) => Number(src(file).split(sel)[1].match(/z-index:\s*(\d+)/)[1])
    expect(z('components/Sheet.css', '.sheet-layer {')).toBeGreaterThan(z('components/NavBar.css', '.nav {'))
  })
})
