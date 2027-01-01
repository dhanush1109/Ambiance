import { create } from 'zustand'
import { persist, createJSONStorage } from 'zustand/middleware'
import { storage, withoutSaving } from '../services/storage'
import { carCall, onCarEvent } from '../services/carShell'

/**
 * Afterglow's themes: what Show Afterglow puts on the car screen. Afterglow always paints
 * the song's colours, its particles and the light round the edge, moving with the music; the
 * theme chooses what sits on them. The car side (CarWebHost) reads the same saved value, under
 * the same key, so a theme picked on the phone is the one the car opens with.
 */
export const AFTERGLOW_THEMES = [
  { id: 'music', name: 'Music', sub: 'The lyrics, in the song’s colours' },
  { id: 'speed', name: 'Speed', sub: 'Your speed, with the trip under it' },
  { id: 'trip', name: 'Trip', sub: 'Distance, time, average and top speed' },
  { id: 'mix', name: 'Lyrics & speed', sub: 'The lyrics, your speed beneath' },
]

const IDS = new Set(AFTERGLOW_THEMES.map((t) => t.id))
export const isAfterglowTheme = (id) => IDS.has(id)

export const useAfterglowThemeStore = create()(
  persist(
    (set) => ({
      theme: 'music',
      setTheme: (id) => {
        if (!IDS.has(id)) return
        set({ theme: id })
        // On the car screen, an Afterglow already showing changes at once
        carCall('afterglowTheme', id)
      },
    }),
    {
      // CarWebHost reads this key (Capacitor Preferences' store): keep the two in step
      name: 'ambiance.afterglowTheme',
      version: 1,
      storage: createJSONStorage(() => storage),
      partialize: (s) => ({ theme: s.theme }),
    },
  ),
)

// The car's own theme button (beside Afterglow on the car screen) changes it there: follow it
onCarEvent('afterglowTheme', (data) => {
  const id = data && data.theme
  if (IDS.has(id) && useAfterglowThemeStore.getState().theme !== id) {
    withoutSaving('ambiance.afterglowTheme', () => useAfterglowThemeStore.setState({ theme: id }))
  }
})
