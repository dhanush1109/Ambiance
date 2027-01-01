/**
 * The car screen (Android Auto).
 *
 * Android Auto gives Ambiance a bare drawing surface, and the native side
 * (android/.../car/CarWebHost.java) shows this same page on it, in a WebView
 * of its own, so the car looks and works like the phone app. That WebView has
 * no Capacitor. It carries one object instead, `window.AmbianceCar`, through
 * which the page reaches what Capacitor gives it on the phone: the app's saved
 * settings, the controller, and Music Sync.
 *
 * The native side talks back by calling `window.__ambianceCar.emit(type, data)`.
 */

export function carBridge() {
  return typeof window !== 'undefined' && window.AmbianceCar ? window.AmbianceCar : null
}

/** True only on the car screen. */
export function isCarShell() {
  return !!carBridge()
}

/** Call a bridge method; undefined if there is no bridge or the call throws. */
export function carCall(method, ...args) {
  const bridge = carBridge()
  if (!bridge || typeof bridge[method] !== 'function') return undefined
  try {
    return bridge[method](...args)
  } catch {
    return undefined
  }
}

/** A bridge method that answers in JSON. */
export function carJson(method, fallback, ...args) {
  const raw = carCall(method, ...args)
  if (raw == null || raw === '') return fallback
  try {
    return JSON.parse(raw)
  } catch {
    return fallback
  }
}

const handlers = new Map()

/** Hear the native side: 'lights' {state, detail}, 'musicSync' {on, by}. Returns an unsubscribe. */
export function onCarEvent(type, cb) {
  if (!handlers.has(type)) handlers.set(type, new Set())
  handlers.get(type).add(cb)
  return () => handlers.get(type)?.delete(cb)
}

if (typeof window !== 'undefined' && !window.__ambianceCar) {
  window.__ambianceCar = {
    emit(type, data) {
      for (const cb of handlers.get(type) ?? []) {
        try {
          cb(data)
        } catch {
          /* one listener's fault is not the others' */
        }
      }
    },
  }
}

/**
 * How much of each edge is Android Auto's, in CSS px. The page is drawn right into the rounded corners, as Android Auto's
 * own apps are; what is to be read or touched keeps clear of them, by the same variables as on a phone with a notch.
 */
function applyEdges(e) {
  const style = document.documentElement.style
  for (const [name, side] of [['--sat', 'top'], ['--sar', 'right'], ['--sab', 'bottom'], ['--sal', 'left']]) {
    if (Number.isFinite(e?.[side])) style.setProperty(name, `${e[side]}px`)
  }
}

/** Stamp the shell on <html>, so the car's few layout changes live in CSS. */
export function applyCarDataset() {
  if (typeof document === 'undefined' || !isCarShell()) return
  document.documentElement.dataset.shell = 'car'
  applyEdges(carJson('edges', null))
  onCarEvent('edges', applyEdges)
}
