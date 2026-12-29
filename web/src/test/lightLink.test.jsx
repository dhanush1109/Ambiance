// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
// the first test loads the whole app, which takes a while when every suite runs at once
vi.setConfig({ testTimeout: 30_000 })

/**
 * The page and the native link (services/linkTransport.js). Each of these was a way for the cabin to
 * stay dark, or to change by itself, while the app looked fine.
 */

function fakeLink() {
  const prefs = new Map()
  const link = {
    prefs,
    calls: [],
    fresh: false,
    up: false,
    answers: true, // the controller is there
    prefsGet: (k) => prefs.get(k) ?? null,
    prefsSet: (k, v) => void prefs.set(k, v),
    prefsRemove: (k) => void prefs.delete(k),
    lightsState: () => JSON.stringify({ state: link.up ? 'READY' : 'IDLE' }),
    lightsConnect: () => {
      link.calls.push('connect')
      if (link.answers) link.open()
    },
    lightsDisconnect: () => link.calls.push('letGo'),
    lightsWrite: (hex) => link.calls.push(String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))),
    lightsWelcome: () => {
      const f = link.fresh
      link.fresh = false
      return f
    },
    musicSyncState: () => JSON.stringify({ access: true, on: false, known: true }),
    musicSyncRemember: () => {},
    musicSyncStart: () => link.calls.push('musicStart'),
    musicSyncStop: () => link.calls.push('musicStop'),
    // the native side
    say: (state, more) => window.__ambianceCar.emit('lights', { state, ...more }),
    open: () => {
      link.up = true
      link.say('READY', { detail: 'Connected' })
    },
    drop: () => {
      link.up = false
      link.say('CONNECTING', { detail: 'Reconnecting to your controller' })
    },
  }
  return link
}

let link
let rtl

const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const frames = () => link.calls.filter((c) => c.startsWith('<'))
const act = (fn) => rtl.act(async () => { await fn() })

const LOOK = { power: true, zones: { 1: { hex: '#112233', brightness: 6 }, 2: { hex: '#445566', brightness: 3 } }, mode: null, speed: 3, at: 1 }
const SAID = ['<0701>', '<10112233>', '<010106>', '<09445566>', '<010203>']

async function app({ settings = {}, look = LOOK } = {}) {
  vi.useFakeTimers()
  if (look) link.prefs.set('ambiance.chosen', JSON.stringify(look))
  link.prefs.set('ambiance.settings', JSON.stringify({ state: { haptics: false, welcomeAnimation: false, ...settings }, version: 1 }))
  const { default: App } = await import('../App')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
  await later(500)
  const { controller } = await import('../services/controller')
  const { useConnectionStore } = await import('../state/connectionStore')
  const { useLightStore } = await import('../state/lightStore')
  return { controller, status: () => useConnectionStore.getState().status, light: useLightStore }
}

