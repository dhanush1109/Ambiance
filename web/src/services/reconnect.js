import { controller, onDrop, onReach } from './controller'
import { getTransport, transportKind } from './transport'
import { useConnectionStore } from '../state/connectionStore'
import { useSettingsStore } from '../state/settingsStore'
import { isCarShell, onCarEvent } from './carShell'

/**
 * Keeps the link alive without nagging.
 *
 * Backoff grows so a controller that is genuinely off (car parked, ignition
 * out) does not sit there retrying every second and draining the phone.
 */

const BACKOFF_MS = [1000, 2000, 4000, 8000, 15000, 30000]

let timer = null
let stopped = true
let attempt = 0

/**
 * Safari has no Bluetooth at all. A browser that has it asks which device, and only after a tap; once
 * chosen, that one can be linked again without asking (webBleTransport.js).
 */
function needsATap() {
  const kind = transportKind()
  return kind === 'unavailable' || (kind === 'web' && !getTransport().canReturn?.())
}

export function isReconnecting() {
  return !stopped && timer !== null
}

export function startAutoReconnect() {
  // Settings load asynchronously on a device. Deciding before they arrive would
  // read the defaults, and could take the controller back from Music Sync.
  const saved = useSettingsStore.persist
  if (saved && !saved.hasHydrated()) {
    const unsub = saved.onFinishHydration(() => {
      unsub?.()
      startAutoReconnect()
    })
    return
  }
  if (!useSettingsStore.getState().autoReconnect) return
  // Music Sync has the controller while it is on
  if (useSettingsStore.getState().musicSync) return
  if (needsATap()) return
  if (getTransport().selfHealing) {
    reachForLights()
    return
  }
  stopped = false
  attempt = 0
  attemptConnect()
}

/** Ask the native link for the lights. It keeps trying by itself for as long as this page wants them. */
export function reachForLights() {
  if (getTransport().isConnected()) return
  if (useConnectionStore.getState().status !== 'reconnecting') useConnectionStore.getState().setStatus('connecting')
  controller.connectPinned().catch(() => {
    // said by the link itself (controller.init, onLink), which goes on trying
    if (useConnectionStore.getState().status === 'error') useConnectionStore.getState().setStatus('reconnecting')
  })
}

export function stopAutoReconnect() {
  stopped = true
  attempt = 0
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  const conn = useConnectionStore.getState()
  if (conn.status === 'reconnecting') conn.setStatus('idle')
}

async function attemptConnect() {
  if (stopped) return
  if (useSettingsStore.getState().musicSync) {
    stopAutoReconnect()
    return
  }
  if (getTransport().isConnected()) {
    attempt = 0
    return
  }

  const conn = useConnectionStore.getState()
  conn.setStatus(attempt === 0 ? 'connecting' : 'reconnecting')
  conn.setAttempt(attempt + 1)

  try {
    await controller.connectPinned({ again: true })
    attempt = 0
    timer = null
  } catch {
    if (stopped) return
    const delay = BACKOFF_MS[Math.min(attempt, BACKOFF_MS.length - 1)]
    attempt += 1
    conn.setStatus('reconnecting')
    timer = setTimeout(attemptConnect, delay)
  }
}

/**
 * The car screen keeps the link only while it is showing. When another app
 * takes the car screen, stop trying, and the car's link idles out
 * (lights/LightsLink.kt), so the phone app can have the controller. When
 * Ambiance is back on the car screen, connect again.
 */
export function followCarScreen() {
  if (!isCarShell()) return
  onCarEvent('screen', (ev) => {
    if (ev?.shown) startAutoReconnect()
    else stopAutoReconnect()
  })
}

/** The link dropped, unasked: get it back. (Android's own link does so by itself.) */
export function handleDrop() {
  if (!useSettingsStore.getState().autoReconnect) return
  if (useSettingsStore.getState().musicSync) return
  if (needsATap()) return
  stopped = false
  attempt = 0
  if (timer) clearTimeout(timer)
  timer = setTimeout(attemptConnect, BACKOFF_MS[0])
}

onDrop(handleDrop)
onReach(reachForLights)
