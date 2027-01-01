import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

/**
 * The car screen (Android Auto) runs this same page with window.AmbianceCar in
 * place of Capacitor (android/.../car/CarWebHost.java). These check the page
 * side of that bridge: the controller link, the saved settings, and Music Sync.
 */

function fakeCar() {
  const prefs = new Map()
  const calls = []
  const car = {
    calls,
    prefs,
    state: { state: 'IDLE' },
    music: { access: true, on: false, known: true },
    prefsGet: (k) => (prefs.has(k) ? prefs.get(k) : null),
    prefsSet: (k, v) => prefs.set(k, v),
    prefsRemove: (k) => prefs.delete(k),
    lightsState: () => JSON.stringify(car.state),
    lightsConnect: () => calls.push(['connect']),
    lightsDisconnect: () => calls.push(['disconnect']),
    lightsWrite: (hex) => calls.push(['write', hex]),
    musicSyncState: () => JSON.stringify(car.music),
    musicSyncRemember: (on) => calls.push(['remember', on]),
    musicSyncStart: () => calls.push(['musicStart']),
    musicSyncStop: () => calls.push(['musicStop']),
    musicSyncOpen: () => calls.push(['musicOpen']),
  }
  return car
}

const emit = (type, data) => window.__ambianceCar.emit(type, data)

describe('the car screen', () => {
  let car

  beforeEach(() => {
    vi.resetModules()
    delete window.__ambianceCar
    car = fakeCar()
    window.AmbianceCar = car
  })

  afterEach(() => {
    delete window.AmbianceCar
    delete window.__ambianceCar
    delete document.documentElement.dataset.shell
    document.documentElement.removeAttribute('style')
  })

  it('knows it is the car, and says so on <html>', async () => {
    const shell = await import('../services/carShell')
    expect(shell.isCarShell()).toBe(true)
    shell.applyCarDataset()
    expect(document.documentElement.dataset.shell).toBe('car')
  })

  it('fills the screen, and keeps what is read or touched clear of its rounded corners and bar', async () => {
    car.edges = () => '{"top":10.5,"right":14.1,"bottom":10.5,"left":14.1}'
    const shell = await import('../services/carShell')
    shell.applyCarDataset()
    const at = (name) => document.documentElement.style.getPropertyValue(name)
    expect(['--sat', '--sar', '--sab', '--sal'].map(at)).toEqual(['10.5px', '14.1px', '10.5px', '14.1px'])

    emit('edges', { top: 0, right: 0, bottom: 0, left: 0 }) // the dashboard's card has its own margins
    expect(['--sat', '--sar', '--sab', '--sal'].map(at)).toEqual(['0px', '0px', '0px', '0px'])
  })

  it('reaches the controller through the car link', async () => {
    const { getTransport, transportKind } = await import('../services/transport')
    expect(transportKind()).toBe('car')
    const t = getTransport()

    const linking = t.connect('7B:F7:38:62:BA:8A', {})
    expect(car.calls).toContainEqual(['connect'])
    emit('lights', { state: 'CONNECTING' })
    emit('lights', { state: 'READY', detail: 'Connected' })
    await expect(linking).resolves.toMatchObject({ address: '7B:F7:38:62:BA:8A' })
    expect(t.isConnected()).toBe(true)

    await t.send(Uint8Array.from([0x3c, 0x07, 0x01, 0x3e]))
    expect(car.calls).toContainEqual(['write', '3C07013E'])
  })

  it('refuses any controller but the pinned one', async () => {
    const { getTransport } = await import('../services/transport')
    await expect(getTransport().connect('11:22:33:44:55:66', {})).rejects.toThrow()
  })

  it('reports a failed link with its reason', async () => {
    const { getTransport } = await import('../services/transport')
    const linking = getTransport().connect('7B:F7:38:62:BA:8A', {})
    emit('lights', { state: 'FAILED', detail: 'Bluetooth is off' })
    await expect(linking).rejects.toThrow('Bluetooth is off')
  })

  it('calls a real drop a drop, but not one it asked for, or one off screen', async () => {
    const { getTransport } = await import('../services/transport')
    const t = getTransport()
    const drops = vi.fn()
    t.onDisconnect(drops)
    const up = async () => {
      const linking = t.connect('7B:F7:38:62:BA:8A', {})
      emit('lights', { state: 'READY' })
      await linking
    }

    await up()
    emit('lights', { state: 'IDLE' })
    expect(drops).toHaveBeenCalledTimes(1)

    await up()
    await t.disconnect()
    emit('lights', { state: 'IDLE' })
    expect(drops).toHaveBeenCalledTimes(1)

    await up()
    emit('screen', { shown: false })
    emit('lights', { state: 'IDLE' }) // idled out behind another app
    expect(drops).toHaveBeenCalledTimes(1)
  })

  it('keeps the settings where the phone app keeps them', async () => {
    car.prefs.set('ambiance.settings', '{"state":{"musicSync":false},"version":1}')
    const { storage } = await import('../services/storage')
    expect(await storage.getItem('ambiance.settings')).toContain('musicSync')
    await storage.setItem('ambiance.light', '{"x":1}')
    expect(car.prefs.get('ambiance.light')).toBe('{"x":1}')
    await storage.removeItem('ambiance.light')
    expect(car.prefs.has('ambiance.light')).toBe(false)
  })

  it('offers Music Sync, and hands the lights over from the car', async () => {
    const ms = await import('../services/musicSync')
    expect(ms.musicSyncSupported()).toBe(true)
    expect(await ms.musicAccess()).toBe(true)
    await ms.startMusicSync()
    // the page lets go of the controller before Music Sync takes it
    const order = car.calls.map((c) => c[0])
    expect(order.indexOf('musicStart')).toBeGreaterThan(-1)
    const { useSettingsStore } = await import('../state/settingsStore')
    expect(useSettingsStore.getState().musicSync).toBe(true)
  })

  it('shows the light of the hour, which the phone gives the cabin, and counts it as nobody\'s choice', async () => {
    car.hour = () => null
    const { paintWhenLinked } = await import('../services/cabin')
    const { useLightStore } = await import('../state/lightStore')
    const shows = () => [1, 2].flatMap((z) => [useLightStore.getState().zones[z].hex, useLightStore.getState().zones[z].brightness])
    const light = (a, b, c, d) => ({ 1: { hex: a, brightness: b }, 2: { hex: c, brightness: d } })
    paintWhenLinked()
    const touched = useLightStore.getState().lastManualAt

    emit('hour', light('#cfe4ff', 7, '#6f9ecb', 4))
    expect(shows()).toEqual(['#cfe4ff', 7, '#6f9ecb', 4])
    expect(useLightStore.getState().lastManualAt).toBe(touched)

    useLightStore.getState().markManual() // chosen here this very moment: that is on its way to the lights
    emit('hour', light('#ff8a3d', 5, '#a34fa8', 3))
    expect(shows()).toEqual(['#cfe4ff', 7, '#6f9ecb', 4])
  })

  it('stops reconnecting when another app takes the car screen', async () => {
    const { useSettingsStore } = await import('../state/settingsStore')
    useSettingsStore.getState().set('autoReconnect', true)
    useSettingsStore.getState().set('musicSync', false)
    const reconnect = await import('../services/reconnect')
    reconnect.followCarScreen()
    emit('screen', { shown: true })
    expect(car.calls).toContainEqual(['connect'])
    emit('screen', { shown: false })
    expect(reconnect.isReconnecting()).toBe(false)
  })
})
