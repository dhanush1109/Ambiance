// @vitest-environment jsdom
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import * as rtl from '@testing-library/react'
import App from '../App'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/** The car's sound on the phone, as Ambiance's own plugin passes it on (android/.../sound/AutoEqPlugin.java). */
const autoEq = vi.hoisted(() => ({ said: null, turned: [], news: null, turn: null }))
vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  const fake = {
    state: async () => {
      if (!autoEq.said) throw new Error('not implemented')
      return autoEq.said
    },
    turn: (a) => {
      autoEq.turned.push(a.on)
      return autoEq.turn(a)
    },
    addListener: (_event, cb) => { autoEq.news = cb },
  }
  return { ...real, registerPlugin: (name, ...rest) => (name === 'AutoEq' ? fake : real.registerPlugin(name, ...rest)) }
})

/**
 * The whole app, on the car's screen. It is loaded here and not in its test, which it could outlast on a busy
 * computer; and it looks for the car as it loads, so the car is put in place before the imports, for them only.
 */
const theCar = vi.hoisted(() => {
  window.AmbianceCar = {
    prefsGet: () => null, prefsSet: () => {}, prefsRemove: () => {}, lightsState: () => '{"state":"IDLE"}', lightsConnect: () => {},
    musicSyncState: () => '{"access":true,"on":false,"known":true}',
    autoEqState: () => '{"here":true,"on":true,"works":true,"status":"Working on Spotify","sound":"Rock"}', autoEqTurn: () => {},
  }
  return window.AmbianceCar
})
delete window.AmbianceCar

const ROCK = { here: true, on: true, works: true, status: 'Working on Spotify', sound: 'Rock' }
const OFF = { here: true, on: false, works: false, status: 'Switched off', sound: '' }

/** The page's side and its card, fresh, as after opening the app. */
async function open() {
  vi.resetModules()
  const service = await import('../services/autoEq')
  const { default: AutoEqCard } = await import('../components/AutoEqCard')
  const { useUiStore } = await import('../state/uiStore')
  await rtl.act(async () => { service.initAutoEq() })
  await rtl.act(async () => { rtl.render(<AutoEqCard />) })
  return { ...service, useUiStore }
}
const knob = () => rtl.screen.queryByRole('switch')
const tap = () => rtl.act(async () => { rtl.fireEvent.click(knob()) })
const line = () => document.querySelector('.autoeq-now').textContent
const sound = () => document.querySelector('.autoeq-sound')?.textContent ?? ''

describe('the car sound’s switch on the phone', () => {
  // Capacitor puts a window.Capacitor of its own in place as it loads: first, or the tests below would run "in a browser"
  beforeAll(() => import('@capacitor/core'))
  beforeEach(() => {
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
    Object.assign(autoEq, { said: ROCK, turned: [], news: null, turn: async ({ on }) => (on ? ROCK : OFF) })
  })
  afterEach(() => {
    vi.useRealTimers()
    rtl.cleanup()
    delete window.Capacitor
  })

  it('is not there where there is no sound to switch', async () => {
    autoEq.said = { here: false, on: false, works: false, status: '', sound: '' }
    await open()
    expect(autoEq.news, 'it was asked').not.toBeNull()
    expect(document.body.textContent).toBe('')
  })

  it('is not there in an app too old to know of it, on an iPhone, or in a browser', async () => {
    autoEq.said = null
    await open()
    expect(document.body.textContent).toBe('')
    rtl.cleanup()

    autoEq.said = ROCK
    window.Capacitor.getPlatform = () => 'ios'
    await open()
    expect(document.body.textContent).toBe('')
    rtl.cleanup()

    delete window.Capacitor
    await open()
    expect(document.body.textContent).toBe('')
  })

  it('says what the app says, and the sound of the song', async () => {
    await open()
    expect(knob().getAttribute('aria-checked')).toBe('true')
    expect([sound(), line()]).toEqual(['Rock', 'Working on Spotify'])
    // the switch has a name, and the rest describes it to whoever cannot see it
    expect(rtl.screen.getByRole('switch', { name: 'Car sound', description: /^Rock .*heavy bass\. Working on Spotify$/ })).toBe(knob())
    await rtl.act(async () => { autoEq.news({ ...ROCK, sound: 'Film song' }) })
    expect([sound(), line()]).toEqual(['Film song', 'Working on Spotify'])
    await rtl.act(async () => { autoEq.news({ ...ROCK, works: false, status: 'Waiting for the car', sound: '' }) })
    expect([sound(), line()]).toEqual(['', 'Waiting for the car'])
  })

  it('answers the finger at once, and an older notice does not flip it back', async () => {
    let answer
    autoEq.turn = () => new Promise((r) => { answer = r })
    await open()
    await tap()
    expect(autoEq.turned).toEqual([false])
    expect(knob().getAttribute('aria-checked')).toBe('false')
    expect(knob().getAttribute('aria-busy')).toBe('true')

    await rtl.act(async () => { autoEq.news({ ...ROCK, sound: 'Pop' }) }) // a new song, before AutoEQ has switched
    expect(knob().getAttribute('aria-checked')).toBe('false')
    await tap() // impatient: once is enough
    expect(autoEq.turned).toEqual([false])

    await rtl.act(async () => { answer(OFF) })
    expect(knob().getAttribute('aria-checked')).toBe('false')
    expect(knob().hasAttribute('aria-busy')).toBe(false)
    expect(line()).toBe('Switched off')
  })

  it('goes back and says so when the AutoEQ app has the sound and does not answer', async () => {
    vi.useFakeTimers()
    autoEq.turn = () => new Promise(() => {})
    const { useAutoEqStore, useUiStore } = await open()
    await tap()
    expect(knob().getAttribute('aria-checked')).toBe('false')
    await rtl.act(async () => { await vi.advanceTimersByTimeAsync(6000) })
    expect(knob().getAttribute('aria-checked')).toBe('true')
    expect(useAutoEqStore.getState().turning).toBeNull()
    expect(useUiStore.getState().toast.text).toMatch(/did not answer\. Open the AutoEQ app/)

    rtl.act(() => { useUiStore.getState().hideToast() })
    autoEq.turn = async () => { throw new Error('refused') } // the plugin's own way to say so
    await tap()
    expect(knob().getAttribute('aria-checked')).toBe('true')
    expect(knob().hasAttribute('aria-busy')).toBe(false)
    expect(useUiStore.getState().toast.text).toMatch(/did not answer\. Open the AutoEQ app/)
  })

  it('says so when AutoEQ answers, and has not switched', async () => {
    autoEq.turn = async () => ROCK
    const { useUiStore } = await open()
    await tap()
    expect(knob().getAttribute('aria-checked')).toBe('true')
    expect(useUiStore.getState().toast.text).toMatch(/did not switch/)
  })

  it('looks again when the app comes back', async () => {
    autoEq.said = { here: false }
    await open()
    expect(knob()).toBeNull()
    autoEq.said = ROCK
    await rtl.act(async () => { document.dispatchEvent(new Event('visibilitychange')) })
    expect(knob()).toBeTruthy()
  })
})