describe('the page and the light link', () => {
  beforeEach(() => {
    vi.resetModules()
    localStorage.clear()
    delete window.__ambianceCar
    window.matchMedia = (q) => ({ matches: true, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} })
    link = fakeLink()
    window.AmbianceCar = link
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete window.AmbianceCar
    delete window.__ambianceCar
  })

  it('is linked again by itself after a drop, and says nothing if it was short', async () => {
    const { status } = await app()
    expect(status()).toBe('connected')
    await act(() => link.drop())
    expect(status()).toBe('reconnecting')
    await later(1500)
    await act(() => link.open())
    expect(status()).toBe('connected')
    await later(5000)
    expect(document.body.textContent).not.toContain('stopped answering')
    await act(() => link.drop())
    await later(4500)
    expect(document.body.textContent).toContain('The lights stopped answering')
  })

  it('leaves the cabin alone when the link comes back: the native side has said it all again', async () => {
    await app()
    link.calls.length = 0
    await act(() => link.drop())
    await act(() => link.open())
    await later(5000)
    expect(frames()).toEqual([])
  })

  it('shows the look you chose at the start of a drive', async () => {
    link.fresh = true
    await app()
    expect(frames()).toEqual(SAID)
  })

  it('does not switch on lights that were switched off, nor fade over an effect', async () => {
    link.fresh = true
    await app({ settings: { welcomeAnimation: true }, look: { ...LOOK, power: false } })
    await later(5000)
    expect(frames()).toEqual(['<0700>'])
  })

  it('brings an effect back as itself', async () => {
    link.fresh = true
    await app({ settings: { welcomeAnimation: true }, look: { ...LOOK, mode: { family: 'rgb', index: 1, name: 'Rainbow Gradient' } } })
    await later(5000)
    expect(frames()).toContain('<040000>')
    expect(frames()).not.toContain('<010101>') // the fade starts at 1
  })

  it('coming back to the car screen does not dim the cabin', async () => {
    await app({ settings: { welcomeAnimation: true } })
    link.calls.length = 0
    await act(() => window.__ambianceCar.emit('screen', { shown: false }))
    await act(() => { link.up = false; link.say('IDLE') })
    await later(120_000)
    await act(() => window.__ambianceCar.emit('screen', { shown: true }))
    await later(5000)
    expect(link.calls).toContain('connect')
    expect(frames()).toEqual([])
  })

  it('a welcome cut short still arrives at your look, and saves nothing of the fade', async () => {
    link.fresh = true
    const { light } = await app({ settings: { welcomeAnimation: true } })
    await later(700) // mid-fade
    expect(light.getState().zones[1]).toEqual(LOOK.zones[1])
    link.calls.length = 0
    const { ambient } = await import('../engine/ambientEngine')
    await act(() => ambient.stop('background'))
    await later(3000)
    expect(frames()).toEqual(SAID)
  })

  it('never fades over a look tapped in the first moment', async () => {
    link.fresh = true
    const claim = link.lightsWelcome
    let tapped = null
    link.lightsWelcome = () => { tapped?.(); return claim() }
    link.answers = false
    const { controller } = await app({ settings: { welcomeAnimation: true } })
    tapped = () => controller.setColor(1, '#abcdef')
    await act(() => link.open())
    await later(5000)
    expect(new Set(frames().filter((f) => f.startsWith('<10')))).toEqual(new Set(['<10abcdef>']))
    expect(frames()).toContain('<0701>') // the controller had just been switched on with the car
  })

  it('a drop in the middle of the welcome does not leave the cabin half-lit', async () => {
    link.fresh = true
    await app({ settings: { welcomeAnimation: true } })
    await later(700)
    await act(() => link.drop())
    link.calls.length = 0
    await act(() => link.open())
    await later(3000)
    expect(frames()).toEqual(SAID)
  })

  it('keeps what you touch before the lights answer, and sends it when they do', async () => {
    link.answers = false
    const { controller, status } = await app()
    const mood = rtl.screen.getAllByRole('button', { name: /^Apply / })[2]
    expect(mood.disabled).toBe(false)
    await act(() => controller.setColor(1, '#abcdef'))
    await act(() => controller.setBrightness(2, 8))
    expect(frames()).toEqual([])
    await act(() => link.say('FAILED', { detail: 'The controller did not answer', trouble: 'away' }))
    expect(status()).toBe('reconnecting')
    await later(9000)
    await act(() => link.open())
    await later(300)
    expect(frames()).toEqual(['<0701>', '<10abcdef>', '<010106>', '<09445566>', '<010208>'])
  })

  it('says why the lights do not answer', async () => {
    link.answers = false
    await app()
    await act(() => link.say('FAILED', { detail: '…', trouble: 'taken' }))
    expect(document.querySelector('.home-connect').textContent).toContain('another phone has them')
    await act(() => link.say('FAILED', { detail: 'Bluetooth is off', trouble: 'bluetooth' }))
    expect(document.querySelector('.home-connect').textContent).toContain('Bluetooth is off')
  })

  it('takes over the look chosen on the other screen, without painting anything', async () => {
    const { light } = await app()
    link.calls.length = 0
    const theirs = { ...LOOK, zones: { 1: { hex: '#ff0000', brightness: 9 }, 2: { hex: '#00ff00', brightness: 1 } }, moodId: 'x' }
    link.prefs.set('ambiance.chosen', JSON.stringify(theirs))
    await act(() => window.__ambianceCar.emit('saved', { key: 'ambiance.chosen' }))
    expect(light.getState().zones[1]).toEqual({ hex: '#ff0000', brightness: 9 })
    expect(light.getState().activeMoodId).toBe('x')
    expect(frames()).toEqual([])
  })

  it('Drift ends when a look is chosen on the other screen', async () => {
    const { light } = await app()
    await act(() => rtl.fireEvent.click(rtl.screen.getByRole('button', { name: /^drift$/i })))
    await later(4500)
    expect(light.getState().driftOn).toBe(true)
    expect(frames().length).toBeGreaterThan(1)
    const red = { ...LOOK, zones: { 1: { hex: '#ff0000', brightness: 9 }, 2: { hex: '#ff0000', brightness: 9 } }, at: 2 }
    link.prefs.set('ambiance.chosen', JSON.stringify(red))
    await act(() => window.__ambianceCar.emit('saved', { key: 'ambiance.chosen' }))
    link.calls.length = 0
    await later(20_000)
    expect(frames()).toEqual([])
    expect(light.getState().driftOn).toBe(false)
    expect(light.getState().zones[1].hex).toBe('#ff0000')
  })

  it('welcomes you after dark no brighter than the night limit, faded or not, but shows your own touch as it is', async () => {
    vi.useFakeTimers({ now: new Date(2026, 11, 28, 22, 0) })
    link.smartState = () => JSON.stringify({ dark: true, dawn: 386, dusk: 1085, favourites: [], offer: null })
    const bright = { ...LOOK, zones: { 1: { hex: '#112233', brightness: 9 }, 2: { hex: '#445566', brightness: 8 } } }
    link.fresh = true
    const { controller } = await app({ settings: { welcomeAnimation: true }, look: bright })
    await later(4000)
    const levels = (zone) => frames().filter((f) => f.startsWith(`<010${zone}0`)).map((f) => Number(f[6]))
    expect(levels(1).at(-1)).toBe(5)
    expect(Math.max(...levels(1))).toBe(5)
    expect(levels(2).at(-1)).toBe(3)
    expect(Math.max(...levels(2))).toBe(3)
    link.calls.length = 0
    await act(() => controller.setBrightness(1, 8))
    expect(frames()).toEqual(['<010108>'])
  })

  it('takes over settings changed on the other screen, but never Music Sync that way', async () => {
    await app()
    const { useSettingsStore } = await import('../state/settingsStore')
    const theirs = { ...useSettingsStore.getState(), restoreLastState: false, musicSync: true }
    link.prefs.set('ambiance.settings', JSON.stringify({ state: theirs, version: 1 }))
    await act(() => window.__ambianceCar.emit('saved', { key: 'ambiance.settings' }))
    expect(useSettingsStore.getState().restoreLastState).toBe(false)
    expect(useSettingsStore.getState().musicSync).toBe(false)
  })

  it('does not save again when the other screen saved what is here already', async () => {
    await app()
    const { useSettingsStore } = await import('../state/settingsStore')
    const same = JSON.stringify({ state: useSettingsStore.getState(), version: 1 })
    link.prefs.set('ambiance.settings', same)
    let changes = 0
    const stop = useSettingsStore.subscribe(() => { changes += 1 })
    await act(() => window.__ambianceCar.emit('saved', { key: 'ambiance.settings' }))
    stop()
    expect(changes).toBe(0)
  })

  it('keeps your look apart from what an effect of the app shows', async () => {
    const { controller } = await app()
    await act(() => controller.setColor(1, '#0000ff'))
    await later(400)
    await act(() => controller.setColor(1, '#00ff00', { manual: false })) // Drift, the time of day
    await later(400)
    expect(JSON.parse(link.prefs.get('ambiance.chosen')).zones[1].hex).toBe('#0000ff')
    link.calls.length = 0
    await act(() => controller.restoreLastState())
    expect(frames()).toContain('<100000ff>')
  })

  it('goes back to your look when Music Sync is switched off', async () => {
    await app()
    const { startMusicSync, stopMusicSync } = await import('../services/musicSync')
    await act(startMusicSync)
    expect(link.calls).toContain('musicStart')
    link.calls.length = 0
    await act(stopMusicSync)
    await later(300)
    expect(frames()).toEqual(SAID)
  })

  it('Drift drifts even when Music Sync had the lights', async () => {
    const { light } = await app()
    const { startMusicSync } = await import('../services/musicSync')
    await act(startMusicSync)
    await act(() => rtl.fireEvent.click(rtl.screen.getByRole('button', { name: /^drift$/i })))
    await later(500)
    expect(light.getState().driftOn).toBe(true)
    link.calls.length = 0
    await later(9000)
    expect(frames().length).toBeGreaterThan(1)
  })

  it('offers no Connect while the music has the lights', async () => {
    await app()
    const { startMusicSync } = await import('../services/musicSync')
    await act(startMusicSync)
    expect(document.querySelector('.app-link .statuspill').tagName).toBe('DIV')
    expect(document.querySelector('.app-link .statuspill').textContent).toBe('Music')
  })
})

