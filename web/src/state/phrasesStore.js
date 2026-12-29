import { create } from 'zustand'
import { persist, createJSONStorage } from 'zustand/middleware'
import { storage } from '../services/storage'
import { onSaved } from '../services/savedElsewhere'
import { normalise } from '../voice/understand'

const KEEP = 60

/** Words of the owner's own, and the look each stands for ("Nani's house"). Kept on the phone. */
export const usePhrasesStore = create()(
  persist(
    (set, get) => ({
      taught: {},
      teach: (text, look) => {
        const key = normalise(text)
        if (!key) return
        const rest = Object.entries(get().taught).filter(([k]) => k !== key).slice(-(KEEP - 1))
        set({ taught: Object.fromEntries([...rest, [key, { look, say: text.trim() }]]) })
      },
      forget: () => set({ taught: {} }),
    }),
    { name: 'ambiance.phrases', version: 1, storage: createJSONStorage(() => storage) },
  ),
)

onSaved('ambiance.phrases', () => usePhrasesStore.persist.rehydrate())
