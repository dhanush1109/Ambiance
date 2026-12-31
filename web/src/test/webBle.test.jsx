// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
vi.setConfig({ testTimeout: 30_000 })

/**
 * The web page in a browser with Bluetooth (Chrome, and Bluefy on an iPhone), against a stand-in for the
 * controller in the car: it offers writing without an answer only, on both channels, and a write that asks
 * for an answer is never heard of again, as an iPhone may do.
 */

const text = (v) => String.fromCharCode(...v)

function controllerInTheCar({ says = true } = {}) {
  const box = { sent: [], swallowed: 0, chosen: 0, there: true, listeners: new Set(), looks: true }
  const channel = (id) => ({
    ...(says ? { properties: { read: false, notify: true, write: false, writeWithoutResponse: true } } : null),
    writeValueWithResponse: () => {
      box.swallowed += 1
      return new Promise(() => {})
    },
    writeValueWithoutResponse: async (v) => {
      if (!gatt.connected) throw new Error('GATT Server is disconnected')
      box.sent.push(`${id} ${text(v)}`)
    },
  })
  const channels = { ffe1: channel('ffe1'), ffe2: channel('ffe2') }
  const gatt = {
    connected: false,
    connect: () => {
      if (!box.there) return new Promise(() => {}) // an iPhone waits for ever
      gatt.connected = true
      return Promise.resolve(gatt)
    },
    disconnect: () => { gatt.connected = false },
    getPrimaryService: async () => ({ getCharacteristic: async (uuid) => channels[uuid.slice(4, 8)] }),
  }
  const device = {
    id: 'an-iphone-gives-no-address',
    name: 'ATW-FWD-AAA6',
    gatt,
    addEventListener: (_t, cb) => box.listeners.add(cb),
    removeEventListener: (_t, cb) => box.listeners.delete(cb),
  }
  box.drop = () => {
    gatt.connected = false
    for (const cb of [...box.listeners]) cb()
  }
  Object.defineProperty(navigator, 'bluetooth', {
    configurable: true,
    value: {
      requestDevice: async () => {
        box.chosen += 1
        if (!box.looks) throw Object.assign(new Error('User cancelled'), { name: 'NotFoundError' })
        return device
      },
    },
  })
  return box
}

let rtl
const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const press = (name) => rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getAllByRole('button', { name })[0]) })

async function app() {
  localStorage.setItem('ambiance.settings', JSON.stringify({ state: { haptics: false, welcomeAnimation: false }, version: 1 }))
  const { default: App } = await import('../App')
  rtl = await import('@testing-library/react')
  await rtl.act(async () => { rtl.render(<App />) })
  await later(500)
  const { useConnectionStore } = await import('../state/connectionStore')
  return () => useConnectionStore.getState().status
}

describe('the web page and the controller', () => {
  beforeEach(() => {
    vi.resetModules()
    vi.useFakeTimers()
    localStorage.clear()
    window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {}, addListener() {}, removeListener() {} })
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete navigator.bluetooth
  })

  it('writes the way this controller takes, and never waits for an answer it will not give', async () => {
    const box = controllerInTheCar()
    const status = await app()
    expect(box.chosen).toBe(0) // a chooser only after a tap
    await press(/connect by mac/i)
    await later(500)
    expect(status()).toBe('connected')
    expect(box.sent[0]).toBe('ffe2 <040500>') // its own microphone off first
    box.sent.length = 0
    await press('Apply Kinetic Red')
    await later(500)
    expect(box.sent).toEqual(expect.arrayContaining(['ffe2 <10ff2436>', 'ffe2 <010108>', 'ffe2 <09ff5a0a>', 'ffe2 <010205>']))
    expect(box.swallowed).toBe(0)
  })

  it('works in a browser that does not say what the channels offer', async () => {
    const box = controllerInTheCar({ says: false })
    await app()
    await press(/connect by mac/i)
    await later(500)
    await press('Apply Kinetic Red')
    await later(500)
    expect(box.sent).toContain('ffe2 <10ff2436>')
    expect(box.swallowed).toBe(0)
  })

  it('comes back by itself after a drop, with no second chooser, and shows the look again', async () => {
    const box = controllerInTheCar()
    const status = await app()
    await press(/connect by mac/i)
    await later(300)
    await press('Apply Kinetic Red')
    await later(500)
    box.there = false
    await rtl.act(async () => box.drop())
    await later(8000)
    expect(status()).not.toBe('connected')
    box.there = true
    box.sent.length = 0
    await later(60_000)
    expect(status()).toBe('connected')
    expect(box.chosen).toBe(1)
    expect(box.sent).toContain('ffe2 <10ff2436>')
  })

  it('gives up on a controller that never answers, says why, and asks again which one', async () => {
    const box = controllerInTheCar()
    box.there = false
    const status = await app()
    await press(/connect by mac/i)
    await later(13_000)
    expect(status()).toBe('error')
    expect(document.body.textContent).toContain('Close Ambiance and Cardi Magic on other phones')
    box.there = true
    await press(/connect by mac/i)
    await later(500)
    expect(box.chosen).toBe(2)
    expect(status()).toBe('connected')
  })

  it('says what to do when the controller is not in the list', async () => {
    const box = controllerInTheCar()
    box.looks = false
    await app()
    await press(/connect by mac/i)
    await later(100)
    expect(document.body.textContent).toContain('Not in the list?')
  })

  it('takes a wish said to the phone’s keyboard', async () => {
    const box = controllerInTheCar()
    await app()
    await press(/connect by mac/i)
    await later(500)
    box.sent.length = 0
    await press('Tell the lights')
    await later(400)
    expect(document.querySelector('.voice').textContent).toContain('microphone on your phone’s keyboard')
    expect(document.querySelector('.voice-mic')).toBe(null)
    const field = rtl.screen.getByLabelText('Type what the lights should do')
    await rtl.act(async () => { rtl.fireEvent.change(field, { target: { value: 'aage laal peeche neela' } }) })
    await rtl.act(async () => { rtl.fireEvent.submit(field.closest('form')) })
    await later(500)
    expect(box.sent.some((s) => s.startsWith('ffe2 <10ff'))).toBe(true)
    expect(box.sent.some((s) => /^ffe2 <09[0-9a-f]{4}ff>/.test(s))).toBe(true)
  })
})
