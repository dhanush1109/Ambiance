// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
vi.setConfig({ testTimeout: 30_000 })

/** The cabin answers: what the car's screen tells the phone's side about it (services/voice.js, android/.../smart/Signs.kt). */

let rtl
let car
const act = (fn) => rtl.act(async () => { await fn() })
const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const emit = (type, data = {}) => act(() => window.__ambianceCar.emit(type, data))
const text = (hex) => String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))

async function start() {
  const prefs = new Map([['ambiance.settings', JSON.stringify({ state: { haptics: false, welcomeAnimation: false, reduceMotion: true }, version: 1 })]])
  car = {
    log: [], // what the phone's side is told, in order
    prefsGet: (k) => prefs.get(k) ?? null,
    prefsSet: (k, v) => void prefs.set(k, v),
    prefsRemove: (k) => void prefs.delete(k),
    lightsState: () => '{"state":"READY"}',
    lightsConnect: () => window.__ambianceCar.emit('lights', { state: 'READY' }),
    lightsDisconnect: () => {},
    lightsWrite: (hex) => void car.log.push(text(hex)),
    lightsWelcome: () => false,
    musicSyncState: () => '{"access":true,"on":false,"known":true}',
    voiceState: () => window.__ambianceCar.emit('voice', { type: 'can', here: true, ready: ['en-IN', 'hi-IN'], possible: [] }),
    voiceOpened: () => false,
    voiceStop: () => {},
    voiceListen: () => {},
    voiceAgain: () => {},
    listening: (on) => void car.log.push(on ? 'listens' : 'listened'),
    handsOn: () => void car.log.push('hand'),
  }
  window.AmbianceCar = car
  const { default: App } = await import('../App')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
  await later(3000)
  car.log.length = 0
}

const says = (...guesses) => emit('voice', { type: 'heard', guesses, lang: 'en-IN' })

describe('the light at the feet, as the car’s screen asks for it', () => {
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

  it('is there while it listens, and the new light is a hand on it', async () => {
    await start()
    await emit('talk')
    expect(car.log).toEqual(['listens'])
    await says('make it blue')
    await later(50)
    expect(car.log.at(-1)).toBe('listened')
    expect(car.log).toContain('<061c55ff>')
    expect(car.log).toContain('hand')
    expect(car.log.filter((x) => x === 'listens')).toHaveLength(1)
  })

  it('stays while the same words are read in the other language', async () => {
    await start()
    await emit('talk')
    await says('purple monkey dishwasher of nothing')
    expect(car.log).toEqual(['listens']) // thinking
    await emit('voice', { type: 'heard', guesses: ['कुछ भी नहीं समझा'], lang: 'hi-IN' })
    await later(50)
    expect(car.log).toEqual(['listens', 'listened'])
  })

  it('goes when nobody speaks, and when the screen is left', async () => {
    await start()
    await emit('talk')
    await emit('voice', { type: 'trouble', why: 'nothing' })
    expect(car.log).toEqual(['listens', 'listened'])
    await later(5000)
    car.log.length = 0
    await emit('talk')
    await emit('voice', { type: 'trouble', why: 'stopped' })
    expect(car.log).toEqual(['listens', 'listened'])
  })

  it('a phone’s side without it is no trouble', async () => {
    await start()
    delete car.listening
    delete car.handsOn
    await emit('talk')
    await says('make it red')
    await later(50)
    expect(car.log.some((x) => x.startsWith('<06'))).toBe(true)
  })
})
