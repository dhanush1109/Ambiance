// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
// the first test loads the whole app, which takes a while when every suite runs at once
vi.setConfig({ testTimeout: 30_000 })

/**
 * Reaching for the lights while Music Sync has them, on the car screen: the controls used to be
 * switched off there without a word. Now any of them turns Music Sync off, waits for it to let go,
 * and sends what was chosen.
 */

function fakeCar() {
  const calls = []
  return {
    calls,
    prefsGet: () => null,
    prefsSet: () => {},
    prefsRemove: () => {},
    lightsState: () => JSON.stringify({ state: 'IDLE' }),
    lightsConnect: () => {
      calls.push('connect')
      window.__ambianceCar.emit('lights', { state: 'READY' })
    },
    lightsDisconnect: () => calls.push('disconnect'),
    lightsWrite: (hex) => calls.push(String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))),
    musicSyncState: () => JSON.stringify({ access: true, on: true, known: true, linked: true }),
    musicSyncRemember: () => {},
    musicSyncStart: () => calls.push('musicStart'),
    musicSyncStop: () => calls.push('musicStop'),
    musicSyncOpen: () => {},
  }
}

let car
let rtl

async function app() {
  vi.useFakeTimers()
  const { default: App } = await import('../App')
  const { useSettingsStore } = await import('../state/settingsStore')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
  await rtl.act(async () => {
    useSettingsStore.setState({ musicSync: true, haptics: false, autoReconnect: true, welcomeAnimation: true })
    await vi.advanceTimersByTimeAsync(300)
  })
  car.calls.length = 0
  return useSettingsStore
}

const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const frames = () => car.calls.filter((c) => c.startsWith('<'))

describe('the light controls while Music Sync is on', () => {
  beforeEach(() => {
    vi.resetModules()
    localStorage.clear()
    delete window.__ambianceCar
    window.matchMedia = (q) => ({ matches: true, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} })
    car = fakeCar()
    window.AmbianceCar = car
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete window.AmbianceCar
    delete window.__ambianceCar
  })

  it('work, and a mood takes the lights back', async () => {
    const settings = await app()
    const mood = rtl.screen.getAllByRole('button', { name: /^Apply / })[0]
    expect(mood.disabled).toBe(false)
    await rtl.act(async () => { rtl.fireEvent.click(mood) })
    expect(settings.getState().musicSync).toBe(false)
    expect(car.calls).toContain('musicStop')
    await later(200) // no hand-over to wait for: the link is the same one
    const { useLightStore } = await import('../state/lightStore')
    const { 1: z1, 2: z2 } = useLightStore.getState().zones
    expect(car.calls.indexOf('connect')).toBeGreaterThan(car.calls.indexOf('musicStop'))
    expect(frames()).toContain(`<10${z1.hex.slice(1).toLowerCase()}>`)
    expect(frames()).toContain(`<09${z2.hex.slice(1).toLowerCase()}>`)
    // the look itself, not the welcome's fade up to it
    expect(new Set(frames().filter((f) => f.startsWith('<10'))).size).toBe(1)
  })

  it('can turn the lights off, and they stay off', async () => {
    await app()
    const { controller } = await import('../services/controller')
    await rtl.act(async () => { controller.setPower(false) })
    await later(4000)
    expect(frames()).toEqual(['<0700>'])
  })

  it('send an effect too', async () => {
    await app()
    const { controller } = await import('../services/controller')
    await rtl.act(async () => { controller.setRgbMode(5, 'Test') })
    await later(3000)
    const { useLightStore } = await import('../state/lightStore')
    expect(useLightStore.getState().activeMode).toMatchObject({ family: 'rgb', index: 5 })
    const { payloadRgbMode } = await import('../protocol/frames')
    expect(frames()).toContain(String.fromCharCode(...payloadRgbMode('A', 5)))
  })

  it('come on for a look chosen while they are off, Music Sync or not', async () => {
    const settings = await app()
    await rtl.act(async () => { settings.setState({ musicSync: false }) })
    const { startAutoReconnect } = await import('../services/reconnect')
    const { useLightStore } = await import('../state/lightStore')
    await rtl.act(async () => { startAutoReconnect() })
    await later(4000)
    await rtl.act(async () => { useLightStore.getState().setPower(false) })
    car.calls.length = 0
    await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getAllByRole('button', { name: /^Apply / })[1]) })
    await later(500)
    expect(frames()[0]).toBe('<0701>')
    expect(useLightStore.getState().power).toBe(true)
  })

  it('leave Music Sync alone when nobody touched them', async () => {
    const settings = await app()
    const { controller } = await import('../services/controller')
    await rtl.act(async () => { controller.setColor(1, '#123456', { manual: false }) })
    await later(2000)
    expect(settings.getState().musicSync).toBe(true)
    expect(car.calls).not.toContain('musicStop')
  })
})
