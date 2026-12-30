/**
 * The voice sheet, as a picture: it holds still while you speak, a check means
 * done, and the question after a miss leaves the way it came. What it hears and
 * does is voiceFlow.test.jsx.
 */
// @vitest-environment jsdom
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'
import { render, screen, fireEvent, cleanup } from '@testing-library/react'
import { act } from 'react'

vi.mock('../voice/act', () => ({ act: vi.fn(async () => {}) }))

import VoiceSheet from '../components/VoiceSheet'
import EffectsScreen from '../screens/EffectsScreen'
import { type, useVoiceStore } from '../services/voice'
import { act as doIt } from '../voice/act'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'

const src = (p) => readFileSync(path.resolve(process.cwd(), `src/${p}`), 'utf8')
const put = (state) => act(() => useVoiceStore.setState(state))
/** What the big button shows, by the path it draws. */
const glyph = (name) => src('components/Icon.jsx').match(new RegExp(`\\n  ${name}: '([^']+)'`))[1]
const drawn = () => document.querySelector('.voice-mic path').getAttribute('d')

beforeEach(() => {
  useSettingsStore.setState({ haptics: false })
  useUiStore.setState({ tab: 'home', toast: null, sheets: [] })
  useVoiceStore.setState({ open: false, phase: 'ready', text: '', reply: '', failed: false, choices: [], why: null, teach: null })
  document.body.dataset.reduceMotion = '0'
  window.matchMedia = (q) => ({
    matches: false, media: q, onchange: null, addEventListener() {}, removeEventListener() {},
    addListener() {}, removeListener() {}, dispatchEvent: () => false,
  })
})
afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

describe('the voice sheet holds still', () => {
  it('keeps a line for the words and a row to type in, from the first moment', () => {
    render(<VoiceSheet />)
    put({ open: true, phase: 'listening', text: '' })
    const rows = () => [...document.querySelector('.voice').children].map((el) => el.className.split(' ')[0])
    const before = rows()
    expect(before).toEqual(['voice-mic', 'voice-head', 'voice-text', 'voice-type'])
    // the words arrive, and the answer: nothing is added, so nothing moves
    put({ text: 'make it blue' })
    expect(rows()).toEqual(before)
    put({ phase: 'thinking' })
    expect(rows()).toEqual(before)
    put({ phase: 'done', reply: 'Blue' })
    expect(rows()).toEqual(before)
    // seen, and reached, only when the microphone is not listening
    const css = src('components/VoiceSheet.css')
    expect(css).toMatch(/\.voice\.is-listening \.voice-type,\s*\.voice\.is-thinking \.voice-type\s*\{\s*visibility:\s*hidden/)
  })

  it('shows a check for what was done, and not for what was not', () => {
    render(<VoiceSheet />)
    put({ open: true, phase: 'done', failed: false, reply: 'Blue' })
    expect(drawn()).toBe(glyph('check'))
    put({ phase: 'done', failed: true, reply: 'The lights did not answer' })
    expect(drawn()).toBe(glyph('alert'))
    expect(document.querySelector('.voice').className).toMatch(/is-sorry/)
    // and the next turn starts clean
    put({ phase: 'listening' })
    expect(document.querySelector('.voice').className).not.toMatch(/is-sorry/)
  })

  it('hears from the voice service itself which of the two it was', async () => {
    vi.useFakeTimers()
    render(<VoiceSheet />)
    put({ open: true })
    doIt.mockRejectedValueOnce(new Error('The lights did not answer'))
    await act(async () => { type('make it blue') })
    expect(useVoiceStore.getState()).toMatchObject({ phase: 'done', failed: true, reply: 'The lights did not answer' })
    expect(drawn()).toBe(glyph('alert'))
    // and it does not stay sorry
    await act(async () => { type('make it blue') })
    expect(useVoiceStore.getState()).toMatchObject({ phase: 'done', failed: false })
    expect(drawn()).toBe(glyph('check'))
  })

  it('lets the question after a miss leave, instead of cutting it', () => {
    vi.useFakeTimers()
    render(<VoiceSheet />)
    put({ teach: { text: 'nani’s house', all: ['nani’s house'], look: {} } })
    expect(screen.getByRole('dialog', { name: 'Remember a phrase' })).toBeTruthy()
    fireEvent.click(screen.getByRole('button', { name: 'No' }))
    const going = document.querySelector('.voice-teach')
    expect(going.className).toMatch(/is-leaving/)
    expect(going.getAttribute('aria-hidden')).toBe('true')
    expect(going.textContent).toContain('nani’s house')
    act(() => { vi.advanceTimersByTime(140) })
    expect(document.querySelector('.voice-teach')).toBeNull()
    expect(src('components/VoiceSheet.jsx')).toMatch(/TEACH_EXIT_MS = 140/)
  })
})
