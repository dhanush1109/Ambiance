// node watch.mjs <seconds>: what the lights do meanwhile (lights.json)
import { readFileSync } from 'node:fs'
const s = Number(process.argv[2] ?? 12), f = new Set(), r = new Set(), lv = new Set(); let rises = 0, was = null
const t0 = Date.now()
while (Date.now() - t0 < s * 1000) {
  try { const l = JSON.parse(readFileSync(new URL('lights.json', import.meta.url), 'utf8')); f.add(l.front); r.add(l.rear); lv.add(l.bright.join('/')); if (was !== null && l.bright[0] > was) rises += 1; was = l.bright[0] } catch {}
  await new Promise((x) => setTimeout(x, 25))
}
console.log(JSON.stringify({ frontColours: f.size, rearColours: r.size, levels: [...lv].sort(), risesASecond: +(rises / s).toFixed(2) }))
