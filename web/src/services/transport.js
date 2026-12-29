import { bridgeTransport } from './bridgeTransport'
import { carTransport } from './carTransport'
import { isCarShell } from './carShell'
import { mockTransport } from './mockTransport'
import { phoneTransport } from './phoneTransport'
import { isIOS } from './platform'
import { webBleTransport } from './webBleTransport'

/**
 * Picks the right way to reach the controller:
 *   native       — the packaged app, BLE straight from the device
 *   car          — the same page on the Android Auto screen, through the car's native link
 *   web          — browser Web Bluetooth (Chrome, Bluefy)
 *   bridge       — local `npm run dev`, through server.py
 *   mock         — no hardware (VITE_TRANSPORT=mock)
 *   unavailable  — Safari / iPhone Home Screen: no Bluetooth API
 *
 * @typedef {{address: string, name: string, rssi: number|null,
 *            hw: 'A'|'B'|null, isPinned: boolean}} Device
 * @typedef {{op:'power',on:boolean}
 *          |{op:'color',zone:number,r:number,g:number,b:number}
 *          |{op:'brightness',zone:number,level:number}
 *          |{op:'rgbMode',index:number}
 *          |{op:'symphony',kind:string,mode:number}} Intent
 */

let cached = null

function isNative() {
  // Capacitor injects this global; checking it avoids importing @capacitor/core
  // in a plain browser where the package may not be installed yet.
  const c = typeof window !== 'undefined' ? window.Capacitor : null
  return !!(c && typeof c.isNativePlatform === 'function' && c.isNativePlatform())
}

export function getTransport() {
  if (cached) return cached

  if (isCarShell()) {
    cached = carTransport
  } else if (isNative()) {
    // An iPhone goes through the Bluetooth plugin, loaded lazily so its import never runs in a
    // browser. Android has a link of its own, shared with the car screen and Music Sync.
    cached = isIOS() ? createNativeProxy() : phoneTransport()
  } else if (import.meta.env?.VITE_TRANSPORT === 'mock') {
    cached = mockTransport
  } else if (typeof navigator !== 'undefined' && navigator.bluetooth) {
    cached = webBleTransport
  } else if (import.meta.env.DEV) {
    cached = bridgeTransport
  } else {
    cached = unavailableTransport
  }
  return cached
}

export function transportKind() {
  return getTransport().kind
}

/** Test seam. */
export function _setTransport(t) {
  cached = t
}

const IOS_BLE =
  'This iPhone cannot talk Bluetooth from Safari or a Home Screen app. Add Ambiance to the Home Screen for the app itself. To drive the lights, use the Android app, or open this site in Bluefy.'

const unavailableTransport = {
  kind: 'unavailable',
  isConnected: () => false,
  currentDevice: () => null,
  onDisconnect() {},
  async scan() {
    throw new Error(IOS_BLE)
  },
  async connect() {
    throw new Error(IOS_BLE)
  },
  async disconnect() {},
  async send() {
    throw new Error('Not connected')
  },
}

/**
 * Defers loading the BLE plugin until the first call, so a missing plugin can
 * never break app startup.
 */
function createNativeProxy() {
  let real = null
  const load = async () => {
    if (!real) real = (await import('./nativeBleTransport')).nativeBleTransport
    return real
  }
  let pendingDisconnectCb = null

  return {
    kind: 'native',
    isConnected: () => (real ? real.isConnected() : false),
    currentDevice: () => (real ? real.currentDevice() : null),
    onDisconnect(cb) {
      pendingDisconnectCb = cb
      if (real) real.onDisconnect(cb)
    },
    async scan(timeoutMs, onDevice) {
      const t = await load()
      if (pendingDisconnectCb) t.onDisconnect(pendingDisconnectCb)
      return t.scan(timeoutMs, onDevice)
    },
    async connect(address, hint) {
      const t = await load()
      if (pendingDisconnectCb) t.onDisconnect(pendingDisconnectCb)
      return t.connect(address, hint)
    },
    async disconnect() {
      const t = await load()
      return t.disconnect()
    },
    async send(bytes, intent) {
      const t = await load()
      return t.send(bytes, intent)
    },
  }
}
