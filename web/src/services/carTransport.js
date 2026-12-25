import { PINNED_DEVICE, isPinnedAddress } from '../config/device'
import { bytesToHex } from '../protocol/hex'
import { carCall, carJson, onCarEvent } from './carShell'

/**
 * The controller, from the car screen.
 *
 * The car's WebView has no Capacitor, so no Bluetooth plugin. The native car
 * code already owns a link to the controller (car/LightsController.java: one
 * GATT connection, writes queued one at a time), and this hands it the same
 * frames the phone would send. Same shape as nativeBleTransport, so the rest of
 * the app cannot tell the difference.
 *
 * Native → page: 'lights' events carry the link's state
 * (IDLE | CONNECTING | READY | FAILED) and, on a failure, why.
 */

const CONNECT_TIMEOUT_MS = 20000

let connected = false
let disconnectCb = null
let letGo = false // a disconnect we asked for is not a drop
let pending = null // { resolve, reject, timer }
// Off the car screen the link idles out on purpose (reconnect.js followCarScreen): not a fault
let shown = true

onCarEvent('screen', (ev) => {
  shown = !!ev?.shown
})

function settle(err) {
  const p = pending
  if (!p) return
  pending = null
  clearTimeout(p.timer)
  if (err) p.reject(err)
  else p.resolve()
}

onCarEvent('lights', (ev) => {
  const state = ev?.state
  const was = connected
  connected = state === 'READY'
  if (state === 'READY') {
    letGo = false // a new link: a drop from here on is a drop
    settle(null)
  }
  else if (state === 'FAILED') settle(new Error(ev?.detail || 'Could not reach the controller'))
  else if (state === 'IDLE' && pending) settle(new Error('Controller disconnected'))
  if (was && !connected) {
    if (letGo || !shown) letGo = false
    else disconnectCb?.()
  }
})

export const carTransport = {
  kind: 'car',

  isConnected: () => connected,
  currentDevice: () =>
    connected ? { address: PINNED_DEVICE.mac, name: PINNED_DEVICE.name, hw: PINNED_DEVICE.hw } : null,

  onDisconnect(cb) {
    disconnectCb = cb
  },

  /** The car reaches only the pinned controller, so the "scan" is just it. */
  async scan(_timeoutMs, onDevice) {
    const entry = { ...PINNED_DEVICE, address: PINNED_DEVICE.mac, rssi: null, isPinned: true }
    onDevice?.(entry)
    return [entry]
  },

  async connect(address, hint = {}) {
    if (!isPinnedAddress(address)) throw new Error('The car connects only to your controller')
    const now = carJson('lightsState', null)
    if (now?.state === 'READY') {
      connected = true
    } else {
      settle(new Error('Superseded'))
      await new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending = null
          reject(new Error('Controller did not respond'))
        }, CONNECT_TIMEOUT_MS)
        pending = { resolve, reject, timer }
        carCall('lightsConnect')
      })
    }
    return { address: PINNED_DEVICE.mac, name: hint.name || PINNED_DEVICE.name, hw: hint.hw || PINNED_DEVICE.hw }
  },

  async disconnect() {
    settle(new Error('Disconnected'))
    if (connected) letGo = true
    connected = false
    carCall('lightsDisconnect')
  },

  async send(bytes) {
    if (!connected) throw new Error('Not connected')
    // The native queue sends one frame at a time, in order
    carCall('lightsWrite', bytesToHex(bytes, ''))
  },
}
