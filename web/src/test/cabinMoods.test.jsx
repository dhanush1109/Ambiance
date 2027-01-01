// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
vi.setConfig({ testTimeout: 30_000 })

/** Moods of the whole cabin on the car's screen: the phone's side does it (android/.../cabin/MoodCore.kt), the page asks. */

let rtl
let car
const act = (fn) => rtl.act(async () => { await fn() })
const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const emit = (type, data = {}) => act(() => window.__ambianceCar.emit(type, data))
const text = (hex) => String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))
const button = (name) => [...document.querySelectorAll('button')].find((b) => b.textContent.trim() === name)

/** What the phone's side keeps as chosen, as the page reads it. */
const LIGHT = { relax: ['#4f7dff', '#5b2f8a'], energise: ['#ff2436', '#ffb300'], drive: ['#dfe9ff', '#5f86c2'], party: ['#ff1fb0', '#2b3cff'], null: ['#ff8a3d', '#c22f06'] }

async function start({ moods = true, mood = null } = {}) {
  const prefs = new Map([['ambiance.settings', JSON.stringify({ state: { haptics: false, welcomeAnimation: false, reduceMotion: true }, version: 1 })]])
  car = {
    mood,
    asked: [],
    sent: [],
    prefsGet: (k) => prefs.get(k) ?? null,
    prefsSet: (k, v) => void prefs.set(k, v),
    prefsRemove: (k) => void prefs.delete(k),
    lightsState: () => '{"state":"READY"}',
    lightsConnect: () => window.__ambianceCar.emit('lights', { state: 'READY' }),
    lightsDisconnect: () => {},
    lightsWrite: (hex) => void car.sent.push(text(hex)),
    lightsWelcome: () => false,
    musicSyncState: () => '{"access":true,"on":false,"known":true}',
    voiceState: () => window.__ambianceCar.emit('voice', { type: 'can', here: true, ready: ['en-IN'], possible: [] }),
    voiceOpened: () => false,
    voiceStop: () => {},
    voiceListen: () => {},
  }
  if (moods) {
    let at = 1
    const is = (id) => {
      car.mood = id
      const [front, feet] = LIGHT[id]
      prefs.set('ambiance.chosen', JSON.stringify({ power: true, zones: { 1: { hex: front, brightness: 4 }, 2: { hex: feet, brightness: 2 } }, mode: null, moodId: null, speed: 3, at: Date.now() + at++ }))
      window.__ambianceCar.emit('cabinMood', { id })
      window.__ambianceCar.emit('saved', { key: 'ambiance.chosen' })
    }
    car.is = is
    car.cabinMoodNow = () => car.mood
    car.cabinMood = (id) => { car.asked.push(id); is(id) }
    car.cabinMoodOver = () => { car.asked.push('over'); is(null) }
  }
  window.AmbianceCar = car
  const { default: App } = await import('../App')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
  await later(3000)
  car.sent.length = 0
}

const wish = async (words) => {
  await emit('talk')
  await emit('voice', { type: 'heard', guesses: [words], lang: 'en-IN' })
  await later(3000)
}

describe('moods of the whole cabin, in the car', () => {
  beforeEach(() => {
    vi.resetModules()
    vi.useFakeTimers()
    localStorage.clear()
    delete window.__ambianceCar
    window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} })
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete window.AmbianceCar
    delete window.__ambianceCar
  })

  it('one tap sets it, the button shows that it is on, and a second tap ends it', async () => {
    await start()
    await act(() => button('Moods').click())
    await later(600)
    for (const name of ['Relax', 'Energise', 'Long drive', 'Party']) expect(button(name), name).toBeTruthy()
    await act(() => button('Relax').click())
    expect(car.asked).toEqual(['relax'])
    expect(button('Relax').getAttribute('aria-pressed')).toBe('true')
    await act(() => button('Party').click())
    expect(car.asked).toEqual(['relax', 'party'])
    expect(button('Relax').getAttribute('aria-pressed')).toBe('false')
    await act(() => button('Party').click())
    expect(car.asked).toEqual(['relax', 'party', 'over'])
    expect(button('Party').getAttribute('aria-pressed')).toBe('false')
    expect(car.sent, 'the page itself lights nothing').toEqual([])
  })

  it('shows a mood that was chosen on the phone, before it opened or since', async () => {
    await start({ mood: 'drive' })
    await act(() => button('Moods').click())
    await later(600)
    expect(button('Long drive').getAttribute('aria-pressed')).toBe('true')
    await act(() => car.is('relax'))
    expect(button('Long drive').getAttribute('aria-pressed')).toBe('false')
    expect(button('Relax').getAttribute('aria-pressed')).toBe('true')
  })

  it('"party mode" is all of the cabin, and "party mode off" or "go back" ends all of it', async () => {
    await start()
    await wish('party mode')
    expect(car.asked).toEqual(['party'])
    expect(car.sent).toEqual([])
    await wish('party mode off')
    expect(car.asked).toEqual(['party', 'over'])
    await wish('relax mode')
    await wish('go back')
    expect(car.asked).toEqual(['party', 'over', 'relax', 'over'])
  })

  it('"party" alone is only its light', async () => {
    await start()
    await wish('party')
    expect(car.asked).toEqual([])
    expect(car.sent).toContain('<10ff1fb0>')
  })

  it('a phone’s side that knows no such moods gives the light of the word, and there are no buttons', async () => {
    await start({ moods: false })
    await wish('relax mode')
    expect(car.sent).toContain('<104f7dff>')
    expect(car.sent).toContain('<095b2f8a>')
    await act(() => button('Moods').click())
    await later(600)
    expect(button('Relax')).toBeUndefined()
  })
})
