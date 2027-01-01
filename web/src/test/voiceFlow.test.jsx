// @vitest-environment jsdom
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

globalThis.IS_REACT_ACT_ENVIRONMENT = true

/** From the microphone button to the lights, on the phone, with a stand-in for the native side. */

const text = (hex) => String.fromCharCode(...hex.match(/../g).map((h) => parseInt(h, 16)))
const native = vi.hoisted(() => ({ calls: [], sent: [], on: {}, answers: {} }))

vi.mock('@capacitor/core', async (original) => {
  const real = await original()
  const listeners = (name) => (type, cb) => {
    native.on[`${name}.${type}`] = cb
    return Promise.resolve({ remove() {} })
  }
  const hear = (lang) => {
    const a = native.answers[lang]
    queueMicrotask(() => native.on['Voice.voice']?.(Array.isArray(a) ? { type: 'heard', guesses: a, lang } : { type: 'trouble', why: a ?? 'nothing' }))
  }
  const fakes = {
    Lights: {
      addListener: listeners('Lights'),
      connect: async () => native.on['Lights.lights']({ state: 'READY' }),
      disconnect: async () => {},
      write: async ({ hex }) => void native.sent.push(text(hex)),
      welcome: async () => ({ first: false }),
    },
    Voice: {
      addListener: listeners('Voice'),
      state: async () => native.on['Voice.voice']({ type: 'can', here: true, ready: ['en-IN', 'hi-IN'], possible: [] }),
      listen: async ({ lang }) => { native.calls.push(`listen ${lang}`); native.on['Voice.voice']({ type: 'listening' }); hear(lang) },
      again: async ({ lang }) => { native.calls.push(`again ${lang}`); hear(lang) },
      stop: async () => void native.calls.push('stop'),
    },
    MusicSync: { state: async () => ({ on: false, known: true, access: true }), start: async () => void native.calls.push('music'), stop: async () => void native.calls.push('nomusic'), addListener: () => {}, remember: async () => {} },
  }
  return { ...real, registerPlugin: (name, ...rest) => fakes[name] ?? real.registerPlugin(name, ...rest) }
})

let rtl
let store
let light
const later = (ms) => rtl.act(async () => { await vi.advanceTimersByTimeAsync(ms) })
const speak = async (answers) => {
  native.answers = answers
  native.sent.length = 0
  native.calls.length = 0
  await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button', { name: 'Tell the lights' })) })
  await later(400)
}
const sheet = () => document.querySelector('.voice')?.textContent ?? ''

