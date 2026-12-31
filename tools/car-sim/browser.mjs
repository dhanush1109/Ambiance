// The web page in Chrome on the emulator, over real Web Bluetooth, against the virtual controller.
//   BUMBLE_PYTHON=... node browser.mjs       (web/dist must be built). What Bluefy on an iPhone uses is the same API.
import { execFileSync, spawn } from 'node:child_process'
import { appendFileSync, readFileSync, createReadStream, existsSync, statSync } from 'node:fs'
import { createServer } from 'node:http'
import { dirname, extname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const HERE = dirname(fileURLToPath(import.meta.url)), DIST = join(HERE, '../../web/dist')
const ADB = join(process.env.LOCALAPPDATA, 'Android/Sdk/platform-tools/adb.exe')
const adb = (...a) => execFileSync(ADB, ['-s', 'emulator-5554', ...a], { encoding: 'utf8' }).trim(), sh = (c) => adb('shell', c)
const wait = (ms) => new Promise((r) => setTimeout(r, ms))
const lights = () => JSON.parse(readFileSync(join(HERE, 'lights.json'), 'utf8'))
const ctl = (l) => appendFileSync(join(HERE, 'ctl.txt'), l + '\n')
async function until(what, test, ms = 10000) {
  const t0 = Date.now()
  while (Date.now() - t0 < ms) { try { if (await test()) return Date.now() - t0 } catch { /* not yet */ } await wait(100) }
  throw new Error(`${what}: not within ${ms} ms; lights ${JSON.stringify(lights())}`)
}
const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.webmanifest': 'application/manifest+json' }
const web = createServer((q, r) => {
  let f = join(DIST, decodeURIComponent(new URL(q.url, 'http://x').pathname)); if (!existsSync(f) || statSync(f).isDirectory()) f = join(DIST, 'index.html')
  r.writeHead(200, { 'content-type': TYPES[extname(f)] ?? 'application/octet-stream' }); createReadStream(f).pipe(r)
}).listen(4173, '127.0.0.1')
/** Tap what the screen says (Chrome's own chooser is not part of the page). */
async function tap(re, ms = 15000) {
  let xy
  await until(`"${re}" on the screen`, () => {
    sh('uiautomator dump /sdcard/u.xml >/dev/null 2>&1'); const x = sh('cat /sdcard/u.xml')
    for (const m of x.matchAll(/<node [^>]*?text="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/g)) if (re.test(m[1])) { xy = [(+m[2] + +m[4]) >> 1, (+m[3] + +m[5]) >> 1]; return true }
    return false
  }, ms)
  sh(`input tap ${xy[0]} ${xy[1]}`)
}
let ok = false, box
try {
  sh('am force-stop com.ambiance.hycross'); sh('am force-stop com.android.chrome')
  sh(`echo "chrome --disable-fre --no-first-run --no-default-browser-check" > /data/local/tmp/chrome-command-line`); sh('am set-debug-app --persistent com.android.chrome')
  for (const p of ['BLUETOOTH_SCAN', 'BLUETOOTH_CONNECT', 'ACCESS_FINE_LOCATION']) try { sh(`pm grant com.android.chrome android.permission.${p}`) } catch { /* this Chrome does not ask for it */ }
  sh('cmd bluetooth_manager disable'); await wait(2500); sh('cmd bluetooth_manager enable'); await wait(3500)
  box = spawn(process.env.BUMBLE_PYTHON, [join(HERE, 'box.py'), 'real'], { cwd: HERE, stdio: 'ignore' })
  await until('the controller is there', () => readFileSync(join(HERE, 'box.log'), 'utf8').includes('ready:'), 15000)
  adb('reverse', 'tcp:4173', 'tcp:4173'); sh('am start -W -a android.intent.action.VIEW -d http://localhost:4173/ com.android.chrome')
  adb('forward', 'tcp:9666', 'localabstract:chrome_devtools_remote')
  let p; await until('the page', async () => (p = (await (await fetch('http://127.0.0.1:9666/json')).json()).find((x) => x.type === 'page' && x.url.startsWith('http://localhost:4173'))), 20000)
  const ws = new WebSocket(p.webSocketDebuggerUrl); await new Promise((r) => { ws.onopen = r }); let id = 0; const w = new Map(); ws.onmessage = (m) => { const d = JSON.parse(m.data); w.get(d.id)?.(d) }
  const page = (e) => new Promise((r) => { w.set(++id, (d) => r(d.result?.exceptionDetails?.exception?.description ?? d.result?.result?.value)); ws.send(JSON.stringify({ id, method: 'Runtime.evaluate', params: { expression: e, returnByValue: true, awaitPromise: true, userGesture: true } })) })
  const press = (t) => page(`(() => { const b = [...document.querySelectorAll('button')].find((b) => b.offsetParent && !b.disabled && (b.textContent.trim() === ${JSON.stringify(t)} || b.getAttribute('aria-label') === ${JSON.stringify(t)})); if (!b) throw new Error('no button ${t}'); b.click(); return true })()`)
  await until('Home', () => page(`!!document.querySelector('[aria-label="Apply Ember Drift"]')`), 20000); await wait(7500) // the opening film
  try { await tap(/^No thanks$/i, 3000) } catch { /* Chrome asked nothing */ }
  console.log('bluetooth in this browser:', await page('!!navigator.bluetooth'), await press('Connect by MAC'))
  await tap(/ATW-FWD-AAA6/); await wait(700); await tap(/^Pair$/i)
  const pill = () => page(`document.querySelector('.app-link .statuspill').textContent`)
  console.log('linked in', await until('linked', async () => /On|AAA6/.test(await pill()), 15000), 'ms')
  await press('Apply Kinetic Red'); console.log('lit in', await until('red', () => { const l = lights(); return l.power && l.front === 'ff2436' && l.rear === 'ff5a0a' && l.bright[0] === 8 }, 4000), 'ms; the controller refused', lights().count.refused)
  await press('Tell the lights'); await wait(500)
  await page(`(() => { const i = document.querySelector('.voice-input'); Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(i, 'aage laal peeche neela'); i.dispatchEvent(new Event('input', { bubbles: true })) })()`); await wait(200); await press('Go')
  console.log('said "aage laal peeche neela":', await until('the wish', () => { const l = lights(); return l.front !== 'ff2436' && /ff$/.test(l.rear) }, 4000), 'ms', lights().front, lights().rear)
  ctl('blink'); await until('it lost its power', () => lights().dark, 5000)
  console.log('back by itself, no chooser, in', await until('lit again', () => { const l = lights(); return l.power && !l.dark && /ff$/.test(l.rear) }, 25000), 'ms')
  ok = true
} catch (e) { console.log('FAILED', e.message) }
box?.kill(); web.close(); sh('am clear-debug-app'); sh('rm -f /data/local/tmp/chrome-command-line'); console.log(ok ? 'ok      browser' : 'not ok'); process.exit(ok ? 0 : 1)
