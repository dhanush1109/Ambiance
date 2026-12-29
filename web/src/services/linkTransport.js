import { PINNED_DEVICE, isPinnedAddress } from '../config/device'
import { bytesToHex } from '../protocol/hex'

/**
 * The controller, through Ambiance's own native link (android/.../lights/LightsLink.kt).
 *
 * On Android the link lives in native code, one for the whole app: this page on the phone, the same
 * page on the car screen, and Music Sync all send through it. It paces the commands, comes back by
 * itself after a drop and shows again what the lights were showing. So this side only says when it
 * wants the lights, hands over commands, and follows what the link says about itself.
 *
 * Same shape as the other transports, plus:
 *   selfHealing          true: never retry from here, the link does
 *   onLink(cb)           every change: {state, detail, trouble}
 *   welcome()            true once a drive, for the first screen to ask: fade the cabin up
 *   anotherWay(), rememberWay(), report()    Test my lights
 *
 * @param {'car'|'native'} kind
 * @param {{on: (cb: (ev: object) => void) => void, state: () => any, connect: () => any,
 *          disconnect: () => any, write: (hex: string) => any, welcome: () => any,
 *          anotherWay: () => any, rememberWay: () => any, report: () => any,
 *          scan?: Function, hidden?: () => boolean}} native
 */
const CONNECT_TIMEOUT_MS = 20000

export function linkTransport(kind, native) {
  let wants = false // the page asked for the lights and has not let them go
  let connected = false
  let pending = null // { resolve, reject, timer }
  let disconnectCb = null
  let linkCb = null

  const settle = (err) => {
    const p = pending
    if (!p) return
    pending = null
    clearTimeout(p.timer)
    if (err) p.reject(err)
    else p.resolve()
  }

  const heard = (ev) => {
    if (!wants) return // Music Sync's link, not this page's
    const was = connected
    connected = ev?.state === 'READY'
    if (connected) settle(null)
    else if (ev?.state === 'FAILED') settle(Object.assign(new Error(ev.detail || 'Could not reach the controller'), { trouble: ev.trouble }))
    // Behind another app the link closes on purpose, and opens again with the page
    if (native.hidden?.() && !connected) return
    linkCb?.({ state: ev?.state, detail: ev?.detail ?? null, trouble: ev?.trouble ?? null })
    if (was && !connected) disconnectCb?.()
  }
  native.on(heard)

  const device = (hint = {}) => ({
    address: PINNED_DEVICE.mac,
    name: hint.name || PINNED_DEVICE.name,
    hw: hint.hw || PINNED_DEVICE.hw,
  })

  return {
    kind,
    selfHealing: true,

    isConnected: () => connected,
    currentDevice: () => (connected ? device() : null),

    onDisconnect(cb) {
      disconnectCb = cb
    },
    onLink(cb) {
      linkCb = cb
    },

    /** The link reaches only the pinned controller, so a "scan" is just it, unless the phone can look around. */
    async scan(timeoutMs, onDevice) {
      if (native.scan) return native.scan(timeoutMs, onDevice)
      const entry = { ...PINNED_DEVICE, address: PINNED_DEVICE.mac, rssi: null, isPinned: true }
      onDevice?.(entry)
      return [entry]
    },

    async connect(address, hint = {}) {
      if (!isPinnedAddress(address)) throw new Error('Ambiance connects only to your controller')
      wants = true
      if (connected) return device(hint)
      settle(new Error('Superseded'))
      await new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          pending = null
          reject(new Error('Controller did not respond'))
        }, CONNECT_TIMEOUT_MS)
        pending = { resolve, reject, timer }
        // open already (Music Sync's, or the other screen's): the link says so once it knows of this page
        Promise.resolve(native.connect()).catch((err) => settle(err))
      })
      return device(hint)
    },

    async disconnect() {
      settle(new Error('Disconnected'))
      wants = false
      connected = false
      await native.disconnect()
    },

    async send(bytes) {
      if (!connected) throw new Error('Not connected')
      await native.write(bytesToHex(bytes, ''))
    },

    welcome: async () => !!(await native.welcome()),
    anotherWay: async () => void (await native.anotherWay()),
    rememberWay: async () => void (await native.rememberWay()),
    report: async () => String((await native.report()) ?? ''),
  }
}