describe('the car sound’s switch on the car’s screen', () => {
  let asked
  beforeEach(() => {
    asked = []
    window.AmbianceCar = { autoEqState: () => JSON.stringify(ROCK), autoEqTurn: (on, id) => { asked.push([on, id]) } }
  })
  afterEach(() => {
    rtl.cleanup()
    delete window.AmbianceCar
    delete window.__ambianceCar
  })

  it('works through the car’s bridge, both ways', async () => {
    delete window.__ambianceCar
    await open()
    expect([sound(), line()]).toEqual(['Rock', 'Working on Spotify'])
    await tap()
    expect(asked).toEqual([[false, 1]])
    expect(knob().getAttribute('aria-busy')).toBe('true')
    await rtl.act(async () => { window.__ambianceCar.emit('autoEqTurned', { id: 1, now: OFF }) })
    expect(knob().getAttribute('aria-checked')).toBe('false')
    expect(line()).toBe('Switched off')
    await rtl.act(async () => { window.__ambianceCar.emit('autoEq', ROCK) }) // turned on again on the phone
    expect(knob().getAttribute('aria-checked')).toBe('true')
  })

  it('does not take the late answer to one tap for the answer to the next', async () => {
    vi.useFakeTimers()
    delete window.__ambianceCar
    await open()
    await tap() // off, and AutoEQ hangs
    await rtl.act(async () => { await vi.advanceTimersByTimeAsync(6000) })
    expect(knob().getAttribute('aria-checked')).toBe('true')
    await tap() // off, again
    await rtl.act(async () => { window.__ambianceCar.emit('autoEqTurned', { id: asked[0][1], now: ROCK }) })
    expect(knob().getAttribute('aria-busy')).toBe('true')
    expect(knob().getAttribute('aria-checked')).toBe('false')
    await rtl.act(async () => { window.__ambianceCar.emit('autoEqTurned', { id: asked[1][1], now: OFF }) })
    expect(knob().hasAttribute('aria-busy')).toBe(false)
    expect(line()).toBe('Switched off')
    vi.useRealTimers()
  })

  it('never sends a driver to the phone', async () => {
    delete window.__ambianceCar
    const { useUiStore } = await open()
    await tap()
    await rtl.act(async () => { window.__ambianceCar.emit('autoEqTurned', { id: asked[0][1], now: null }) })
    expect(knob().getAttribute('aria-checked')).toBe('true')
    expect(useUiStore.getState().toast.text).toMatch(/When parked/)
  })

  it('is not there when the car side is older than the page', async () => {
    delete window.AmbianceCar.autoEqState
    delete window.__ambianceCar
    await open()
    expect(document.body.textContent).toBe('')
  })
})

describe('where the switch is', () => {
  it('is in the app itself, on the car’s screen, from the start', async () => {
    window.AmbianceCar = theCar
    await rtl.act(async () => { rtl.render(<App />) })
    // by selector: a search by role through the whole app takes the test browser many seconds
    expect(document.querySelector('.app-screen #autoeq').getAttribute('aria-checked')).toBe('true')
    expect(sound()).toBe('Rock')
    rtl.cleanup()
    delete window.AmbianceCar
  })

  it('comes right after the controller in Settings, in view on the car’s screen', async () => {
    vi.resetModules()
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
    const { useAutoEqStore } = await import('../services/autoEq')
    const { default: SettingsScreen } = await import('../screens/SettingsScreen')
    const { container } = rtl.render(<SettingsScreen />)
    expect(container.querySelector('#autoeq')).toBeNull()
    rtl.act(() => { useAutoEqStore.setState(ROCK) })
    expect(container.querySelector('.pinned').nextElementSibling.contains(container.querySelector('#autoeq'))).toBe(true)
    rtl.cleanup()
    delete window.Capacitor
  })
})
