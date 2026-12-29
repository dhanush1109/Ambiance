import { isCarShell, onCarEvent } from './carShell'
import { isNative, isIOS } from './platform'
import { lightsPlugin } from './lightsPlugin'

/**
 * The phone and the car screen run the same page over the same saved settings. When one of them (or
 * the native code) saves something, the native side tells the other: a 'saved' event with its key.
 * Nobody hears of their own.
 */
const handlers = new Map()

export function onSaved(key, cb) {
  if (!handlers.has(key)) handlers.set(key, new Set())
  handlers.get(key).add(cb)
  return () => handlers.get(key)?.delete(cb)
}

function heard(ev) {
  for (const cb of handlers.get(ev?.key) ?? []) {
    try {
      cb()
    } catch {
      /* one listener's fault is not the others' */
    }
  }
}

if (isCarShell()) onCarEvent('saved', heard)
else if (isNative() && !isIOS()) {
  lightsPlugin()
    .addListener('saved', heard)
    ?.catch?.(() => {})
}

/** Coming back to a page that slept: whatever changed meanwhile was not heard. */
if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState !== 'visible') return
    for (const key of handlers.keys()) heard({ key })
  })
}
