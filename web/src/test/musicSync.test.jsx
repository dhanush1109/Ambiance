// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/**
 * Music Sync on the phone: the card, and its way through Android's notification
 * access. The native side (android/.../MusicSyncPlugin.java) is a stand-in.
 */

const native = vi.hoisted(() => ({ access: false, on: false, failStart: false, calls: [], linked: undefined, trouble: undefined, slow: null }))

vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  return {
    ...real,
    registerPlugin: (name, ...rest) =>
      name !== 'MusicSync'
        ? real.registerPlugin(name, ...rest)
        : {
            state: async () => {
              const answer = { on: native.on, known: true, access: native.access, linked: native.linked, trouble: native.trouble }
              await native.slow // the answer is true when asked, and may be read later
              return answer
            },
            askAccess: async () => void native.calls.push('askAccess'),
            start: async () => {
              native.calls.push('start')
              if (native.failStart) throw new Error('no lights')
              native.on = true
            },
            stop: async () => {
              native.calls.push('stop')
              native.on = false
            },
            open: async () => void native.calls.push('open'),
            remember: async () => {},
            addListener: () => {},
          },
  }
})

const platform = (id) => {
  window.Capacitor = { isNativePlatform: () => true, getPlatform: () => id }
}

let rtl

async function card() {
  // after resetModules, so the card, React and the testing library share one React
  rtl = await import('@testing-library/react')
  const transport = await import('../services/transport')
  transport._setTransport({
    kind: 'native',
    isConnected: () => false,
    connect: async () => { throw new Error('not in this test') },
    disconnect: async () => void native.calls.push('letGo'),
    onDisconnect: () => {},
  })
  const { useSettingsStore } = await import('../state/settingsStore')
  useSettingsStore.setState({ musicSync: false, haptics: false, autoReconnect: false })
  const { default: MusicSyncCard } = await import('../components/MusicSyncCard')
  await rtl.act(async () => { rtl.render(<MusicSyncCard />) })
  return useSettingsStore
}

const press = (name) => rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button', { name })) })
const flip = () => rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('switch')) })
const comeBack = () => rtl.act(async () => { document.dispatchEvent(new Event('visibilitychange')) })
const theSwitch = () => rtl.screen.getByRole('switch')

describe('Music Sync on the phone', () => {
  beforeEach(() => {
    vi.resetModules()
    localStorage.clear() // the last test's saved settings
    Object.assign(native, { access: false, on: false, failStart: false, calls: [], linked: undefined, trouble: undefined, slow: null })
    platform('android')
  })

  afterEach(() => {
    rtl.cleanup()
    delete window.Capacitor
  })

  it('asks for the access it needs, and never for another app', async () => {
    await card()
    expect(theSwitch().disabled).toBe(true)
    expect(document.body.textContent).toContain('Ambiance needs to see what’s playing')
    expect(document.body.textContent).not.toMatch(/phone server/i)
    await press('Allow')
    expect(native.calls).toEqual(['askAccess'])
  })

  it('turns itself on when the driver comes back with it allowed', async () => {
    const settings = await card()
    await press('Allow')
    native.access = true
    await comeBack()
    expect(native.calls).toEqual(['askAccess', 'letGo', 'start'])
    expect(settings.getState().musicSync).toBe(true)
    expect(theSwitch().getAttribute('aria-checked')).toBe('true')
  })

  it('stays off when they come back without it, and does not start by itself later', async () => {
    const settings = await card()
    expect(document.body.textContent).not.toContain('restricted settings')
    await press('Allow')
    await comeBack()
    expect(document.body.textContent).toContain('Allow restricted settings') // the usual reason
    native.access = true
    await comeBack()
    expect(native.calls).toEqual(['askAccess'])
    expect(settings.getState().musicSync).toBe(false)
    expect(theSwitch().disabled).toBe(false)
  })

  it('lets go of the controller before Music Sync takes it', async () => {
    native.access = true
    await card()
    await flip()
    expect(native.calls).toEqual(['letGo', 'start'])
    await press('Show Afterglow')
    expect(native.calls).toEqual(['letGo', 'start', 'open'])
  })

  it('stays off when switched off right after coming back, though the old answer still says on', async () => {
    const settings = await card()
    const { followMusicSyncElsewhere } = await import('../services/musicSync')
    await rtl.act(() => followMusicSyncElsewhere())
    native.access = true
    await comeBack()
    await flip()
    expect(settings.getState().musicSync).toBe(true)
    let answer
    native.slow = new Promise((ok) => { answer = ok })
    await comeBack() // from Afterglow: the page asks, and the phone is slow to answer
    await flip()
    native.slow = null
    await rtl.act(async () => answer())
    expect(native.on).toBe(false)
    expect(settings.getState().musicSync).toBe(false)
    expect(theSwitch().getAttribute('aria-checked')).toBe('false')
  })

  it('gives the lights back if Music Sync could not start', async () => {
    native.access = true
    native.failStart = true
    const settings = await card()
    await flip()
    expect(settings.getState().musicSync).toBe(false)
  })

  it('says so when the lights are not following, and when they are', async () => {
    Object.assign(native, { access: true, linked: false, trouble: 'away' })
    await card()
    await flip()
    await comeBack()
    expect(document.body.textContent).toContain('Looking for your car’s lights')
    expect(document.body.textContent).not.toContain('is lighting the cabin')
    native.trouble = 'quiet'
    await comeBack()
    expect(document.body.textContent).toContain('Play a song and the lights join in')
    native.linked = true
    await comeBack()
    expect(document.body.textContent).toContain('Afterglow is lighting the cabin')
  })

  it('is not offered on an iPhone, which cannot say what is playing', async () => {
    platform('ios')
    await card()
    expect(document.querySelector('.music-sync')).toBeNull()
  })
})
