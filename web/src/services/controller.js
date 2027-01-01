import { getTransport } from './transport'
import { enqueue, onQueueError, clearQueue } from './commandQueue'
import { payloadPower, payloadRgb, payloadBrightness, payloadRgbMode, payloadSpeed, payloadMic, uiSpeedToFirmware } from '../protocol/frames'
import { payloadSymphonyA } from '../protocol/symphony'
import { hexToRgb } from '../protocol/hex'
import { PINNED_DEVICE, ENFORCE_PIN, isPinnedAddress } from '../config/device'
import { useConnectionStore } from '../state/connectionStore'
import { useLightStore } from '../state/lightStore'
import { useUiStore } from '../state/uiStore'
import { useSettingsStore } from '../state/settingsStore'
import { writeJson, readJson } from './storage'
import { haptics } from './haptics'
import { choose, recall } from './chosenLook'
import { autoCeiling, isDarkNow } from './smart'

/**
 * The only lighting API the UI touches.
 *
 * Each call updates the store immediately so the cabin map responds under your
 * thumb, then queues the actual write. The firmware never reports back, so the
 * store is always "what we last told it", never "what it says it is".
 */

const LAST_DROP_KEY = 'ambiance.lastDrop'
const DROP_PATIENCE_MS = 4000
let inited = false

const conn = () => useConnectionStore.getState()
const light = () => useLightStore.getState()

function hw() {
  return conn().device?.hw ?? PINNED_DEVICE.hw ?? 'A'
}

// Set by the services that import this one, or they would import each other
let giveBack = null // Music Sync turning itself off (musicSync.js)
let reach = null // open the link for something just touched (reconnect.js)
let dropped = null // the link dropped: get it back (reconnect.js)
// A look was chosen by hand while the lights were not ours to set: send it once they are
let chosen = false
// ... and how bright was part of it: a slider, a mood, a saved look
let chosenBright = false
const withBrightness = () => { chosenBright = chosen }

export function onHandsOn(fn) {
  giveBack = fn
}

export function onReach(fn) {
  reach = fn
}

export function onDrop(fn) {
  dropped = fn
}

/** Mark a human action so the ambient engine stands down, and Music Sync too. */
function manual(opts) {
  if (opts?.manual === false) return
  light().markManual()
  choose()
  if (useSettingsStore.getState().musicSync) controller.handsOn()
  else if (getTransport().selfHealing && !getTransport().isConnected()) {
    // The controller may take a moment (the car is only just starting). What was touched goes out
    // when it answers, rather than the control being dead until then.
    chosen = true
    reach?.()
  }
}

/** Choosing a colour, a mood or an effect with the lights off means "show me": they come on for it. */
function showIt(opts) {
  manual(opts)
  if (opts?.manual === false || light().power) return
  controller.setPower(true, { manual: false })
}

function send(key, bytes, intent, opts) {
  const t = getTransport()
  if (!t.isConnected()) return
  // The native link paces the commands itself and keeps only the newest of each kind
  if (t.selfHealing) t.send(bytes, intent).catch(() => {})
  else enqueue(key, () => t.send(bytes, intent), opts)
}

/** A colour or an effect ends the controller's own listening. The native link says so to it by itself. */
function stopListening() {
  if (light().activeMode?.family !== 'mic' || getTransport().selfHealing) return
  send('mic', payloadMic(hw(), false), { op: 'mic', on: false })
}

/**
 * The box has two speed knobs: RGB page (`<3e0X>`) and Symphony page (`<0b0X>`).
 * Type A gets both so whichever family is running already has the new speed.
 * Type B has a single global 0x38 frame.
 */
function pushSpeed(level) {
  const lvl = uiSpeedToFirmware(level)
  const dialect = hw()
  send(
    'speed:rgb',
    payloadSpeed(dialect, lvl, 'rgb'),
    { op: 'speed', level: lvl, family: 'rgb' },
    { coalesce: true },
  )
  if (dialect === 'A') {
    send(
      'speed:symphony',
      payloadSpeed(dialect, lvl, 'symphony'),
      { op: 'speed', level: lvl, family: 'symphony' },
      { coalesce: true },
    )
  }
}

