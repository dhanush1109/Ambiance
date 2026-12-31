// What Google makes of a wish said to the car's voice button, on a real phone with the car screen simulator.
//   SERIAL=<phone> node gemini.mjs open.wav ...      16 kHz, one channel. A picture of the car screen after each, in shots/.
import { execFileSync, spawn } from 'node:child_process'
import { appendFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs'
import { basename, dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
const HERE = dirname(fileURLToPath(import.meta.url)), SHOTS = process.env.SHOTS ?? join(HERE, 'shots')
const ADB = join(process.env.LOCALAPPDATA, 'Android/Sdk/platform-tools/adb.exe')
const sh = (c) => execFileSync(ADB, ['-s', process.env.SERIAL, 'shell', c], { encoding: 'utf8', maxBuffer: 1e8 }).trim(), wait = (ms) => new Promise((r) => setTimeout(r, ms))
const say = (l) => appendFileSync(join(HERE, 'cmd.txt'), l + '\n')
mkdirSync(SHOTS, { recursive: true })
execFileSync(ADB, ['-s', process.env.SERIAL, 'forward', 'tcp:5277', 'tcp:5277']); writeFileSync(join(HERE, 'cmd.txt'), '')
const car = spawn('python', [join(HERE, 'head-unit.py'), 'car.ini'], { cwd: HERE, stdio: 'ignore', env: { ...process.env, HIDE: '1' } })
try {
  for (let i = 0; i < 60 && !(existsSync(join(HERE, 'out.txt')) && /successfully/.test(readFileSync(join(HERE, 'out.txt'), 'utf8'))); i += 1) await wait(500)
  await wait(Number(process.env.SETTLE ?? 14000)); say('keycode home'); await wait(2500); say(`screenshot ${join(SHOTS, 'start.png')}`); await wait(1000)
  for (const f of process.argv.slice(2)) {
    const n = basename(f, '.wav'); sh('logcat -c'); say(`mic play ${resolve(f)}`)
    for (const s of [6, 11, 16]) { await wait(s === 6 ? 6000 : 5000); say(`screenshot ${join(SHOTS, `${n}-${s}.png`)}`) }
    await wait(800)
    const log = sh(`logcat -d -v time | grep -E "AmbianceCarWeb|CarLights|AmbianceWish|AmbianceEars|CarApp.*ambiance|ambiance.*CarAppService" | grep -v adbd | cut -c7-190 | tail -8 || true`)
    console.log(`== ${n}\n${log || '(nothing reached Ambiance)'}`); say('keycode home'); await wait(3000)
  }
} finally { say('quit'); await wait(2500); car.kill() }
process.exit(0)