describe('telling the lights', () => {
  beforeEach(async () => {
    vi.resetModules()
    vi.useFakeTimers()
    localStorage.clear()
    Object.assign(native, { calls: [], sent: [], answers: {}, on: {} })
    window.matchMedia = (q) => ({ matches: false, media: q, addEventListener() {}, removeEventListener() {} })
    rtl = await import('@testing-library/react')
    const { useSettingsStore } = await import('../state/settingsStore')
    useSettingsStore.setState({ haptics: false, welcomeAnimation: false })
    const { default: VoiceButton } = await import('../components/VoiceButton')
    const { default: VoiceSheet } = await import('../components/VoiceSheet')
    const { controller } = await import('../services/controller')
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
    store = (await import('../services/voice'))
    light = (await import('../state/lightStore')).useLightStore
    const { startAutoReconnect } = await import('../services/reconnect')
    controller.init()
    store.initVoice()
    await rtl.act(async () => { rtl.render(<><VoiceButton /><VoiceSheet /></>); startAutoReconnect() })
    await later(300)
  })

  afterEach(() => {
    rtl.cleanup()
    vi.useRealTimers()
    delete window.Capacitor
  })

  it('does what is said, says what it did, and puts itself away', async () => {
    await speak({ 'en-IN': ['front red and handles green'] })
    expect(native.calls).toEqual(['listen en-IN'])
    expect(native.sent).toContain('<10ff1a2e>')
    expect(native.sent).toContain('<0912e060>')
    expect(sheet()).toContain('Red, front · Green, feet')
    await later(2500)
    expect(store.useVoiceStore.getState().open).toBe(false)
  })

  it('reads the same recording in Hindi when English makes no sense of it, and starts with Hindi next time', async () => {
    await speak({ 'en-IN': ['light nearly car though'], 'hi-IN': ['लाइट नीली कर दो', 'लाइक नीली कर दो'] })
    expect(native.calls).toEqual(['listen en-IN', 'again hi-IN'])
    expect(native.sent).toContain('<061c55ff>')
    await later(3000)
    await speak({ 'hi-IN': ['थोड़ा कम करो'] })
    expect(native.calls).toEqual(['listen hi-IN'])
  })

  it('builds on what was said before', async () => {
    light.setState({ zones: { 1: { hex: '#112233', brightness: 6 }, 2: { hex: '#445566', brightness: 5 }, 3: { hex: '#112233', brightness: 6 } } })
    await speak({ 'en-IN': ['a little dimmer'] })
    expect(native.sent).toEqual(expect.arrayContaining(['<010105>', '<010204>']))
    await speak({ 'en-IN': ['a bit more'] })
    expect(native.sent).toEqual(expect.arrayContaining(['<010104>', '<010203>']))
  })

  it('turns the lights on for a brightness asked for in the dark', async () => {
    const lit = () => light.getState().power
    await speak({ 'en-IN': ['lights off'] })
    await speak({ 'en-IN': ['dimmer'] })
    expect(lit(), 'less light is no wish for light').toBe(false)
    await speak({ 'en-IN': ['turn off the back lights'] })
    expect(lit()).toBe(false)
    await speak({ 'en-IN': ['full brightness'] })
    expect(lit()).toBe(true)
    expect(native.sent).toContain('<0701>')
    await speak({ 'en-IN': ['lights off'] })
    await speak({ 'en-IN': ['a bit brighter'] })
    expect(lit()).toBe(true)
    const { useSettingsStore } = await import('../state/settingsStore')
    light.setState({ power: false })
    useSettingsStore.setState({ musicSync: true })
    await speak({ 'en-IN': ['brighter'] })
    expect(lit(), 'the music has the lights').toBe(false)
  })

  it('leaves a look for good, however much was changed in it since', async () => {
    const say = (wish) => speak({ 'en-IN': [wish] })
    const shown = () => [light.getState().zones[1].hex, light.getState().zones[2].hex].join(' ')
    for (const [look, since] of [
      ['party mode', []], ['party mode', ['too bright']], ['party mode', ['too bright', 'faster', 'dimmer']],
      ['party mode', ['front red']], ['party mode', ['front red', 'a bit dimmer']], ['velvet hour', ['front red', 'faster']],
    ]) {
      await say('blue')
      await say(look)
      for (const wish of since) await say(wish)
      await say(`${look} off`)
      expect(sheet(), since.join()).toContain('Back to the look before')
      expect(shown(), `${look}, ${since}`).toBe('#1c55ff #1c55ff')
    }
    // red is in "christmas", too, and is the look before it all the same
    await say('red')
    await say('christmas')
    await say('dimmer')
    await say('christmas off')
    expect(shown()).toBe('#ff1a2e #ff1a2e')
  })

  it('changes nothing when there is no look before the one that is to end', async () => {
    const party = { power: true, zones: { 1: { hex: '#ff1fb0', brightness: 9 }, 2: { hex: '#2b3cff', brightness: 7 } }, mode: null, moodId: null, speed: 3 }
    const { adopt, choose, saveNow } = await import('../services/chosenLook')
    adopt(party)
    choose()
    await saveNow()
    await speak({ 'en-IN': ['too bright'] })
    await speak({ 'en-IN': ['party mode off'] })
    expect(sheet()).toContain('There is no earlier look to go back to')
    expect(light.getState().zones[1]).toEqual({ hex: '#ff1fb0', brightness: 6 })
  })

  it('tells the lights their colours when told to stop, for it may be the phone that moves them', async () => {
    await speak({ 'en-IN': ['velvet hour'] })
    const before = light.getState()
    for (const wish of ['stop', 'stop wandering']) {
      await speak({ 'en-IN': [wish] })
      expect(sheet()).toContain('Still again')
      expect(native.sent, wish).toEqual(expect.arrayContaining([expect.stringMatching(/^<10[0-9a-f]{6}>$/), expect.stringMatching(/^<09[0-9a-f]{6}>$/)]))
    }
    expect(light.getState().zones).toEqual(before.zones)
    expect(light.getState().activeMoodId).toBe('velvet-hour')
    // not into the dark, and not over the music
    await speak({ 'en-IN': ['lights off'] })
    await speak({ 'en-IN': ['stop'] })
    expect(native.sent).toEqual([])
  })

  it('stops its own wandering where it is', async () => {
    await speak({ 'en-IN': ['blue'] })
    await speak({ 'en-IN': ['wander'] })
    await later(9000)
    const hex = light.getState().zones[1].hex
    expect(hex).not.toBe('#1c55ff')
    await speak({ 'en-IN': ['stop wandering'] })
    await later(9000)
    expect(native.sent).toEqual([])
    expect(light.getState().zones[1].hex).toBe(hex)
  })

  it('counts "dimmer" from how bright the cabin really is, where the car can tell', async () => {
    const real = { 1: 5, 2: 3 }
    light.setState({ power: true, zones: { 1: { hex: '#fff4e6', brightness: 9 }, 2: { hex: '#ffe9cc', brightness: 8 }, 3: { hex: '#fff4e6', brightness: 9 } } })
    window.AmbianceCar = { lit: () => JSON.stringify(real) } // the look is 9 and 8, and after dark the greeting holds it at 5 and 3
    try {
      await speak({ 'en-IN': ['dimmer'] })
      expect(native.sent).toEqual(['<010103>', '<010201>'])
      Object.assign(real, { 1: 3, 2: 1 })
      await speak({ 'en-IN': ['front a bit brighter'] })
      expect(native.sent).toEqual(['<010104>'])
      // what this very wish has set counts, and not what the car knew before it
      await speak({ 'en-IN': ['party but not too bright'] })
      expect(native.sent.filter((f) => f.startsWith('<01'))).toEqual(['<010109>', '<010207>', '<010106>', '<010204>'])
      // an older app cannot say, or does not know
      for (const lit of [undefined, () => null, () => 'null']) {
        light.getState().setZoneBrightness(3, 8)
        window.AmbianceCar = { lit }
        await speak({ 'en-IN': ['dimmer'] })
        expect(native.sent).toEqual(['<010106>', '<010206>'])
      }
    } finally {
      delete window.AmbianceCar
    }
  })

  it('goes back to the look before', async () => {
    await speak({ 'en-IN': ['blue'] })
    await speak({ 'en-IN': ['something romantic'] })
    await speak({ 'en-IN': ['go back'] })
    expect(native.sent).toContain('<101c55ff>')
    expect(light.getState().zones[1].hex).toBe('#1c55ff')
  })

  it('surprises with a ready-made look, and says which', async () => {
    const chance = vi.spyOn(Math, 'random').mockReturnValue(0.999)
    await speak({ 'en-IN': ['surprise me'] })
    expect(sheet()).toContain('Midnight Ink')
    expect(light.getState().activeMoodId).toBe('midnight-ink')
    await speak({ 'en-IN': ['surprise me'] })
    expect(sheet()).toContain('Ash Rose') // the one before it in the list: Midnight Ink is there, and Bright White is for finding things
    chance.mockRestore()

    const { act } = await import('../voice/act')
    const offered = []
    const first = (looks) => { offered.push(looks.map((m) => m.id)); return looks[0] }
    const surprise = async (zone) => { let told; await rtl.act(async () => { told = await act([{ do: 'surprise', zone }], first) }); return told }
    expect(await surprise(3)).toBe('Ember Drift')
    const { hex } = light.getState().zones[1]
    expect(await surprise(2)).toBe('Copper Lounge')
    expect(light.getState().zones[1].hex).toBe(hex)
    expect(offered[1]).toHaveLength(12)
    expect(offered.flat()).not.toContain('clear-cabin')
    expect(offered[1]).not.toContain('ember-drift')
  })

  it('does nothing with other talk', async () => {
    await speak({ 'en-IN': ['call my brother about the red car'], 'hi-IN': ['कॉल माय ब्रदर'] })
    expect(native.sent).toEqual([])
    expect(sheet()).toContain('I’m not sure what you mean')
  })

  it('is taught a phrase by putting it right by hand', async () => {
    const { controller } = await import('../services/controller')
    await speak({ 'en-IN': ['nanis house'], 'hi-IN': ['नानी का घर'] })
    expect(native.sent).toEqual([])
    await rtl.act(async () => { store.stopTalking() })
    await rtl.act(async () => { controller.setColor(3, '#aabbcc') })
    await later(2000)
    expect(document.querySelector('.voice-teach').textContent).toMatch(/nanis house|नानी का घर/)
    await rtl.act(async () => { rtl.fireEvent.click(rtl.screen.getByRole('button', { name: 'Remember' })) })
    await rtl.act(async () => { controller.setColor(3, '#000001') })
    await later(500)
    await speak({ 'en-IN': ['Nani’s house'] })
    expect(native.sent).toContain('<10aabbcc>')
  })

  it('says why when it cannot hear, in words that help', async () => {
    await speak({ 'en-IN': 'microphone' })
    expect(sheet()).toContain('The microphone is busy')
    await speak({ 'en-IN': 'nothing' })
    expect(sheet()).toContain('I didn’t hear anything')
  })

  it('puts itself away when it is cut off, by leaving the screen or talking to the car', async () => {
    await speak({ 'en-IN': 'stopped' })
    expect(store.useVoiceStore.getState().open).toBe(false)
    await speak({ 'en-IN': ['blue'] }) // and the next tap listens at once
    expect(native.sent).toContain('<061c55ff>')
  })

  it('does what is typed', async () => {
    await rtl.act(async () => { store.openVoice() })
    const box = rtl.screen.getByLabelText('Type what the lights should do')
    await rtl.act(async () => { rtl.fireEvent.change(box, { target: { value: 'aage laal peeche neela' } }) })
    native.sent.length = 0
    await rtl.act(async () => { rtl.fireEvent.submit(box.closest('form')) })
    await later(200)
    expect(native.sent).toContain('<10ff1a2e>')
    expect(native.sent).toContain('<091c55ff>')
  })

  it('dims the music’s light rather than ending it', async () => {
    const { useSettingsStore } = await import('../state/settingsStore')
    await speak({ 'en-IN': ['follow the music'] })
    expect(native.calls).toContain('music')
    await speak({ 'en-IN': ['too bright'] })
    expect(useSettingsStore.getState().musicSync).toBe(true)
    expect(useSettingsStore.getState().musicLevel).toBe(6)
    expect(native.calls).not.toContain('nomusic')
  })
})
