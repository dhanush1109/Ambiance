import { afterEach, describe, expect, it, vi } from 'vitest'
import { cleanup, fireEvent, render } from '@testing-library/react'
import { CABIN, CABIN_AT } from '../data/cabinMap'
import { PIECES } from '../data/pieces'
import { effectLight, lightOf, paintCabin } from '../engine/cabinPicture'

/**
 * The rendered car on the car's screen (engine/cabinPicture.js). What it looks like is a matter for the eyes
 * (android/.../CarShapesTest draws it); these hold the sums, the places to tap, and that the drawn car stays where a
 * picture cannot be read.
 */

const zones = { 1: { hex: '#ff0000', brightness: 9 }, 2: { hex: '#0000ff', brightness: 9 }, 3: { hex: '#ff0000', brightness: 9 } }

describe('the light in the picture', () => {
  // four px: seat leather in the front's light, a lamp's own surface, unlit roof, and the ground beside the car
  const maps = {
    front: Float32Array.of(0.3, 9, 0, 0.05),
    feet: Float32Array.of(0, 0, 0, 0),
    moon: Float32Array.of(0.01, 0, 0.05, 0),
    there: Float32Array.of(255, 255, 255, 0),
  }
  const paint = (light) => {
    const data = new Uint8ClampedArray(16)
    paintCabin(data, maps, light)
    return [0, 1, 2, 3].map((i) => [...data.subarray(i * 4, i * 4 + 4)])
  }

  it('is the moon\u2019s alone with the lights off', () => {
    const [, lamp, roof, ground] = paint([0, 0, 0, 0, 0, 0])
    expect(lamp).toEqual([0, 0, 0, 255])
    expect(roof[2]).toBeGreaterThan(roof[0]) // moonlight is blue
    expect(ground[3]).toBe(0) // and the page shows through beside the car
  })

  it('takes the colour of its lamps, white in the middle of one', () => {
    const [seat, lamp, , ground] = paint([...lightOf('#ff0000', 9), 0, 0, 0])
    expect(seat[0]).toBeGreaterThan(120)
    expect(seat[1]).toBeLessThan(60)
    expect(lamp[0]).toBe(255)
    expect(lamp[1]).toBeGreaterThan(150)
    expect(ground[3]).toBeGreaterThan(20) // the light beside the car lies over the page
    expect(ground[3]).toBeLessThan(200)
  })

  it('is dimmer step by step', () => {
    const at = (level) => paint([...lightOf('#ff0000', level), 0, 0, 0])[0][0]
    for (let l = 1; l <= 9; l++) expect(at(l)).toBeGreaterThan(at(l - 1))
  })
})

describe('the light of a running effect', () => {
  it('goes through the colours of its name without a jump, and the feet are elsewhere on the way', () => {
    const at = effectLight('Red Blue Flow', 3, 1, 1)
    let was = at(0)
    expect(was[0]).toBeGreaterThan(was[2])
    let blue = false
    for (let ms = 33; ms < 12_000; ms += 33) {
      const now = at(ms)
      now.forEach((v, i) => expect(Math.abs(v - was[i])).toBeLessThan(0.05))
      blue ||= now[2] > 0.8
      was = now
    }
    expect(blue).toBe(true)
    expect(at(0).slice(0, 3)).not.toEqual(at(0).slice(3))
  })
})

describe('the rendered car on Home', () => {
  afterEach(() => {
    cleanup()
    vi.doUnmock('../hooks/useCabin')
    vi.restoreAllMocks()
    vi.resetModules()
    delete window.AmbianceCar
  })

  it('knows where each of the 19 pieces is', () => {
    expect(Object.keys(CABIN_AT).sort()).toEqual(PIECES.map((p) => p.id).sort())
    for (const at of Object.values(CABIN_AT)) {
      for (const [x, y] of at) {
        expect(x).toBeGreaterThan(0)
        expect(x).toBeLessThan(CABIN.width)
        expect(y).toBeGreaterThan(0)
        expect(y).toBeLessThan(CABIN.height)
      }
    }
  })

  it('leaves the drawn car where a picture cannot be read', async () => {
    window.AmbianceCar = {}
    const { default: CarHero } = await import('../components/CarHero')
    const { container } = render(<CarHero zones={zones} power selectedZone={3} />)
    expect(container.querySelector('.carhero-svg')).not.toBeNull()
    expect(container.querySelector('.cabinpic')).toBeNull()
  })

  it('takes a tap anywhere on the car for the lamp nearest to it', async () => {
    vi.resetModules()
    vi.doMock('../hooks/useCabin', () => ({ useCabin: () => true }))
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({ createImageData: () => ({ data: new Uint8ClampedArray(4) }), putImageData() {} })
    const { default: CarHero } = await import('../components/CarHero')
    const zone = vi.fn()
    const door = vi.fn()
    const { container } = render(<CarHero zones={zones} power selectedZone={3} onSelectZone={zone} onSelectDoor={door} />)
    expect(container.querySelector('.carhero-svg')).toBeNull()
    expect(container.querySelectorAll('.carhero-hit')).toHaveLength(19)
    const anywhere = container.querySelector('.cabinpic-touch > rect')
    anywhere.getBoundingClientRect = () => ({ left: 100, top: 50, width: 200, height: 200 * CABIN.height / CABIN.width })
    // in the front passenger's footwell, then low on the right rear door
    fireEvent.click(anywhere, { clientX: 100 + 200 * 0.38, clientY: 50 + 200 * 0.74 })
    expect(zone).toHaveBeenLastCalledWith(2)
    fireEvent.click(anywhere, { clientX: 100 + 200 * 0.87, clientY: 50 + 200 * 1.42 })
    expect(zone).toHaveBeenLastCalledWith(1)
    expect(door).toHaveBeenLastCalledWith('rr')
  })
})
