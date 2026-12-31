// Drives Ambiance on the emulator against the virtual controller (box.py) and checks what the
// LIGHTS show, not what was sent.   node drive.mjs [scenario ...]      See README.md.
import { execFileSync, spawn } from 'node:child_process'
import { readFileSync, writeFileSync, appendFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url))
const ADB = join(process.env.LOCALAPPDATA, 'Android/Sdk/platform-tools/adb.exe')
const PY = process.env.BUMBLE_PYTHON // a Python with bumble installed
const SERIAL = process.env.SERIAL ?? 'emulator-5554'
// PKG=com.ambiance.hycross.desk with SERIAL=<a phone>: the test app beside the real one, and laptop-box.py already running
const PKG = process.env.PKG ?? 'com.ambiance.hycross'
const DESK = PKG.endsWith('.desk')
const adb = (...a) => execFileSync(ADB, ['-s', SERIAL, ...a], { encoding: 'utf8' }).trim()
const sh = (cmd) => adb('shell', cmd)
const wait = (ms) => new Promise((r) => setTimeout(r, ms))
const lights = () => JSON.parse(readFileSync(join(HERE, 'lights.json'), 'utf8'))
const ctl = (line) => appendFileSync(join(HERE, 'ctl.txt'), line + '\n')

async function until(what, test, ms = 8000) {
  const t0 = Date.now()
  let last
  while (Date.now() - t0 < ms) {
    try {
      last = await test()
      if (last) return Date.now() - t0
    } catch (e) {
      last = e.message
    }
    await wait(60)
  }
  throw new Error(`${what}: not within ${ms} ms (lights ${JSON.stringify(lights())})`)
}

// ---- the page, through its own debugging port
let ws
let seq = 0
const waiting = new Map()
async function attach() {
  ws?.close()
  let pid
  await until('the app runs', () => (pid = sh(`pidof ${PKG}`)), 15000)
  await until('its page', async () => {
    adb('forward', 'tcp:9333', `localabstract:webview_devtools_remote_${pid}`)
    const pages = await (await fetch('http://127.0.0.1:9333/json')).json()
    const p = pages.find((x) => x.type === 'page' && x.url.startsWith('https://localhost'))
    if (!p) return false
    ws = new WebSocket(p.webSocketDebuggerUrl)
    await new Promise((ok, no) => { ws.onopen = ok; ws.onerror = no })
    ws.onmessage = (m) => {
      const d = JSON.parse(m.data)
      waiting.get(d.id)?.(d)
      waiting.delete(d.id)
    }
    return true
  }, 20000)
}
async function page(js) {
  const id = ++seq
  const r = await new Promise((ok) => {
    waiting.set(id, ok)
    ws.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression: js, awaitPromise: true, returnByValue: true } }))
  })
  if (r.result?.exceptionDetails) throw new Error(r.result.exceptionDetails.exception?.description ?? 'page error')
  return r.result?.result?.value
}
const click = (sel) => page(`(() => { const b = ${sel}; if (!b) throw new Error('no such button'); if (b.disabled) throw new Error('that button is off'); b.click(); return true })()`)
const byText = (t) => `[...document.querySelectorAll('button')].find((b) => b.textContent.trim() === ${JSON.stringify(t)})`
const mood = (name) => click(`document.querySelector('[aria-label="Apply ${name}"]')`)
const pill = () => page(`document.querySelector('.app-link .statuspill').textContent`)
const musicOn = () => page(`document.querySelector('.music-sync .switch').getAttribute('aria-checked') === 'true'`)
const setMusic = async (on) => {
  if ((await musicOn()) === on) return
  await click(`document.querySelector('.music-sync .switch')`)
}
/** Afterglow opens over the page when Music Sync starts: close it, as a person would. */
const closeAfterglow = async () => {
  if (sh('dumpsys activity activities | grep -m1 topResumedActivity').includes('Afterglow')) sh('input keyevent BACK')
  await until('the page is in front', () => page(`document.visibilityState === 'visible'`))
}

const MOODS = {
  'Ember Drift': ['ff8a3d', 'c22f06', 7, 4],
  'Copper Lounge': ['ffb64a', 'a8480a', 5, 3],
  'Kinetic Red': ['ff2436', 'ff5a0a', 8, 5],
  'Blush Drive': ['ff6fa5', '7a1250', 6, 3],
}
const shows = (name) => {
  const [f, r, bf, br] = MOODS[name]
  const l = lights()
  return l.power && !l.listening && !l.effect && l.front === f && l.rear === r && l.bright[0] === bf && l.bright[1] === br
}
const until_shows = (name, ms) => until(`the lights show ${name}`, () => shows(name), ms)

