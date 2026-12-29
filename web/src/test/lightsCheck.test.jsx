// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true
vi.setConfig({ testTimeout: 30_000 })

/** Test my lights, against a controller that obeys only one way of sending. */

const text = (hex) => String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))

const native = vi.hoisted(() => ({ calls: [], way: 0, obeys: 0, on: {}, shared: null }))

vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  return {
    ...real,
    registerPlugin: (name, ...rest) =>
      name !== 'Lights'
        ? real.registerPlugin(name, ...rest)
        : {
            addListener: (type, cb) => {
              native.on[type] = cb
              return Promise.resolve({ remove() {} })
            },
            connect: async () => native.on.lights({ state: 'READY' }),
            disconnect: async () => {},
            write: async ({ hex }) => void native.calls.push([native.way, text(hex)]),
            welcome: async () => ({ first: false }),
            anotherWay: async () => void (native.way += 1),
            rememberWay: async () => void native.calls.push(['remember', native.way]),
            report: async () => ({ text: 'linked: ffe2: write' }),
            share: async ({ text: t }) => void (native.shared = t),
          },
  }
})

let rtl
const button = (name) => rtl.screen.getByRole('button', { name })
const press = async (name) => {
  await rtl.act(async () => { rtl.fireEvent.click(button(name)) })
  await rtl.act(async () => { await vi.advanceTimersByTimeAsync(600) })
}
const question = () => document.querySelector('.lightscheck-ask')?.textContent
/** What the cabin shows: the last colour that went the way the controller obeys. */
const cabin = () => native.calls.filter(([w, f]) => w === native.obeys && /^<10/.test(f)).at(-1)?.[1]

describe('Test my lights', () => {
  beforeEach(async () => {
    vi.resetModules()
    vi.useFakeTimers()
    localStorage.clear()
    Object.assign(native, { calls: [], way: 0, obeys: 0, shared: null })
    window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {} })
    rtl = await import('@testing-library/react')
    const { useSettingsStore } = await import('../state/settingsStore')
    useSettingsStore.setState({ haptics: false })
    const { default: LightsCheck } = await import('../components/LightsCheck')
    // after the imports: the real library puts its own there as it loads
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
    const { useUiStore } = await import('../state/uiStore')
    const { controller } = await import('../services/controller')
    controller.init()
    await rtl.act(async () => { rtl.render(<LightsCheck />) })
    await rtl.act(async () => { useUiStore.getState().setLightsCheck(true) })
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete window.Capacitor
  })

  it('tries every way of sending until the owner sees it work, and remembers that one', async () => {
    native.obeys = 2
    await press('Start')
    expect(question()).toContain('Is the whole cabin red?')
    expect(cabin()).toBeUndefined()
    await press('No')
    expect(question()).toContain('Is it blue now?')
    await press('No')
    expect(question()).toContain('Is it green now?')
    expect(cabin()).toBe('<1000ff00>')
    await press('Yes')
    expect(native.calls).toContainEqual(['remember', 2])
    expect(question()).toContain('Is the front blue')
    expect(cabin()).toBe('<100000ff>')
    await press('Yes')
    expect(question()).toContain('dim')
    await press('Yes')
    await rtl.act(async () => { await vi.advanceTimersByTimeAsync(3000) })
    expect(question()).toContain('pulse')
    await press('Yes')
    await rtl.act(async () => { await vi.advanceTimersByTimeAsync(9000) })
    expect(question()).toContain('Clap your hands')
    expect(native.calls.at(-1)[1]).toBe('<040501>')
    await press('No') // no microphone in this one: not a fault
    expect(question()).toContain('Are they red now')
    await press('Yes')
    expect(document.body.textContent).toContain('Your lights do everything')
    await press('Share the report')
    expect(native.shared).toContain('ok')
    expect(native.shared).toContain('NO      Is it blue now?')
    expect(native.shared).toContain('linked: ffe2: write')
    expect(native.shared).not.toMatch(/7B:F7/i)
  })

  it('says so when nothing works, and leaves nothing remembered', async () => {
    native.obeys = 99
    await press('Start')
    for (let i = 0; i < 4; i += 1) await press('No')
    expect(document.body.textContent).toContain('The lights do not obey')
    expect(native.calls.some(([w]) => w === 'remember')).toBe(false)
  })

  it('puts your look back when it is closed half way', async () => {
    await press('Start')
    const { useUiStore } = await import('../state/uiStore')
    const { useLightStore } = await import('../state/lightStore')
    native.calls.length = 0
    await rtl.act(async () => { useUiStore.getState().setLightsCheck(false) })
    await rtl.act(async () => { await vi.advanceTimersByTimeAsync(600) })
    const { power, zones } = useLightStore.getState()
    expect(native.calls.map((c) => c[1])).toContain(power ? `<10${zones[1].hex.slice(1)}>` : '<0700>')
  })
})
