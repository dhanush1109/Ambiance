import { create } from 'zustand'

/**
 * Link to the pinned controller. Deliberately not persisted — connection state
 * must always be discovered fresh at launch, never assumed from last run.
 */
export const useConnectionStore = create((set) => ({
  /** idle | scanning | connecting | connected | reconnecting | error */
  status: 'idle',
  device: null,
  devices: [],
  error: null,
  attempt: 0,
  /** Music Sync is giving the lights back for something just touched: the link opens in a moment. */
  takingOver: false,

  /** Why the native link cannot open: 'away' | 'taken' | 'bluetooth' | 'permission' (LightsLink.kt); null: it can, or did not say. */
  trouble: null,

  setStatus: (status) => set({ status, ...(status === 'connected' ? { error: null, trouble: null, attempt: 0 } : null) }),
  setTrouble: (trouble, detail) => set({ trouble: trouble ?? null, ...(detail ? { error: String(detail) } : null) }),
  setDevice: (device) => set({ device }),
  setDevices: (devices) => set({ devices: Array.isArray(devices) ? devices : [] }),
  setError: (error) => set({ error: error ? String(error.message ?? error) : null }),
  setAttempt: (attempt) => set({ attempt }),
  setTakingOver: (takingOver) => set({ takingOver }),
  reset: () => set({ status: 'idle', device: null, devices: [], error: null, attempt: 0, takingOver: false, trouble: null }),
}))

export const isConnected = (s) => s.status === 'connected'
export const isBusy = (s) => s.status === 'scanning' || s.status === 'connecting'
