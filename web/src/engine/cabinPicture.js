import sheet from '../assets/cabin/planes.webp'
import { CABIN } from '../data/cabinMap'
import { colorsFor } from '../data/effectGradients'

/**
 * The owner's car, rendered, in any light: for the car's screen.
 *
 * tools/cabin-render made the car once, each group of lamps by itself. What is kept are light maps: how much of the front
 * lamps' light, of the handles' and feet's, and of the moon's every point sends back. A look is their sum in the two colours
 * of the moment, in linear light, through the same curve as on the phone's own screens (android/.../ui/light/CabinPainter.kt).
 *
 * It is worked out here and not on the graphics chip: the picture has some 90,000 px on a car's screen, a matter of two or
 * three milliseconds, and nothing can be refused or lost on the way.
 */

const [W, H] = CABIN.px
let maps = null
let asked = null

export const cabinMaps = () => maps

/** Reads the maps, once. Null where a picture cannot be read back: then the drawn car stays (CarHero.jsx, MiniCar.jsx). */
export function loadCabin() {
  asked ??= new Promise((done) => {
    const img = new Image()
    img.onload = () => {
      try {
        const c = document.createElement('canvas')
        c.width = W * 4
        c.height = H
        const ctx = c.getContext('2d', { willReadFrequently: true })
        ctx.drawImage(img, 0, 0)
        const px = ctx.getImageData(0, 0, W * 4, H).data
        const plane = (n, back) => {
          const out = new Float32Array(W * H)
          for (let y = 0, i = 0; y < H; y++) for (let x = 0; x < W; x++, i++) out[i] = back[px[(y * W * 4 + n * W + x) * 4]]
          return out
        }
        const light = (most) => Float32Array.from({ length: 256 }, (_, i) => most * (i / 255) ** 3)
        const lamps = light(CABIN.top)
        maps = [plane(0, lamps), plane(1, lamps), plane(2, light(1)), plane(3, Float32Array.from({ length: 256 }, (_, i) => i))]
      } catch {
        maps = null
      }
      done(maps)
    }
    img.onerror = () => done(null)
    img.src = sheet
  })
  return asked
}

/* ---------------- another size: each px the mean of the light it stands for ---------------- */

function narrower(src, from, rows, to) {
  const out = new Float32Array(to * rows)
  const s = from / to
  for (let x = 0; x < to; x++) {
    const a = x * s
    const b = a + s
    const last = Math.min(from - 1, Math.ceil(b) - 1)
    for (let i = Math.floor(a); i <= last; i++) {
      const part = (Math.min(b, i + 1) - Math.max(a, i)) / s
      for (let y = 0; y < rows; y++) out[y * to + x] += src[y * from + i] * part
    }
  }
  return out
}

function turned(src, w, h) {
  const out = new Float32Array(w * h)
  for (let y = 0; y < h; y++) for (let x = 0; x < w; x++) out[x * h + y] = src[y * w + x]
  return out
}

const sizes = new Map()

/** The maps as [w] by [h]: the car upright, or lying with its nose to the right. Never larger than they are. */
export function cabinAt(w, h, lying = false) {
  const key = `${w} ${h} ${lying}`
  let s = sizes.get(key)
  if (s) return s
  const [across, down] = lying ? [h, w] : [w, h]
  const fit = (m) => {
    const t = narrower(turned(narrower(m, W, H, across), across, H), H, across, down) // one column of the car in each row
    if (!lying) return turned(t, down, across)
    for (let y = 0; y < across; y++) t.subarray(y * down, (y + 1) * down).reverse()
    return t
  }
  const [front, feet, moon, there] = maps.map(fit)
  s = { w, h, front, feet, moon, there }
  sizes.set(key, s)
  if (sizes.size > 6) sizes.delete(sizes.keys().next().value)
  return s
}

/* ---------------- light ---------------- */

const FINE = 4096
/** Linear light, 0 to 8, to the screen's byte, looked up by its root: finest in the dark, where steps would show as rings. */
const shown = Uint8Array.from({ length: FINE + 1 }, (_, i) => Math.round(255 * (1 - Math.exp(-1.15 * 8 * (i / FINE) ** 2)) ** 0.4545))
const byte = (v) => shown[v >= 8 ? FINE : (Math.sqrt(v * 0.125) * FINE) | 0]

const one = (v) => (v <= 0.04045 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)
const linear = (hex) => [1, 3, 5].map((i) => one(parseInt(hex.slice(i, i + 2), 16) / 255))

/** One part's light: its colour, as strong as its brightness of 0 to 9 makes it. */
export const lightOf = (hex, level, more = 1) => {
  const k = (Math.max(0, Math.min(9, level)) / 9) ** 1.6 * more
  return linear(hex).map((v) => v * k)
}

/** Fills [data], the px of a picture, with the car in [light]: red, green and blue of the front, then of the handles and feet. */
export function paintCabin(data, s, light) {
  const { front, feet, moon, there } = s
  const [f0, f1, f2, g0, g1, g2] = light
  for (let i = 0, o = 0; i < front.length; i++, o += 4) {
    const a = front[i]
    const b = feet[i]
    const m = moon[i]
    let r = a * f0 + b * g0 + m * 0.55
    let g = a * f1 + b * g1 + m * 0.63
    let u = a * f2 + b * g2 + m * 0.78
    const most = Math.max(r, g, u)
    if (most > 1.2) { // a lamp is white in its middle
      let t = Math.min(1, (most - 1.2) / 4.8)
      t = t * t * (3 - 2 * t) * 0.55
      r += (most - r) * t
      g += (most - g) * t
      u += (most - u) * t
    }
    r = byte(r)
    g = byte(g)
    u = byte(u)
    const k = there[i]
    if (k >= 254.5) {
      data[o] = r
      data[o + 1] = g
      data[o + 2] = u
      data[o + 3] = 255
    } else { // beside the car there is only its light, over whatever is behind
      const e = k + ((255 - k) * Math.max(r, g, u)) / 255
      const q = e > 0 ? 255 / e : 0
      data[o] = r * q
      data[o + 1] = g * q
      data[o + 2] = u * q
      data[o + 3] = e
    }
  }
}