// ---- the controller
let box
async function controller(...opts) {
  if (DESK) { ctl('zero'); return }
  if (box) { box.kill(); await wait(500) }
  sh('cmd bluetooth_manager disable'); await wait(2500)
  sh('cmd bluetooth_manager enable'); await wait(3500)
  box = spawn(PY, [join(HERE, 'box.py'), ...opts], { cwd: HERE, stdio: 'ignore' })
  await until('the controller is there', () => readFileSync(join(HERE, 'box.log'), 'utf8').includes('ready:'), 15000)
}
async function app({ fresh = true } = {}) {
  sh(`am force-stop ${PKG}`)
  if (fresh) sh(`run-as ${PKG} rm -f shared_prefs/ambiance_lights.xml`)
  await wait(500)
  sh('input keyevent WAKEUP'); sh('wm dismiss-keyguard')
  sh(`am start -W -n ${PKG}/com.ambiance.hycross.ClassicActivity`)
  await attach()
  await until('Home is up', () => page(`!!document.querySelector('[aria-label="Apply Ember Drift"]')`), 15000)
  await wait(1500) // the saved settings are in
  await setMusic(false)
}
const song = (title, artist, c1, c2, more = '') =>
  sh(`am start-foreground-service -n t.player/.Play --es title '${title}' --es artist '${artist}' --es c1 '${c1}' --es c2 '${c2}' --ei pos 5000 ${more}`)

async function watchMusic(ms) {
  const fronts = new Set(); const rears = new Set(); const levels = new Set()
  let rises = 0; let was = null; const t0 = Date.now()
  while (Date.now() - t0 < ms) {
    const l = lights()
    fronts.add(l.front); rears.add(l.rear); levels.add(l.bright[0])
    if (was !== null && l.bright[0] > was) rises += 1
    was = l.bright[0]
    await wait(25)
  }
  return { fronts: fronts.size, rears: rears.size, levels: [...levels].sort().join(''), risesASecond: +(rises / (ms / 1000)).toFixed(2) }
}

