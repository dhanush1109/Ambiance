// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/**
 * Settings' Android Auto card: whether Ambiance shows in the car, and the button that puts it
 * right. The native side (android/.../CarInstallPlugin.java) is a stand-in.
 */

const native = vi.hoisted(() => ({ state: { ready: false, failed: false }, calls: 0, refuse: false }))

vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  return {
    ...real,
    registerPlugin: (name, ...rest) =>
      name !== 'CarInstall'
        ? real.registerPlugin(name, ...rest)
        : {
            state: async () => {
              if (!native.state) throw new Error('no answer')
              return native.state
            },
            install: async () => {
              native.calls += 1
              if (native.refuse) throw new Error('This phone’s installer did not open')
              return { step: 'install' }
            },
          },
  }
})

let rtl

async function card(platform = 'android', kind = 'native') {
  window.Capacitor = { isNativePlatform: () => true, getPlatform: () => platform }
  rtl = await import('@testing-library/react')
  const transport = await import('../services/transport')
  transport._setTransport({ kind })
  const { default: CarInstallCard } = await import('../components/CarInstallCard')
  await rtl.act(async () => { rtl.render(<CarInstallCard />) })
}

const text = () => document.body.textContent

describe('Android Auto, in Settings', () => {
  beforeEach(() => {
    vi.resetModules()
    localStorage.clear()
    Object.assign(native, { state: { ready: false, failed: false }, calls: 0, refuse: false })
  })

  afterEach(() => {
    rtl.cleanup()
    delete window.Capacitor
  })

  it('says the car hides Ambiance, and puts it right with one button', async () => {
    await card()
    expect(text()).toContain('Your car hides Ambiance')
    await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button', { name: 'Show Ambiance in the car' })) })
    expect(native.calls).toBe(1)
  })

  it('sees that it worked on coming back', async () => {
    await card()
    native.state = { ready: true, failed: false }
    await rtl.act(async () => { document.dispatchEvent(new Event('visibilitychange')) })
    expect(text()).toContain('Ambiance shows in your car')
    expect(rtl.screen.queryByRole('button')).toBeNull()
  })

  it('says so when this phone needs the PC', async () => {
    native.state = { ready: false, failed: true }
    await card()
    expect(text()).toContain('It needs your PC once')
    expect(rtl.screen.getByRole('button', { name: 'Try again' })).toBeTruthy()
  })

  it('tells why when the installer does not open', async () => {
    native.refuse = true
    await card()
    await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button')) })
    const { useUiStore } = await import('../state/uiStore')
    expect(JSON.stringify(useUiStore.getState().toast)).toContain('installer did not open')
  })

  it('is only for the Android phone, and says nothing it does not know', async () => {
    await card('ios')
    expect(text()).toBe('')
    rtl.cleanup()
    await card('android', 'car')
    expect(text()).toBe('')
    rtl.cleanup()
    native.state = null
    await card()
    expect(text()).toBe('')
  })
})
