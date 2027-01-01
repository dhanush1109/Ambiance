// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
vi.setConfig({ testTimeout: 30_000 })

/** Opened on the car screen, Ambiance listens at once, if the driver asked for that (services/voice.js). */

let rtl
let car
const act = (fn) => rtl.act(async () => { await fn() })
const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const emit = (type, data = {}) => act(() => window.__ambianceCar.emit(type, data))
const sheet = () => document.querySelector('.voice')?.textContent ?? ''
const text = (hex) => String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))

async function start({ carListens = true, opened = true, answers = [] } = {}) {
  const prefs = new Map([['ambiance.settings', JSON.stringify({ state: { haptics: false, welcomeAnimation: false, reduceMotion: true, carListens }, version: 1 })]])
  car = {
    opened,
    listened: [],
    sent: [],
    answers: [...answers],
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
    voiceOpened: () => { const o = car.opened; car.opened = false; return o },
    voiceStop: () => {},
    voiceListen: (lang) => {
      car.listened.push(lang)
      const a = car.answers.shift()
      if (a) setTimeout(() => window.__ambianceCar.emit('voice', Array.isArray(a) ? { type: 'heard', guesses: a, lang } : { type: 'trouble', why: a }), 500)
    },
  }
  window.AmbianceCar = car
  const { default: App } = await import('../App')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
}

describe('listening as Ambiance opens in the car', () => {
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

  it('listens with no tap, and does what is said', async () => {
    await start({ answers: [['make it blue']] })
    await later(1000)
    expect(car.listened).toEqual([]) // Google may still be saying that it opens it
    await later(700)
    expect(car.listened).toEqual(['en-IN'])
    expect(sheet()).toContain('Listening')
    await later(1000)
    expect(car.sent).toContain('<061c55ff>')
  })

  it('does not unless it was asked to, nor when the car put Ambiance back by itself', async () => {
    await start({ carListens: false })
    await later(5000)
    expect(car.listened).toEqual([])
    rtl.cleanup()
    vi.resetModules()
    delete window.__ambianceCar
    await start({ opened: false })
    await later(5000)
    expect(car.listened).toEqual([])
  })

  it('dims from how bright the cabin really is, and lets the phone hear "stop"', async () => {
    await start({ opened: false, answers: [['dimmer'], ['lights on'], ['stop']] })
    car.lit = () => '{"1":5,"2":3}'
    const wish = async () => {
      car.sent.length = 0
      car.opened = true
      await emit('opened')
      await later(4000)
    }
    await wish()
    expect(car.sent).toEqual(['<010103>', '<010201>'])
    await wish()
    await wish()
    expect(car.sent).toEqual([expect.stringMatching(/^<10[0-9a-f]{6}>$/), expect.stringMatching(/^<09[0-9a-f]{6}>$/)])
  })

  it('listens again each time it is opened', async () => {
    await start({ opened: false, answers: ['nothing', ['red']] })
    await later(3000)
    for (const n of [1, 2]) {
      car.opened = true
      await emit('screen', { shown: true })
      await emit('opened')
      await later(4000)
      expect(car.listened.length).toBe(n)
      await emit('screen', { shown: false })
    }
    expect(car.sent.some((s) => s.startsWith('<06ff'))).toBe(true)
  })

  it('leaves it to the finger that touches the screen first, and stops if the screen is left', async () => {
    await start()
    await later(500)
    await act(() => rtl.fireEvent.pointerDown(document.body))
    await later(4000)
    expect(car.listened).toEqual([])
    car.opened = true
    await emit('opened')
    await emit('screen', { shown: false })
    await later(4000)
    expect(car.listened).toEqual([])
  })

  it('goes away without a word when nobody speaks, or they speak to each other', async () => {
    await start({ answers: ['nothing', ['call my brother about the red car']] })
    await later(2500)
    expect(car.listened.length).toBe(1)
    expect(sheet()).not.toMatch(/didn.t/i)
    const { useVoiceStore } = await import('../services/voice')
    expect(useVoiceStore.getState().open).toBe(false)
    car.opened = true
    await emit('opened')
    await later(2500)
    expect(car.listened.length).toBe(2)
    expect(useVoiceStore.getState().open).toBe(false)
    expect(car.sent.filter((s) => /^<(06|10|09)/.test(s))).toEqual([])
  })

  it('does not take Google’s own “Opening Ambiance” for a wish, and listens once more', async () => {
    await start({ answers: [['opening ambience'], ['make it green']] })
    await later(4000)
    expect(car.listened.length).toBe(2)
    expect(car.sent.some((s) => s.startsWith('<06'))).toBe(true)
  })

  it('still says so when it is not allowed to use the microphone', async () => {
    await start({ answers: ['permission'] })
    await later(2300)
    expect(sheet()).toContain('may not use the microphone')
  })

  it('has a switch for it, off until it is turned on', async () => {
    await start({ carListens: false })
    await later(500)
    await act(() => rtl.fireEvent.click(rtl.screen.getAllByRole('button', { name: 'Settings' })[0]))
    const sw = rtl.screen.getByRole('switch', { name: /listen when it opens in the car/i })
    expect(sw.getAttribute('aria-checked')).toBe('false')
    await act(() => rtl.fireEvent.click(sw))
    expect(JSON.parse(car.prefsGet('ambiance.settings')).state.carListens).toBe(true)
  })
})