const SCENARIOS = {
  async tap() {
    await controller('nr'); await app()
    await until('the pill says On', async () => (await pill()) === 'On')
    for (const m of ['Kinetic Red', 'Ember Drift', 'Blush Drive']) { await mood(m); console.log('   ', m, await until_shows(m, 2500), 'ms') }
  },
  async answersOnly() {
    await controller('wr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000)
  },
  /** It starts out moving to its own microphone, and would ignore every colour: that has to be ended first. */
  async microphone() {
    await controller('nr', 'mic'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000)
    const said = readFileSync(join(HERE, 'box.log'), 'utf8'); const off = said.indexOf('<040500>'); const colour = said.search(/<(10|09|06)[0-9a-f]{6}>/)
    if (off < 0 || off > colour) throw new Error('a colour went out before its microphone was switched off')
  },
  async engineStart() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Blush Drive'); await until_shows('Blush Drive', 3000)
    for (let i = 0; i < 3; i += 1) {
      ctl('blink'); await until('it lost its power', () => lights().dark, 4000)
      console.log('    back by itself after', await until_shows('Blush Drive', 20000), 'ms')
      await wait(500)
    }
  },
  /** A fuel stop: Android closes Ambiance and the controller forgets everything. The same drive, so no welcome, but your look. */
  async fuelStop() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Blush Drive'); await until_shows('Blush Drive', 3000); await wait(600)
    sh(`am force-stop ${PKG}`); ctl('blink'); await until('it lost its power', () => lights().dark, 4000); await wait(2500)
    sh(`am start -W -n ${PKG}/com.ambiance.hycross.ClassicActivity`)
    console.log('    your look again after', await until_shows('Blush Drive', 20000), 'ms')
  },
  /** Bluetooth switched off and on: the page must say so, and the lights come back by themselves. */
  async bluetooth() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000)
    sh('cmd bluetooth_manager disable')
    console.log('    no longer says On after', await until('the page notices', async () => (await pill()) !== 'On', 6000), 'ms')
    await wait(4000); sh('cmd bluetooth_manager enable')
    console.log('    linked again', await until('linked again', async () => (await pill()) === 'On', 30000), 'ms after it came back')
    await mood('Copper Lounge'); await until_shows('Copper Lounge', 4000)
  },
  async touchFirst() {
    await controller('nr', 'off'); await app(); await wait(3000)
    await mood('Kinetic Red'); await wait(4000); await mood('Copper Lounge')
    ctl('on'); console.log('    lit', await until_shows('Copper Lounge', 45000), 'ms after the controller appeared')
  },
  async fragile() {
    await controller('nr', 'fragile'); await app(); await until('linked', async () => (await pill()) === 'On'); ctl('zero')
    for (let i = 0; i < 4; i += 1) for (const m of Object.keys(MOODS)) { await mood(m); await wait(30) }
    await mood('Ember Drift'); await until_shows('Ember Drift', 3000)
    const { lost, obeyed } = lights().count; console.log(`    ${obeyed} obeyed, ${lost} lost`)
    // a few may meet on the way, on a busy laptop more; what counts is where the lights end up, and that they stay there
    if (lost > 5) throw new Error('commands were sent too close together')
    await wait(900); if (!shows('Ember Drift')) throw new Error('not the look tapped last')
  },
  async music() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Blush Drive'); await until_shows('Blush Drive', 3000)
    song('Kick Test One Nobody Wrote', 'Nobody', '#ff2200', '#0033ff'); await wait(1500)
    await setMusic(true); await until('the music has them', () => lights().front !== 'ff6fa5', 8000)
    sh('input keyevent HOME'); await wait(1500)
    const m = await watchMusic(14000); console.log('   ', JSON.stringify(m))
    if (m.fronts < 5 || m.rears < 5 || m.levels.length < 3) throw new Error('they hardly moved')
    if (m.risesASecond > 3) throw new Error('more than three rises a second')
    ctl('blink'); await until('it lost its power', () => lights().dark, 4000)
    console.log('    the music is back after', await until('the music lights them again', () => { const l = lights(); return l.power && l.front !== 'ffffff' }, 20000), 'ms')
    sh(`am start -n ${PKG}/com.ambiance.hycross.ClassicActivity`); await wait(1500); await attach()
    await mood('Kinetic Red'); console.log('    taken back in', await until_shows('Kinetic Red', 2500), 'ms')
    await wait(4000); if (!shows('Kinetic Red')) throw new Error('something painted over the look')
    if (await musicOn()) throw new Error('Music Sync should be off')
    await setMusic(true); await until('the music again', () => lights().front !== 'ff2436', 8000)
    await wait(1500); await closeAfterglow(); await setMusic(false); console.log('    the look is back in', await until_shows('Kinetic Red', 3000), 'ms')
    song('x', 'y', '#ff2200', '#0033ff', '--ez pause true')
  },
  /**
   * How many beats Ambiance hears in the player's own sound, 30 s at a time. BEFORE="name=command;name=command": run on the
   * phone before each count, such as another app's equaliser switched on. Only when named.
   */
  async beats() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    song('Kick Test One Nobody Wrote', 'Nobody', '#ff2200', '#0033ff'); await wait(1500)
    await setMusic(true); await wait(2500); sh('input keyevent HOME')
    const lines = () => sh(`logcat -d -s AfterglowLights:I | grep " beats " || true`).split('\n').filter(Boolean)
    for (const step of (process.env.BEFORE ?? 'as it is=true').split(';')) {
      const [name, cmd] = [step.slice(0, step.indexOf('=')), step.slice(step.indexOf('=') + 1)]
      sh(cmd); const n = lines().length; const seen = new Set(); let rises = 0; let was = lights().bright[0]; let t0 = Date.now()
      await until('a count that began before', () => lines().length > n, 45000) // half of it is from before: not counted
      t0 = Date.now(); const m = lines().length
      while (lines().length === m && Date.now() - t0 < 45000) for (let i = 0; i < 40; i += 1) { const l = lights(); seen.add(l.bright.join('/')); if (l.bright[0] > was) rises += 1; was = l.bright[0]; await wait(25) }
      console.log(`    ${name}: ${lines().at(-1).replace(/^.*?: /, '')} | rises a second ${(rises / ((Date.now() - t0) / 1000)).toFixed(2)}, levels ${[...seen].length}`)
    }
    song('x', 'y', '#ff2200', '#0033ff', '--ez pause true')
  },
  async musicOff() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000)
    song('Kick Test One Nobody Wrote', 'Nobody', '#ff2200', '#0033ff'); await wait(1500)
    await setMusic(true); await until('the music', () => lights().front !== 'ff2436', 8000)
    await wait(1500); console.log('    on:', await musicOn(), await pill()); await closeAfterglow(); await setMusic(false); console.log('    on:', await musicOn(), await pill())
    console.log('    the look is back in', await until_shows('Kinetic Red', 3000), 'ms'); await wait(2500)
    if (!shows('Kinetic Red')) throw new Error('something painted over the look')
    song('x', 'y', '#ff2200', '#0033ff', '--ez pause true')
  },
  async effect() {
    await controller('nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await click(byText('Effects')); await wait(700)
    await click(`document.querySelectorAll('.effectcard')[0]`); await until('an effect runs', () => lights().effect === '040000', 3000)
    ctl('blink'); await until('it lost its power', () => lights().dark, 4000)
    await until('the effect comes back', () => lights().effect === '040000', 20000)
    await click(`[...document.querySelectorAll('[role=tab]')].find((b) => b.textContent.trim() === 'Music')`); await wait(700)
    await click(byText('Listen')); await until('the lights listen', () => lights().listening, 3000)
    await click(byText('Home')); await wait(400); ctl('+mic'); await wait(300)
    await mood('Ember Drift'); await until_shows('Ember Drift', 3000)
    await click(`document.querySelector('.dock .powerbtn, .dock [aria-label*="ights"], .dock button:last-of-type')`)
  },
  async deafToOneWay() {
    await controller('any', 'deaf-nr'); await app(); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await wait(1500)
    if (shows('Kinetic Red')) throw new Error('the test controller should have ignored that')
    await click(`document.querySelector('[aria-label="Settings"]')`); await wait(500); await click(byText('Test my lights'))
    await wait(500); await click(byText('Start'))
    const q = () => page(`document.querySelector('.lightscheck-ask h3')?.textContent ?? ''`)
    await until('the first question', async () => (await q()).includes('cabin red'), 15000); await wait(800)
    if (lights().front === 'ff0000') throw new Error('red already?')
    await click(byText('No')); await until('blue', () => lights().front === '0000ff' && lights().rear === '0000ff', 4000)
    await click(byText('Yes')); await until('the next question', async () => (await q()).includes('front blue')); await wait(500)
    if (lights().rear !== '00ff00') throw new Error('handles should be green')
    await click(`document.querySelector('.sheet-close')`); await wait(800)
    await app({ fresh: false }); await until('linked', async () => (await pill()) === 'On')
    await mood('Copper Lounge'); await until_shows('Copper Lounge', 3000); console.log('    remembered after a restart')
  },
  /** Eight minutes, so only when named: the link must not leave anything open behind it. */
  async fortyTries() {
    await controller('nr', 'off'); await app(); await wait(2000)
    const clients = () => Number(sh(`dumpsys bluetooth_manager | grep -c "${PKG}"`))
    const before = clients()
    for (let i = 0; i < 40; i += 1) { await mood(i % 2 ? 'Kinetic Red' : 'Ember Drift'); await wait(11500) }
    console.log(`    mentions of Ambiance among the Bluetooth clients: ${before} before, ${clients()} after`)
    await mood('Copper Lounge'); ctl('on'); console.log('    lit', await until_shows('Copper Lounge', 45000), 'ms after the controller appeared')
  },
  async silent() {
    // it swallows a few commands without a word, as one that is still starting might
    await controller('wr', 'silent'); await app(); await wait(3000)
    await mood('Kinetic Red'); await wait(5000); ctl('-silent')
    console.log('    lit', await until_shows('Kinetic Red', 45000), 'ms after it began to answer')
  },
}