/** How long an effect stays near one colour, by its speed of 1 to 6. */
const PER_COLOUR = [3200, 2500, 1900, 1400, 1000, 750]

/**
 * The light of a running effect: through the colours its name speaks of, one into the other, the feet half way round from
 * the front. A hint and no copy: the controller does not say what it shows.
 */
export function effectLight(name, speed, front, feet) {
  const ring = colorsFor(name).map((hex) => linear(hex))
  const per = PER_COLOUR[Math.max(0, Math.min(5, Math.round(speed || 3) - 1))]
  const at = (p, k) => {
    const i = Math.floor(p)
    const a = ring[i % ring.length]
    const b = ring[(i + 1) % ring.length]
    const t = p - i
    const s = t * t * (3 - 2 * t)
    return a.map((v, n) => (v + (b[n] - v) * s) * k)
  }
  return (ms) => [...at(ms / per, front), ...at(ms / per + ring.length / 2, feet)]
}

/* ---------------- a picture that changes ---------------- */

const TINY = 110 // CSS px
const STEP_MS = 33 // as often as Android Auto sends a picture
const FLOW_MS = 66
const still = () => document.body.dataset.reduceMotion === '1' || !!window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches

/**
 * Draws the car into [canvas] and keeps [frame], which holds it, in the middle of its parent, in whole px of the screen: what
 * is drawn is never stretched. By a timer and not by the screen's own beat, which a phone may stop in the car
 * (android/.../car/CarWebHost.java, keepDrawing).
 */
export function cabinPainter(frame, canvas) {
  const ctx = canvas.getContext('2d')
  const now = new Float32Array(6)
  let from = now.slice()
  let goal = () => now
  let flows = false
  let began = 0
  let over = 0
  let timer = null
  let s = null
  let image = null

  const draw = () => {
    if (!s) return
    paintCabin(image.data, s, now)
    ctx.putImageData(image, 0, 0)
  }

  const fit = () => {
    const box = frame.parentElement
    if (!maps || !box?.clientWidth || !box.clientHeight) return
    const px = window.devicePixelRatio || 1
    const k = Math.min(box.clientWidth / CABIN.width, box.clientHeight / CABIN.height) * px
    const w = Math.max(1, Math.round(CABIN.width * k))
    const h = Math.max(1, Math.round(CABIN.height * k))
    frame.classList.toggle('is-tiny', box.clientHeight < TINY)
    const middle = (all, mine) => `${Math.round((all * px - mine) / 2) / px}px`
    Object.assign(frame.style, { width: `${w / px}px`, height: `${h / px}px`, left: middle(box.clientWidth, w), top: middle(box.clientHeight, h) })
    const [cw, ch] = [Math.min(w, W), Math.min(h, H)]
    if (s?.w === cw && s.h === ch) return
    s = cabinAt(cw, ch)
    canvas.width = cw
    canvas.height = ch
    image = ctx.createImageData(cw, ch)
    draw()
  }

  const step = () => {
    timer = null
    if (document.hidden || !canvas.offsetParent) { // nobody sees it
      timer = setTimeout(step, 400)
      return
    }
    const at = performance.now()
    const t = over ? Math.min(1, (at - began) / over) : 1
    const k = 1 - (1 - t) ** 3
    const to = goal(at)
    for (let i = 0; i < 6; i++) now[i] = from[i] + (to[i] - from[i]) * k
    draw()
    if (t < 1 || flows) timer = setTimeout(step, t < 1 ? STEP_MS : FLOW_MS)
  }

  return {
    fit,
    /** To this light, [ms] long: six numbers, or a function of the time for light that moves. */
    show(next, ms = 240) {
      from = now.slice()
      flows = typeof next === 'function' && !still()
      const fixed = typeof next === 'function' ? next(0) : next
      goal = flows ? next : () => fixed
      began = performance.now()
      over = still() ? 0 : ms
      clearTimeout(timer)
      step()
    },
    end() {
      clearTimeout(timer)
    },
  }
}

/* ---------------- small pictures, a page of them ---------------- */

const queue = []
let working = false

function work() {
  const began = performance.now()
  while (queue.length && performance.now() - began < 8) queue.shift()()
  working = queue.length > 0
  if (working) setTimeout(work, 0)
}

/** Draws one look into [canvas], lying, when there is time. The answer takes it back. */
export function drawLook(canvas, z1, b1, z2, b2) {
  const job = () => {
    if (!maps) return
    const px = window.devicePixelRatio || 1
    const h = Math.min(W, Math.round(CARD_H * px))
    const s = cabinAt(Math.round((h * CABIN.height) / CABIN.width), h, true)
    canvas.width = s.w
    canvas.height = s.h
    const ctx = canvas.getContext('2d')
    const image = ctx.createImageData(s.w, s.h)
    paintCabin(image.data, s, [...lightOf(z1, b1), ...lightOf(z2, b2)])
    ctx.putImageData(image, 0, 0)
  }
  queue.push(job)
  if (!working) {
    working = true
    setTimeout(work, 0)
  }
  return () => {
    const i = queue.indexOf(job)
    if (i >= 0) queue.splice(i, 1)
  }
}

/** How high a card's picture is, in CSS px (components/cards.css). */
const CARD_H = 96
