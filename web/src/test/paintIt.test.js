import { describe, expect, it } from 'vitest'
import { SURE, understand } from '../voice/understand'

/** The owner's own ways of asking for a colour (2026-12-30, in the car). */
describe('asking for a colour in everyday words', () => {
  const look = { power: true, zones: { 1: { hex: '#9d572c', brightness: 3 }, 2: { hex: '#9d572c', brightness: 3 } }, mode: null, moodId: null, speed: 3 }
  const ask = (said) => understand([said], { look, last: null, saved: [], taught: {} })

  it.each(['paint it red', 'paint the car red', 'paint the lights red', 'put red colour', 'turn it red', 'car lights red', 'gaadi laal karo', 'गाड़ी लाल करो', 'make the car red'])('%s', (said) => {
    const r = ask(said)
    expect(r.sure).toBeGreaterThanOrEqual(SURE)
    expect(r.did).toEqual([expect.objectContaining({ do: 'colour', zone: 3, of: 'red' })])
  })

  it('still wants a colour', () => {
    expect(ask('paint the car').sure).toBeLessThan(SURE)
  })
})
