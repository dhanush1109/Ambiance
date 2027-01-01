import { create } from 'zustand'
import { persist, createJSONStorage } from 'zustand/middleware'
import { storage, withoutSaving } from '../services/storage'
import { onCarEvent } from '../services/carShell'

/**
 * Afterglow's design: what moves behind the lyrics, on the phone and on the car screen. The
 * native side (android/.../afterglow/AfterglowDesigns.kt) reads the same saved value, under the
 * same key, and an Afterglow on screen follows a change at once.
 */
export const AFTERGLOW_DESIGNS = [
  { id: 'all', name: 'Full mix', sub: 'Everything, in the song’s mood' },
  { id: 'glow', name: 'Glow', sub: 'Stage lights through the haze' },
  { id: 'words', name: 'Words', sub: 'Big lyrics on a dark screen' },
  { id: 'aurora', name: 'Aurora', sub: 'Curtains of light' },
  { id: 'waves', name: 'Waves', sub: 'Lines of sound' },
  { id: 'galaxy', name: 'Galaxy', sub: 'A slow spiral of stars' },
]

const IDS = new Set(AFTERGLOW_DESIGNS.map((d) => d.id))

export const useAfterglowDesignStore = create()(
  persist(
    (set) => ({
      design: 'all',
      setDesign: (id) => {
        if (IDS.has(id)) set({ design: id })
      },
    }),
    {
      // AfterglowDesigns.kt reads this key (Capacitor Preferences' store): keep the two in step
      name: 'ambiance.afterglowDesign',
      version: 1,
      storage: createJSONStorage(() => storage),
      partialize: (s) => ({ design: s.design }),
    },
  ),
)

// Chosen on the car screen, or on the phone while the car shows this page
onCarEvent('afterglowDesign', (data) => {
  const id = data && data.design
  if (IDS.has(id) && useAfterglowDesignStore.getState().design !== id) {
    withoutSaving('ambiance.afterglowDesign', () => useAfterglowDesignStore.setState({ design: id }))
  }
})

// Chosen on Afterglow itself, which covers this page on the phone: read it again on coming back
if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') useAfterglowDesignStore.persist.rehydrate()
  })
}
