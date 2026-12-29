import { useConnectionStore, isConnected } from '../state/connectionStore'
import { useSettingsStore } from '../state/settingsStore'
import { getTransport } from '../services/transport'

/** The controller is linked, or Music Sync has it and gives it back the moment something is touched. */
export function useLinked() {
  const connected = useConnectionStore(isConnected)
  const takingOver = useConnectionStore((s) => s.takingOver)
  const musicSync = useSettingsStore((s) => s.musicSync)
  return connected || takingOver || musicSync
}

/**
 * Whether the light controls do anything. In the Android app and on the car screen, always: what is
 * touched before the controller answers goes out when it does (services/controller.js). Elsewhere
 * only while it is linked.
 */
export function useCanLight() {
  const linked = useLinked()
  return linked || !!getTransport().selfHealing
}
