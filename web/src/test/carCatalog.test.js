import { readFileSync } from 'node:fs'
import { describe, it, expect } from 'vitest'
import { carCatalogJson, buildCarCatalog, wishesJson, CAR_CATALOG_PATH, WISHES_PATH } from '../../scripts/car-catalog.mjs'
import golden from './golden_vectors.json'

/**
 * The car screen sends what car-catalog.json says. If moods.js, the colour
 * presets or a frame builder changes, the JSON must be rebuilt
 * (`node scripts/car-catalog.mjs`) or the car and the phone drift apart.
 */
describe('car catalogue', () => {
  it('is up to date with the phone app', () => {
    expect(readFileSync(CAR_CATALOG_PATH, 'utf8').replace(/\r\n/g, '\n')).toBe(carCatalogJson())
  })

  it('gives the steering wheel’s voice button the page’s own words', () => {
    expect(readFileSync(WISHES_PATH, 'utf8').replace(/\r\n/g, '\n')).toBe(wishesJson())
  })

  it('carries every mood, colour and animation', () => {
    const c = buildCarCatalog()
    expect(c.moods).toHaveLength(14)
    expect(c.colors.length).toBeGreaterThanOrEqual(8)
    expect(c.families.map((f) => [f.key, f.modes.length])).toEqual([
      ['rgb', 31],
      ['dazzle', 63],
      ['music', 42],
      ['shadow', 63],
    ])
    expect(c.speeds.map((s) => s.ui)).toEqual([1, 2, 3, 4, 5, 6])
    for (const f of c.families) for (const m of f.modes) expect(m.frame).toMatch(/^3C([0-9A-F]{2})+3E$/)
  })

  it('sends the same animation bytes as the golden vectors', () => {
    const c = buildCarCatalog()
    const frame = (family, index) => c.families.find((f) => f.key === family).modes.find((m) => m.index === index)
    const plain = (h) => h.replace(/\s+/g, '')
    const rgb = golden.rgbMode.filter((v) => v.args.hw === 'A')
    expect(rgb.length).toBe(31)
    for (const v of rgb) {
      expect(frame('rgb', v.args.select).frame).toBe(plain(v.hex))
      expect(frame('rgb', v.args.select).name).toBe(v.args.name)
    }
    expect(golden.symphony.length).toBe(168)
    for (const v of golden.symphony) {
      expect(frame(v.args.kind, v.args.mode).frame).toBe(plain(v.hex))
      expect(frame(v.args.kind, v.args.mode).name).toBe(v.args.name)
    }
  })
})
