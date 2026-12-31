import { SERVICE_UUID, CHAR_FFE1, CHAR_FFE2, classifyName, payloadMic, writeUuidFor } from '../protocol/frames'
import { PINNED_DEVICE, ENFORCE_PIN } from '../config/device'
import { storage } from './storage'

/**
 * Browser Web Bluetooth. Chrome/Edge/Android, and iOS Bluefy.
 *
 * Safari (including a Home Screen web app) has no Web Bluetooth, so this
 * module is never selected there. The chooser is required; iOS never
 * exposes a MAC.
 *
 * The real controller offers one way of writing, without an answer, on both of its channels (seen from
 * the A73 in the car, 2026-12-30). An iPhone asked to write with an answer to a channel that does not
 * offer it may simply never say anything, and every command after it waits behind that one. So only
 * what a channel offers is used, and nothing is waited for without a limit.
 */

/** An iPhone's own connecting never gives up by itself. */
const OPEN_MS = 12_000
const WRITE_MS = 1_500
/** As the command queue's own pace (commandQueue.js). */
const GAP_MS = 40
const WAY_KEY = 'ambiance.webWay'

let device = null // the one picked, kept to come back to without choosing it again
let server = null
let connectedHw = 'A'
let connectedName = ''
let ways = [] // [{ char, name, answered }], the likeliest first
let way = 0
let opening = null
let choosing = false
let lost = false // coming back to it has failed: the next tap on Connect asks which device
let disconnectCb = null
const log = []

function note(what) {
  if (log.length >= 100) log.shift()
  log.push(`${new Date().toTimeString().slice(0, 8)}  ${what}`)
}

function inTime(promise, ms, why) {
  let timer
  const late = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(why)), ms)
  })
  return Promise.race([promise, late]).finally(() => clearTimeout(timer))
}

function onGattDrop() {
  if (!server) return
  note('the link dropped')
  server = null
  ways = []
  disconnectCb?.()
}

// A page that slept (the phone was locked) may not have been told that the link went
if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && server && !server.connected) onGattDrop()
  })
}

async function pickDevice() {
  if (!navigator.bluetooth) {
    throw new Error(
      'This browser cannot talk Bluetooth. On iPhone, add Ambiance to the Home Screen for the app look. To drive the lights, use the Android app or open this site in Bluefy.',
    )
  }
  choosing = true
  try {
    return await navigator.bluetooth.requestDevice({
      filters: [{ name: PINNED_DEVICE.name }, { namePrefix: 'ATW-' }],
      optionalServices: [SERVICE_UUID],
    })
  } catch (err) {
    // closed without choosing, mostly because it was not in the list
    if (err?.name === 'NotFoundError') {
      throw new Error('No controller chosen. Not in the list? Close Ambiance and Cardi Magic on other phones: the lights listen to one at a time.')
    }
    throw err
  } finally {
    choosing = false
  }
}

/** Every way of writing this controller offers. */
async function waysOf(service, hw) {
  const first = writeUuidFor(hw)
  const out = []
  for (const uuid of [first, first === CHAR_FFE2 ? CHAR_FFE1 : CHAR_FFE2]) {
    let char
    try {
      char = await inTime(service.getCharacteristic(uuid), OPEN_MS, 'no such channel')
    } catch {
      continue
    }
    const p = char.properties
    const name = uuid.slice(4, 8)
    note(`${name}: ${p ? ['read', 'notify', 'write', 'writeWithoutResponse'].filter((k) => p[k]).join(' ') || 'nothing' : 'it does not say'}`)
    const silent = !p || !('write' in p) // a browser that does not say what a channel offers
    if (silent || p.writeWithoutResponse) out.push({ char, name, answered: false })
    if (silent || p.write) out.push({ char, name, answered: true })
  }
  return out
}

const nameOf = (w) => (w ? `${w.name}, ${w.answered ? 'answered' : 'no answers'}` : 'nothing')

function write({ char, answered }, payload) {
  const f = answered ? char.writeValueWithResponse : char.writeValueWithoutResponse
  // an older browser has one call for both
  return f ? f.call(char, payload) : char.writeValue(payload)
}