export const controller = {
  init() {
    if (inited) return
    inited = true

    // The link that heals itself says how it stands; this only shows it
    getTransport().onLink?.((l) => {
      if (l.state === 'READY') {
        if (conn().status !== 'connected') {
          conn().setDevice(getTransport().currentDevice())
          conn().setStatus('connected')
        }
        if (l.trouble) conn().setError(new Error(l.detail))
      } else if (l.state === 'FAILED') {
        conn().setStatus('reconnecting')
        conn().setTrouble(l.trouble, l.detail)
      } else if (l.state === 'CONNECTING') {
        conn().setStatus(conn().status === 'reconnecting' || conn().status === 'connected' ? 'reconnecting' : 'connecting')
      } else {
        conn().setStatus('idle')
      }
    })

    // The two adverse choke points. Every failure path in the app funnels
    // through one of these, so the error haptic fires here and nowhere else —
    // putting it in individual catch blocks would double-buzz a single fault.
    getTransport().onDisconnect(async () => {
      if (getTransport().selfHealing) {
        // Mostly back within a second or two. Say so only if it is not.
        setTimeout(() => {
          if (conn().status !== 'reconnecting') return
          haptics.error()
          useUiStore.getState().showToast('The lights stopped answering. Trying again…', 'error')
        }, DROP_PATIENCE_MS)
        return
      }
      conn().setDevice(null)
      conn().setStatus('idle')
      clearQueue()
      if (useSettingsStore.getState().musicSync) return // handed over: expected, silent
      haptics.error()
      useUiStore.getState().showToast('Controller disconnected', 'error')
      await writeJson(LAST_DROP_KEY, { at: Date.now() })
      dropped?.()
    })

    onQueueError((err) => {
      conn().setError(err)
      haptics.error()
      useUiStore.getState().showToast('A command did not reach the controller', 'error')
    })
  },

  // ---------------------------------------------------------------- link

  async scan(timeoutMs = 12000) {
    conn().setStatus('scanning')
    conn().setError(null)
    try {
      const list = await getTransport().scan(timeoutMs, null)
      conn().setDevices(list)
      conn().setStatus(getTransport().isConnected() ? 'connected' : 'idle')
      return list
    } catch (err) {
      conn().setError(err)
      conn().setStatus('error')
      throw err
    }
  },

  /** Straight to the pinned MAC. No scan, no device list. [again]: after a drop, with nobody tapping anything. */
  async connectPinned({ again = false } = {}) {
    return controller.connect(PINNED_DEVICE.mac, {
      name: PINNED_DEVICE.name,
      hw: PINNED_DEVICE.hw,
      ...(again ? { again } : null),
    })
  },

  async connect(address, hint = {}) {
    if (ENFORCE_PIN && !isPinnedAddress(address)) {
      const err = new Error(
        `Ambiance is locked to ${PINNED_DEVICE.name} (${PINNED_DEVICE.mac}) and will not connect to another controller.`,
      )
      conn().setError(err)
      throw err
    }

    conn().setStatus('connecting')
    conn().setError(null)
    try {
      const device = await getTransport().connect(address, hint)
      conn().setDevice(device)
      conn().setStatus('connected')
      // The rarest event in the app gets the only multi-part pattern. This is
      // the single choke point for every connect path, manual or automatic.
      haptics.success()
      return device
    } catch (err) {
      conn().setError(err)
      conn().setStatus('error')
      conn().setTakingOver(false) // say so; what was chosen still goes out when the link does open
      throw err
    }
  },

  async disconnect() {
    clearQueue()
    await getTransport().disconnect()
    conn().setDevice(null)
    conn().setStatus('idle')
  },

  /** How long the link was down, for deciding whether to replay the welcome. */
  async lastDropAge() {
    const rec = await readJson(LAST_DROP_KEY, null)
    return rec?.at ? Date.now() - rec.at : Infinity
  },

  // ---------------------------------------------------------------- hands on

  /**
   * Someone reaches for the lights while Music Sync has them: that is the same as turning it off.
   * It lets go, the link opens, and `replay` then sends what the store holds by that time, so
   * everything touched in between arrives together.
   */
  handsOn() {
    if (!giveBack || !useSettingsStore.getState().musicSync) return
    chosen = true
    conn().setTakingOver(true)
    Promise.resolve(giveBack()).catch(() => conn().setTakingOver(false))
  },

  /** The store holds a look just chosen in one go (undo, a taught phrase): send it, or have it sent. */
  takeAsChosen() {
    light().markManual()
    if (useSettingsStore.getState().musicSync) controller.handsOn()
    else if (getTransport().isConnected()) controller.replay()
    else {
      chosen = true
      reach?.()
    }
    withBrightness()
  },

  /** Whether the link that just opened was opened for a look chosen by hand: 'bright' if it says how bright, else 'colour'. Asked once. */
  tookOver() {
    const was = chosen && (chosenBright ? 'bright' : 'colour')
    chosen = false
    chosenBright = false
    conn().setTakingOver(false)
    return was
  },

  /** Music Sync is on again: nothing chosen before it is waiting any more. */
  handsOff() {
    chosen = false
    chosenBright = false
    conn().setTakingOver(false)
  },

  /**
   * Everything the store says, an animation and lights-off included.
   * @param {{auto?: boolean}} [how] auto: the lights come on by themselves, so after dark not brighter than the night limit
   */
  replay({ auto = false } = {}) {
    const { power, activeMode, zones } = light()
    controller.setPower(power, { manual: false })
    if (!power) return
    const bare = { manual: false, show: false }
    const most = auto ? autoCeiling() : { 1: 9, 2: 9 }
    for (const id of [1, 2]) {
      controller.setColor(id, zones[id].hex, bare)
      controller.setBrightness(id, Math.min(zones[id].brightness, most[id]), bare)
    }
    if (activeMode) controller.setMode(activeMode, { manual: false })
  },

  /** Put the cabin back the way the driver left it: the look they chose, not what an effect last showed. */
  async restoreLastState() {
    await recall()
    controller.replay({ auto: true })
  },

  // ---------------------------------------------------------------- lights

  setPower(on, opts) {
    manual(opts)
    light().setPower(on)
    send('power', payloadPower(hw(), on), { op: 'power', on }, { coalesce: true })
  },

  setColor(zone, hex, opts) {
    showIt(opts)
    stopListening()
    if (opts?.show !== false) light().setZoneColor(zone, hex)
    const { r, g, b } = hexToRgb(hex)
    send(`color:${zone}`, payloadRgb(hw(), r, g, b, zone), { op: 'color', zone, r, g, b })
  },

  /** A colour that says how bright it is as well ("party", "bright red"): as bright as that, and no wish for how bright nights are to be. */
  setLight(zone, hex, level) {
    controller.setColor(zone, hex)
    withBrightness()
    controller.setBrightness(zone, level, { manual: false })
  },

  setBrightness(zone, level, opts) {
    manual(opts)
    if (opts?.manual !== false) withBrightness()
    if (opts?.show !== false) light().setZoneBrightness(zone, level)
    const l = Math.max(0, Math.min(9, Math.round(level)))
    // How bright someone wants it at night, by their own hand: automatic light keeps to that from now on
    if (opts?.manual !== false && l > 0 && isDarkNow()) {
      const { nightLevel, set } = useSettingsStore.getState()
      const next = zone === 3 ? { 1: l, 2: Math.min(l, nightLevel?.[2] ?? 3) } : { ...nightLevel, [zone]: l }
      set('nightLevel', next)
    }
    send(`bright:${zone}`, payloadBrightness(hw(), l, zone), { op: 'brightness', zone, level: l })
  },

  setRgbMode(index, name, opts) {
    showIt(opts)
    stopListening()
    light().setActiveMode({ family: 'rgb', index, name: name || `RGB ${index}` })
    send('mode', payloadRgbMode(hw(), index), { op: 'rgbMode', index }, { coalesce: true })
    pushSpeed(light().speed)
  },

  setSymphony(kind, mode, name, opts) {
    showIt(opts)
    stopListening()
    light().setActiveMode({ family: kind, index: mode, name: name || `${kind} ${mode}` })
    send('mode', payloadSymphonyA(kind, mode), { op: 'symphony', kind, mode }, { coalesce: true })
    pushSpeed(light().speed)
  },

  /**
   * The controller's own microphone: the lights move with any sound in the cabin, music from the
   * radio or a USB stick too, with nothing from the phone. It hears sound; it does not know words.
   * A colour ends it (the native link sends its "off" first).
   */
  setListening(opts) {
    showIt(opts)
    light().setActiveMode({ family: 'mic', index: 1, name: 'Lights listen' })
    send('mode', payloadMic(hw(), true), { op: 'mic', on: true }, { coalesce: true })
  },

  /** Any of the running looks, as it is saved: {family, index, name}. */
  setMode(mode, opts) {
    if (mode.family === 'mic') controller.setListening(opts)
    else if (mode.family === 'rgb') controller.setRgbMode(mode.index, mode.name, opts)
    else controller.setSymphony(mode.family, mode.index, mode.name, opts)
  },

  setSpeed(level, opts) {
    manual(opts)
    const lvl = Math.max(1, Math.min(6, Math.round(Number(level) || 1)))
    light().setSpeed(lvl)
    pushSpeed(lvl)
  },

  /** Leave an animation by re-sending the current static colours. */
  returnToStatic(opts) {
    manual(opts)
    const l = light()
    stopListening()
    l.clearMode()
    controller.setColor(1, l.zones[1].hex, { manual: false })
    controller.setColor(2, l.zones[2].hex, { manual: false })
  },

  /**
   * A mood is a pair: z1 = front cabin, z2 = handles & feet.
   * If a single zone is selected, only that half is written — picking
   * Handles & feet then tapping a mood must not repaint the dash.
   */
  applyMood(mood, opts) {
    showIt(opts)
    withBrightness()
    const zone = opts?.zone ?? light().selectedZone
    const paint = (id, half) => {
      controller.setColor(id, half.hex, { manual: false })
      controller.setBrightness(id, half.brightness, { manual: false })
    }
    if (zone === 1) {
      paint(1, mood.z1)
    } else if (zone === 2) {
      paint(2, mood.z2)
    } else {
      paint(1, mood.z1)
      paint(2, mood.z2)
    }
    light().setMood(mood.id)
  },

  applyFavorite(fav, opts) {
    showIt(opts)
    withBrightness()
    light().applyPair(fav.z1, fav.z2, null)
    controller.setColor(1, fav.z1.hex, { manual: false })
    controller.setBrightness(1, fav.z1.brightness, { manual: false })
    controller.setColor(2, fav.z2.hex, { manual: false })
    controller.setBrightness(2, fav.z2.brightness, { manual: false })
    if (fav.mode) controller.setMode(fav.mode, { manual: false })
  },
}
