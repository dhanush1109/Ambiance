import { onSaved } from './savedElsewhere'
import { readJson, withoutSaving } from './storage'
import { useSettingsStore } from '../state/settingsStore'
import { useFavoritesStore } from '../state/favoritesStore'

/**
 * Settings and saved looks changed on the other screen (phone or car) show here at once, instead of
 * being overwritten by this page's older copy the next time it saves something.
 */
onSaved('ambiance.favorites', () => useFavoritesStore.persist.rehydrate())

onSaved('ambiance.settings', async () => {
  const saved = (await readJson('ambiance.settings', null))?.state
  if (!saved) return
  const now = useSettingsStore.getState()
  const news = {}
  for (const [key, value] of Object.entries(saved)) {
    // Music Sync has its own way between the screens (services/musicSync.js): it hands the lights over
    if (key === 'musicSync' || typeof now[key] === 'function') continue
    // some are objects (nightLevel), and those just read are never the same one
    if (JSON.stringify(now[key]) !== JSON.stringify(value)) news[key] = value
  }
  if (Object.keys(news).length) withoutSaving('ambiance.settings', () => useSettingsStore.setState(news))
})
