// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import * as rtl from '@testing-library/react'
import { themeAt } from '../engine/timeOfDay'
import { MOODS } from '../data/moods'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

const native = vi.hoisted(() => ({ answered: [], state: {} }))
vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  return { ...real, registerPlugin: (name, ...rest) => (name === 'Smart' ? { state: async () => native.state, answer: async (a) => void native.answered.push(a), forget: async () => {}, neverSleep: async () => {} } : real.registerPlugin(name, ...rest)) }
})

const at = (h, m = 0) => new Date(2026, 11, 27, h, m)
const look = { power: true, zones: { 1: { hex: '#d8b34a', brightness: 4 }, 2: { hex: '#7a4a0f', brightness: 2 } }, moodId: 'nocturne-gold' }

describe('what the lights do by themselves', () => {
  beforeEach(() => {
    localStorage.clear()
    native.answered = []
    native.state = { dawn: 386, dusk: 1085, dark: true, favourites: ['velvet-hour', 'midnight-ink'], offer: { part: 'evening', key: 'mood:nocturne-gold', look } }
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
  })
  afterEach(() => {
    rtl.cleanup()
    delete window.Capacitor
  })

  it('knows a winter evening from the clock on the wall', () => {
    const sun = { dawn: 386, dusk: 1085 } // 6:26 and 18:05
    expect(themeAt(at(12), sun).id).toBe('day')
    expect(themeAt(at(17, 30), sun).id).toBe('dusk')
    expect(themeAt(at(19), sun).id).toBe('night')
    expect(themeAt(at(19), null).id).toBe('dusk') // by the clock alone, an hour late
    expect(themeAt(at(6, 30), sun).id).toBe('dawn')
    expect(themeAt(at(3), sun).id).toBe('night')
  })

  it('puts the moods really used first, and loses none', async () => {
    const { usedFirst } = await import('../services/smart')
    const q = usedFirst(MOODS, ['velvet-hour', 'midnight-ink', 'gone'])
    expect(q.slice(0, 3).map((m) => m.id)).toEqual(['velvet-hour', 'midnight-ink', 'ember-drift'])
    expect(q).toHaveLength(MOODS.length)
    expect(usedFirst(MOODS, [])).toEqual(MOODS)
  })

  it('asks once, on the phone, and does as told', async () => {
    const { lookAround, useSmartStore } = await import('../services/smart')
    const { default: OfferCard } = await import('../components/OfferCard')
    await lookAround()
    await rtl.act(async () => { rtl.render(<OfferCard />) })
    expect(document.body.textContent).toContain('In the evening you mostly choose Nocturne Gold')
    await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button', { name: 'Yes' })) })
    expect(native.answered).toEqual([{ part: 'evening', key: 'mood:nocturne-gold', yes: true }])
    expect(useSmartStore.getState().offer).toBeNull()
    expect(document.querySelector('.offer')).toBeNull()
  })

  it('does not take an idea for a wish of how bright nights are to be', async () => {
    const { useSmartStore } = await import('../services/smart')
    const { useSettingsStore } = await import('../state/settingsStore')
    const { useLightStore } = await import('../state/lightStore')
    const { understand } = await import('../voice/understand')
    const { act: does } = await import('../voice/act')
    vi.useFakeTimers({ now: at(21) })
    useSmartStore.setState({ sun: { dawn: 386, dusk: 1085 } })
    useSettingsStore.setState({ nightLevel: { 1: 5, 2: 3 } })
    const bright = () => [1, 2].map((z) => useLightStore.getState().zones[z].brightness)
    for (const [words, level] of [['party', [9, 7]], ['something romantic', [4, 2]], ['bright red', [9, 9]]]) {
      await does(understand(words, {}).did)
      expect(bright(), words).toEqual(level)
      expect(useSettingsStore.getState().nightLevel, words).toEqual({ 1: 5, 2: 3 })
    }
    await does(understand('brightness 2', {}).did)
    expect(useSettingsStore.getState().nightLevel, 'that is one').toEqual({ 1: 2, 2: 2 })
    useSettingsStore.setState({ nightLevel: { 1: 5, 2: 3 } })
    vi.useRealTimers()
  })

  it('takes your own night brightness as the limit, but never one it set itself', async () => {
    const { useSmartStore } = await import('../services/smart')
    const { controller } = await import('../services/controller')
    const { useSettingsStore } = await import('../state/settingsStore')
    vi.useFakeTimers({ now: at(21) })
    useSmartStore.setState({ sun: { dawn: 386, dusk: 1085 } })
    controller.setBrightness(1, 7, { manual: false })
    expect(useSettingsStore.getState().nightLevel).toEqual({ 1: 5, 2: 3 })
    controller.setBrightness(1, 2)
    expect(useSettingsStore.getState().nightLevel).toEqual({ 1: 2, 2: 3 })
    vi.setSystemTime(at(13))
    controller.setBrightness(1, 9)
    expect(useSettingsStore.getState().nightLevel[1]).toBe(2)
    vi.useRealTimers()
  })
})
