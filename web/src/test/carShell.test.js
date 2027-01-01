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

  it('shows what the phone has chosen without saving it once more, which brought back the choice before the last', async () => {
    const soon = () => new Promise((r) => setTimeout(r, 20))
    const { useAfterglowThemeStore } = await import('../state/afterglowThemeStore')
    const { useAfterglowDesignStore } = await import('../state/afterglowDesignStore')
    const { useSettingsStore } = await import('../state/settingsStore')
    await import('../services/sharedStores')
    await soon()
    const wrote = vi.spyOn(car, 'prefsSet')

    emit('afterglowTheme', { theme: 'trip' })
    emit('afterglowDesign', { design: 'waves' })
    car.prefs.set('ambiance.settings', JSON.stringify({ state: { nightLevel: { 1: 7, 2: 3 } }, version: 1 }))
    emit('saved', { key: 'ambiance.settings' })
    await soon()
    expect(useAfterglowThemeStore.getState().theme).toBe('trip')
    expect(useAfterglowDesignStore.getState().design).toBe('waves')
    expect(useSettingsStore.getState().nightLevel).toEqual({ 1: 7, 2: 3 })
    expect(wrote).not.toHaveBeenCalled()

    // what is chosen here is saved as ever
    useAfterglowThemeStore.getState().setTheme('speed')
    useAfterglowDesignStore.getState().setDesign('glow')
    useSettingsStore.getState().set('haptics', false)
    await soon()
    expect(wrote.mock.calls.map((c) => c[0]).sort()).toEqual(['ambiance.afterglowDesign', 'ambiance.afterglowTheme', 'ambiance.settings'])
  })

  describe('with the light of the hour in the cabin', () => {
    const DAY = { 1: { hex: '#cfe4ff', brightness: 7 }, 2: { hex: '#6f9ecb', brightness: 4 } }
    const AMBER = { power: true, zones: { 1: { hex: '#ff8a3d', brightness: 9 }, 2: { hex: '#c22f06', brightness: 9 } }, mode: null, moodId: null, speed: 3, at: 5 }
    const soon = () => new Promise((r) => setTimeout(r, 40))
    const told = () => car.calls.filter((c) => c[0] === 'write').map((c) => String.fromCharCode(...c[1].match(/../g).map((h) => parseInt(h, 16))))

    async function linkedPage() {
      car.prefs.set('ambiance.chosen', JSON.stringify(AMBER))
      car.hour = () => JSON.stringify(DAY)
      car.lightsWelcome = () => false
      const { controller } = await import('../services/controller')
      const cabin = await import('../services/cabin')
      const { useLightStore } = await import('../state/lightStore')
      const { useSettingsStore } = await import('../state/settingsStore')
      const { useSmartStore } = await import('../services/smart')
      controller.init()
      cabin.paintWhenLinked()
      await soon()
      const link = async () => {
        const linking = controller.connectPinned()
        emit('lights', { state: 'READY', detail: 'Connected' })
        await linking
        await soon()
      }
      return { controller, cabin, light: useLightStore, settings: useSettingsStore, smart: useSmartStore, link, hex: () => useLightStore.getState().zones[1].hex }
    }

    it('still shows it after a look at another app', async () => {
      const p = await linkedPage()
      await p.link()
      expect(p.hex()).toBe('#cfe4ff')
      expect(p.light.getState().zones[3].brightness).toBe(7) // "All cabin" too, or its bar starts from the old look's
      emit('saved', { key: 'ambiance.chosen' }) // what coming back from Maps does as well (savedElsewhere.js)
      await soon()
      expect(p.hex()).toBe('#cfe4ff')
      car.hour = () => null // someone has chosen on the phone
      emit('saved', { key: 'ambiance.chosen' })
      await soon()
      expect(p.hex()).toBe('#ff8a3d')
    })

    it('gives the cabin that, and not the old look, when the music ends', async () => {
      const p = await linkedPage()
      p.cabin.repaintWhenLinked()
      await p.link()
      expect(told()).toContain('<10cfe4ff>')
      expect(told()).not.toContain('<10ff8a3d>')
    })

    it('a colour tapped before the lights answer is no wish for the brightness of the day', async () => {
      const night = { dawn: 24 * 60, dusk: 24 * 60 } // dark all day long
      for (const [tap, level] of [
        [(c) => c.setColor(3, '#0000ff'), 5],
        [(c) => { c.setColor(3, '#0000ff'); c.setBrightness(1, 8) }, 8],
        [(c) => c.applyMood({ id: 'x', z1: { hex: '#0000ff', brightness: 7 }, z2: { hex: '#0000ff', brightness: 6 } }), 7],
      ]) {
        vi.resetModules()
        delete window.__ambianceCar
        car = fakeCar()
        window.AmbianceCar = car
        const p = await linkedPage()
        car.hour = () => null
        p.smart.setState({ sun: night })
        p.settings.setState({ nightDim: true, nightLevel: { 1: 5, 2: 3 } })
        tap(p.controller)
        await p.link()
        expect(told().filter((f) => f.startsWith('<01010')).at(-1)).toBe(`<01010${level}>`)
      }
    })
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