// ---- a real phone and the car screen simulator (PKG=...desk SERIAL=<phone>, laptop-box.py running,
// Android Auto's head unit server started on the phone). Only when named.
let car
const carOn = async () => {
  writeFileSync(join(HERE, 'cmd.txt'), '')
  adb('forward', 'tcp:5277', 'tcp:5277')
  car = spawn('python', [join(HERE, 'head-unit.py'), 'car.ini'], { cwd: HERE, stdio: 'ignore', env: { ...process.env, HIDE: '1' } })
  await until('Android Auto is connected', () => sh('dumpsys activity services com.google.android.projection.gearhead').includes('projection.') && readFileSync(join(HERE, 'out.txt'), 'utf8').length > 200, 30000)
}
const carOff = async () => {
  if (!car) return
  appendFileSync(join(HERE, 'cmd.txt'), 'quit\n'); await wait(2500); car.kill(); car = null; await wait(1500)
}
/** As if it were the next morning: Ambiance closed, and the lights last linked long ago. Android starts its music listener again by itself. */
const nextMorning = async () => {
  await carOff()
  sh('input keyevent HOME'); await wait(600)
  sh(`run-as ${PKG} sh -c 'kill -9 $(pidof ${PKG}); sed -i "s/value=.[0-9]*. /value=\\"1\\" /" shared_prefs/ambiance_lights.xml'`)
  await until('its listener runs again', () => sh(`pidof ${PKG} || true`), 20000); await wait(1500)
}
const chosen = () => JSON.parse(sh(`run-as ${PKG} cat shared_prefs/CapacitorStorage.xml`).match(/ambiance\.chosen">(.*?)</)[1].replaceAll('&quot;', '"'))
const openPhone = async () => { sh(`am start -W -n ${PKG}/com.ambiance.hycross.ClassicActivity`); await attach(); await until('Home is up', () => page(`!!document.querySelector('[aria-label="Apply Ember Drift"]')`), 15000); await wait(1200) }
/** The brightness of the front as it goes, until [ms] are over. */
const levelsFor = async (ms) => { const seen = []; const t0 = Date.now(); while (Date.now() - t0 < ms) { const b = lights().bright[0]; if (b !== seen.at(-1)) seen.push(b); await wait(30) } return seen }

Object.assign(SCENARIOS, {
  async arrive() {
    await controller('nr'); ctl('on'); await openPhone(); await setMusic(false); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000); await wait(600)
    await nextMorning()
    const n = lights().count.obeyed
    await carOn(); console.log('    the car is connected')
    await until('something is said to the lights', () => lights().count.obeyed > n, 30000)
    const l = await levelsFor(5000); console.log('    brightness', l.join(' '), JSON.stringify(lights().bright))
    if (lights().front !== 'ff2436' || !lights().power) throw new Error('not your look')
    if (l[0] !== 1 && l[1] !== 1) throw new Error('no fade')
    // Maps for a while: the link is let go; then the page opens. The same drive: nothing may move.
    await wait(24000); const before = lights().count.obeyed
    await openPhone(); await until('linked', async () => (await pill()) === 'On'); await wait(4000)
    console.log('    opened later in the drive:', lights().count.obeyed - before, 'commands, brightness', JSON.stringify(lights().bright))
    if (lights().bright[0] === 1) throw new Error('it welcomed again')
    // off by hand, and Android Auto drops out for a moment
    await click(`document.querySelector('.dock .powerbtn, .dock [aria-label*="ights"], .dock button:last-of-type')`)
    await until('they are off', () => !lights().power, 3000); sh('input keyevent HOME'); await wait(23000)
    await carOff(); await carOn(); await wait(20000)
    if (lights().power) throw new Error('they came on again by themselves')
    console.log('    switched off stays off when Android Auto comes back')
    await carOff()
  },
  /** A spoken wish (say.sh first: "make it blue" or the like) while a song plays: it is done, and the song goes on. */
  async speak() {
    const state = () => /state=(?:PlaybackState \{state=)?([A-Z]+)/.exec(sh('dumpsys media_session').split('package=t.player')[1] ?? '')?.[1]
    const store = () => page(`document.querySelector('.voice')?.textContent ?? ''`)
    await controller('nr'); ctl('on'); song('Kick Test One Nobody Wrote', 'Nobody', '#ff2200', '#0033ff'); await openPhone(); await setMusic(false)
    await until('linked', async () => (await pill()) === 'On'); await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000)
    console.log('    the player:', state())
    await click(`document.querySelector('[aria-label="Tell the lights"]')`)
    await until('the song waits', () => state() === 'PAUSED', 4000)
    console.log('    done', await until('the lights do it', () => !shows('Kinetic Red'), 12000), 'ms after the song paused:', lights().front, lights().rear, '|', await store())
    await until('the song goes on', () => state() === 'PLAYING', 5000)
    // left at once: the song goes on, and the sheet is gone on the way back
    await wait(2500); await click(`document.querySelector('[aria-label="Tell the lights"]')`); await wait(150); sh('input keyevent HOME')
    await wait(3000); if (state() !== 'PLAYING') throw new Error(`left at once, and the song is ${state()}`)
    await openPhone(); if ((await store()).includes('Listening')) throw new Error('it still says Listening')
    // twice quickly
    for (let i = 0; i < 2; i += 1) { await click(`document.querySelector('[aria-label="Tell the lights"], .voice button')`); await wait(120) }
    await wait(9000); if (state() !== 'PLAYING') throw new Error(`tapped twice, and the song is ${state()}`)
    song('x', 'y', '#ff2200', '#0033ff', '--ez pause true')
  },
  /** Music Sync switched on with nothing playing: the lights stay as they are until a song does. */
  async musicWaits() {
    await controller('nr'); ctl('on'); song('x', 'y', '#ff2200', '#0033ff', '--ez pause true'); await openPhone(); await setMusic(false); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000); await wait(600)
    await setMusic(true); await wait(4000); if (!shows('Kinetic Red')) throw new Error('they changed with no song playing')
    song('Kick Test One Nobody Wrote', 'Nobody', '#ff2200', '#0033ff')
    console.log('    the song has them after', await until('the music', () => lights().front !== 'ff2436', 8000), 'ms', JSON.stringify(lights().bright))
    await wait(1500); await closeAfterglow(); await setMusic(false); await until_shows('Kinetic Red', 4000)
    song('x', 'y', '#ff2200', '#0033ff', '--ez pause true')
  },
  /**
   * "Listen when it opens in the car": say.sh first ("make it blue" or the like). Not as the car starts, but each time
   * someone opens Ambiance there. TILE: where its icon is in the car's app list (car-open.sh).
   */
  async carListens() {
    const heardSince = () => Number(sh(`logcat -d -s AmbianceEars:I | grep -c recorded || true`))
    const tap = async (x, y, ms) => { appendFileSync(join(HERE, 'cmd.txt'), `tap ${x} ${y}\n`); await wait(ms) }
    const pick = async (tile) => { appendFileSync(join(HERE, 'cmd.txt'), 'keycode home\n'); await wait(1800); await tap(1240, 676, 2200); await tap(...tile.split(' '), 0) }
    const open = () => pick(process.env.TILE ?? '538 226')
    /** The last icon beside the screen is the app shown before this one: Maps, then Ambiance again. */
    const other = () => tap(1240, 462, 0)
    await openPhone(); await page(`document.querySelector('[aria-label="Settings"]').click()`); await wait(600)
    if (await page(`document.getElementById('car-listens').getAttribute('aria-checked') !== 'true'`)) await click(`document.getElementById('car-listens')`)
    await wait(600); sh('input keyevent HOME'); sh('logcat -c')
    await carOn(); await wait(3000); await open(); await wait(11000)
    if (heardSince()) throw new Error('it listened as the car started')
    console.log('    quiet as the car starts')
    for (const n of [1, 2]) { await other(); await wait(3500); await other(); console.log(`    opened (${n}): listened`, await until('it listens', () => heardSince() >= n, 22000), 'ms later'); await wait(4500) }
    console.log('   ', JSON.stringify(chosen().zones)); await carOff()
  },
  async tapFirst() {
    await controller('nr'); ctl('on'); await openPhone(); await setMusic(false); await until('linked', async () => (await pill()) === 'On')
    await mood('Kinetic Red'); await until_shows('Kinetic Red', 3000); await wait(600)
    await nextMorning(); ctl('off'); await wait(800)
    await carOn(); await wait(6000); await openPhone()
    await mood('Blush Drive'); await wait(2500)
    ctl('on'); console.log('    lit', await until_shows('Blush Drive', 60000), 'ms after the controller appeared')
    await wait(6000); if (!shows('Blush Drive')) throw new Error('something painted over it')
    if (chosen().moodId !== 'blush-drive') throw new Error(`saved: ${chosen().moodId}`)
    await carOff()
  },
})
const ONLY_NAMED = new Set(['fortyTries', 'arrive', 'tapFirst', 'musicWaits', 'speak', 'carListens', 'beats'])

const names = process.argv.slice(2)
let failed = 0
for (const n of names.length ? names : Object.keys(SCENARIOS).filter((n) => !ONLY_NAMED.has(n))) {
  const t = Date.now()
  try {
    await SCENARIOS[n]()
    console.log(`ok      ${n}  (${Math.round((Date.now() - t) / 1000)} s)`)
  } catch (e) {
    failed += 1
    console.log(`FAILED  ${n}: ${e.message}`)
  }
}
await carOff()
box?.kill()
ws?.close()
process.exit(failed ? 1 : 0)