async function openLink(picked, hint) {
  picked.removeEventListener?.('gattserverdisconnected', onGattDrop)
  try {
    note('connecting')
    const gatt = await inTime(picked.gatt.connect(), OPEN_MS, 'The controller did not answer. Close Ambiance and Cardi Magic on other phones, then try again.')
    const service = await inTime(gatt.getPrimaryService(SERVICE_UUID), OPEN_MS, 'The controller did not answer')
    connectedName = picked.name || hint.name || PINNED_DEVICE.name
    connectedHw = hint.hw || classifyName(connectedName) || 'A'
    ways = await waysOf(service, connectedHw)
    if (!ways.length) throw new Error('This is not the ambient controller')
    const kept = await storage.getItem(WAY_KEY)
    way = Math.max(0, ways.findIndex((w) => nameOf(w) === kept))
    note(`linked; writing to ${nameOf(ways[way])}`)
    server = gatt
  } catch (err) {
    note(`no link: ${err?.message ?? err}`)
    ways = []
    server = null
    try {
      picked.gatt.disconnect() // a try left open would hold the controller
    } catch {
      /* it never opened */
    }
    throw err
  }
  picked.addEventListener('gattserverdisconnected', onGattDrop)
  // It may be moving to its own microphone, which would go on over every colour
  if (connectedHw === 'A') {
    try {
      await webBleTransport.send(payloadMic('A', false))
      await new Promise((r) => setTimeout(r, GAP_MS))
    } catch {
      /* the first real command says so */
    }
  }
  return { address: PINNED_DEVICE.mac, name: connectedName, hw: connectedHw }
}

/** One link at a time, whoever asks. */
function open(picked, hint) {
  opening ??= openLink(picked, hint).then(
    (d) => {
      lost = false
      return d
    },
    (err) => {
      lost = true
      throw err
    },
  ).finally(() => {
    opening = null
  })
  return opening
}

export const webBleTransport = {
  kind: 'web',

  isConnected: () => !!(server && server.connected),
  currentDevice: () =>
    server?.connected
      ? { address: PINNED_DEVICE.mac, name: connectedName, hw: connectedHw }
      : null,

  onDisconnect(cb) {
    disconnectCb = cb
  },

  /** The controller was chosen since the page opened: it can be linked again with no chooser, and so with no tap. */
  canReturn: () => !!device,

  async scan() {
    const picked = await pickDevice()
    const hw = classifyName(picked.name)
    return [
      {
        address: picked.id,
        name: picked.name || 'Unknown',
        rssi: null,
        hw,
        isPinned: picked.name === PINNED_DEVICE.name,
      },
    ]
  },

  /** @param {{again?: boolean}} hint again: after a drop, by itself. A chooser needs a tap, so none then. */
  async connect(_address, hint = {}) {
    if (opening) return opening
    if (hint.again) {
      if (!device || choosing) throw new Error('Tap Connect to choose the controller')
      return open(device, hint)
    }
    if (device && !lost) return open(device, hint)

    const picked = await pickDevice()
    const name = picked.name?.trim()
    if (ENFORCE_PIN && name && name !== PINNED_DEVICE.name) {
      throw new Error(
        `Ambiance is locked to ${PINNED_DEVICE.name} and will not connect to another controller.`,
      )
    }
    if (!picked.gatt) throw new Error('This device has no GATT connection')
    device = picked
    return open(picked, hint)
  },

  async disconnect() {
    server = null
    ways = []
    try {
      device?.removeEventListener('gattserverdisconnected', onGattDrop)
      device?.gatt?.disconnect()
    } catch {
      /* already gone */
    }
  },

  async send(bytes) {
    if (!server?.connected) throw new Error('Not connected')
    const payload = Uint8Array.from(bytes)
    let last = null
    for (let i = 0; i < ways.length; i += 1) {
      const w = ways[way]
      try {
        await inTime(write(w, payload), WRITE_MS, 'no answer')
        return
      } catch (err) {
        last = err
        note(`${nameOf(w)}: ${err?.message ?? err}`)
        if (!server?.connected) break
        way = (way + 1) % ways.length
      }
    }
    throw new Error(`GATT write failed: ${last?.message ?? last}`)
  },

  // Test my lights (lightsCheck.js): someone looked at the cabin

  async anotherWay() {
    if (!ways.length) return
    way = (way + 1) % ways.length
    note(`not obeyed: writing to ${nameOf(ways[way])}`)
  },
  async rememberWay() {
    if (!ways.length) return
    note(`obeyed: remembering ${nameOf(ways[way])}`)
    await storage.setItem(WAY_KEY, nameOf(ways[way]))
  },
  report: async () => log.join('\n'),
}
