import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import EffectsScreen from '../screens/EffectsScreen'
import { FIRST, GROUPS, SHADES, friendlyName, inShade, labelFor } from '../data/effectGroups'
import { FAMILIES, modesFor } from '../protocol/catalog'
import { controller } from '../services/controller'
import { useConnectionStore } from '../state/connectionStore'
import { useLightStore } from '../state/lightStore'

/** The Effects page for someone who has never heard of a light controller. */
const every = GROUPS.flatMap((g) => g.effects)

describe('the 199 effects, sorted for a person', () => {
  it('loses none and repeats none', () => {
    const all = FAMILIES.flatMap((f) => modesFor(f.key).map((m) => `${f.key}:${m.index}`))
    expect(all).toHaveLength(199)
    expect(every.map((e) => e.id).sort()).toEqual([...all].sort())
  })

  it('names each in plain words, and no two in a group alike', () => {
    const jargon = /rgb|dazzle|colou?rful|seven|six|multi|cyan|gradient|contraction|extension|spectrum|chasing|closing|dynamic|transition|fantasy|\d-|-\d/i
    for (const g of GROUPS) {
      expect(new Set(g.effects.map((e) => e.label)).size, g.title).toBe(g.effects.length)
      for (const e of g.effects) expect(e.label, e.name).not.toMatch(jargon)
    }
    expect(friendlyName('Cyan Yellow Purple Extension')).toBe('Aqua, yellow & purple stretch')
    expect(friendlyName('Red White Red Flow')).toBe('Red & white flow')
    expect(friendlyName('RGB Color Flow')).toBe('Red, green & blue flow')
    expect(friendlyName('Colorful Welcome')).toBe('Rainbow welcome')
  })

  it('calls an effect the same whoever started it, and an unknown one by its own name', () => {
    expect(labelFor({ family: 'shadow', index: 43, name: 'Blue Light Shadow' })).toBe('Blue glow')
    expect(labelFor({ family: 'rgb', index: 99, name: 'Something New' })).toBe('Something New')
    expect(labelFor(null)).toBe('')
  })

  it('keeps every flashing effect out of Calm and Flowing', () => {
    for (const g of GROUPS.filter((x) => ['calm', 'flowing'].includes(x.key))) for (const e of g.effects) expect(e.name).not.toMatch(/flash|jump/i)
  })

  it('answers "blue" with blue ones, the ones that are only blue first', () => {
    const blue = inShade(GROUPS[0].effects, 'blue')
    expect(blue[0].label).toBe('Blue glow')
    for (const e of blue) expect(e.name).toMatch(/blue|cyan/i)
    for (const e of blue) expect(e.label).not.toMatch(/rainbow/i)
  })

  it('opens each group on eight different ones', () => {
    for (const g of GROUPS) {
      const first = g.effects.slice(0, FIRST)
      expect(new Set(first.map((e) => e.colours.join())).size, g.title).toBeGreaterThanOrEqual(6)
    }
  })
})

describe('the Effects page', () => {
  const cards = () => [...document.querySelectorAll('.effectcard-name')].map((e) => e.textContent)
  const tap = (name, role = 'button') => act(() => { fireEvent.click(screen.getByRole(role, { name })) })

  beforeEach(() => {
    useLightStore.setState({ activeMode: null, speed: 3 })
    useConnectionStore.setState({ status: 'connected' })
  })
  afterEach(() => {
    cleanup()
    vi.restoreAllMocks()
    useLightStore.setState({ activeMode: null })
    useConnectionStore.getState().reset()
  })

  it('opens on eight cards, with nothing to read or fill in first', () => {
    const { container } = render(<EffectsScreen />)
    expect(cards()).toHaveLength(FIRST)
    expect(container.querySelector('input')).toBeNull()
    expect([...container.querySelectorAll('[role=tab]')].map((t) => t.textContent)).toEqual(['Calm', 'Flowing', 'Party', 'Music'])
    expect(container.querySelector('.effects-active').contains(container.querySelector('[role=slider]')), 'speed waits for an effect').toBe(true)
  })

  it('shows the rest on request, under the eight that stay, and moves the keyboard to the first new one', () => {
    render(<EffectsScreen />)
    const before = cards()
    tap(`Show all ${GROUPS[0].effects.length} effects`)
    expect(cards()).toHaveLength(GROUPS[0].effects.length)
    expect(cards().slice(0, FIRST)).toEqual(before)
    expect(screen.queryByRole('button', { name: /^Show all/ })).toBeNull()
    expect(document.activeElement.textContent).toBe(cards()[FIRST])
  })

  it('filters by a tap on a colour, and a second tap takes it away', () => {
    render(<EffectsScreen />)
    tap('Blue')
    expect(screen.getByRole('button', { name: 'Blue' }).getAttribute('aria-pressed')).toBe('true')
    expect(cards()[0]).toBe('Blue glow')
    expect(screen.getByRole('button', { name: /^Show all/ }).textContent).toMatch(/blue effects$/)
    tap('Blue')
    expect(cards()[0]).toBe(GROUPS[0].effects[0].label)
  })

  it('never leaves an empty page: a colour a group does not have cannot be picked, or is dropped', () => {
    render(<EffectsScreen />)
    tap('White')
    tap('Music', 'tab')
    expect(screen.getByRole('button', { name: 'White' }).disabled).toBe(true)
    expect(screen.getByRole('button', { name: 'Any colour' }).getAttribute('aria-pressed')).toBe('true')
    expect(cards()).toHaveLength(FIRST)
    for (const g of GROUPS) for (const s of SHADES) if (inShade(g.effects, s.key).length === 0) expect([g.key, s.key]).toEqual(['music', 'white'])
  })

  it('sends the effect that was tapped, by the controller’s own number and name', () => {
    const rgb = vi.spyOn(controller, 'setRgbMode').mockImplementation(() => {})
    const other = vi.spyOn(controller, 'setSymphony').mockImplementation(() => {})
    render(<EffectsScreen />)
    tap('Rainbow fade')
    expect(rgb).toHaveBeenCalledWith(1, 'Rainbow Gradient')
    tap('Orange glow')
    expect(other).toHaveBeenCalledWith('shadow', 48, 'Orange Light Shadow')
  })

  it('offers its speed and a way to stop it while an effect runs, and only then', () => {
    const stop = vi.spyOn(controller, 'returnToStatic').mockImplementation(() => {})
    const { container } = render(<EffectsScreen />)
    const speed = () => container.querySelector('.effects-active [role=slider]')
    expect(speed().getAttribute('aria-disabled')).toBe('true')
    act(() => { useLightStore.setState({ activeMode: { family: 'dazzle', index: 53, name: 'Blue Wave' } }) })
    expect(speed().getAttribute('aria-disabled')).toBeNull()
    expect(speed().getAttribute('aria-valuetext')).toBe('Speed 3 of 6')
    expect(container.querySelector('.effects-active').textContent).toBe('Blue waveStopSlowFast')
    tap('Stop')
    expect(stop).toHaveBeenCalled()
  })

  it('has no speed to offer while the lights listen: the sound sets the pace', () => {
    const { container } = render(<EffectsScreen />)
    act(() => { useLightStore.setState({ activeMode: { family: 'mic', index: 0, name: 'Listening' } }) })
    expect(container.querySelector('.effects-active [role=slider]')).toBeNull()
    expect(container.querySelector('.effects-active').textContent).toBe('ListeningStop')
  })
})