describe('the other links', () => {
  afterEach(() => vi.useRealTimers())

  it('reconnect after a drop, as the setting promises, but not after a disconnect you asked for', async () => {
    vi.resetModules()
    vi.useFakeTimers()
    const { _setTransport } = await import('../services/transport')
    let drop
    let up = false
    const connect = vi.fn(async (address) => { up = true; return { address, name: 'x', hw: 'A' } })
    _setTransport({ kind: 'bridge', isConnected: () => up, connect, disconnect: async () => { up = false }, send: async () => {}, onDisconnect: (cb) => { drop = () => { up = false; cb() } } })
    const { controller } = await import('../services/controller')
    const { startAutoReconnect } = await import('../services/reconnect')
    const { useSettingsStore } = await import('../state/settingsStore')
    useSettingsStore.setState({ autoReconnect: true, haptics: false })
    controller.init()
    startAutoReconnect()
    await vi.advanceTimersByTimeAsync(10)
    expect(connect).toHaveBeenCalledTimes(1)
    drop()
    await vi.advanceTimersByTimeAsync(1500)
    expect(connect).toHaveBeenCalledTimes(2)
    await controller.disconnect()
    await vi.advanceTimersByTimeAsync(60_000)
    expect(connect).toHaveBeenCalledTimes(2)
  })
})
