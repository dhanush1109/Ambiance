import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

/**
 * Opening the app on a phone. Everything saved is asked for in the same moment, while the phone's
 * store is still being loaded, and each of those reads must get its own answer. Only the first one
 * used to: the last colour, the saved looks and the Afterglow design came up as if never saved, and
 * the next thing saved wrote over them.
 */
describe('opening the app on the phone brings back what was saved', () => {
  const look = { id: 'mine', name: 'Night drive', z1: { hex: '#9d572c', brightness: 3 }, z2: { hex: '#9d572c', brightness: 3 }, mode: null, createdAt: 1 }
  const zone = { hex: '#9d572c', brightness: 3 }
  const saved = {
    'ambiance.settings': { state: { musicSync: true, haptics: false }, version: 1 },
    'ambiance.light': { state: { power: true, zones: { 1: zone, 2: zone, 3: zone }, selectedZone: 1, speed: 5 }, version: 3 },
    'ambiance.favorites': { state: { items: [look] }, version: 1 },
    'ambiance.afterglowDesign': { state: { design: 'galaxy' }, version: 1 },
  }
  let disk

  beforeEach(() => {
    vi.resetModules()
    window.localStorage.clear()
    disk = new Map(Object.entries(saved).map(([k, v]) => [k, JSON.stringify(v)]))
    window.Capacitor = { isNativePlatform: () => true, getPlatform: () => 'android' }
    vi.doMock('@capacitor/preferences', async () => {
      await new Promise((r) => setTimeout(r, 20)) // the plugin is a file of its own, and takes a moment
      return {
        Preferences: {
          get: async ({ key }) => ({ value: disk.get(key) ?? null }),
          set: async ({ key, value }) => { disk.set(key, value) },
          remove: async ({ key }) => { disk.delete(key) },
        },
      }
    })
  })
  afterEach(() => {
    vi.doUnmock('@capacitor/preferences')
    delete window.Capacitor
    vi.resetModules()
  })

  it('answers every read made while the store is still loading', async () => {
    const { storage } = await import('../services/storage')
    const keys = Object.keys(saved)
    const got = await Promise.all(keys.map((k) => storage.getItem(k)))
    expect(got).toEqual(keys.map((k) => disk.get(k)))
  })

  it('saves to the phone, not beside it, while the store is still loading', async () => {
    const { storage } = await import('../services/storage')
    await Promise.all([storage.getItem('ambiance.settings'), storage.setItem('ambiance.favorites', 'new')])
    expect(disk.get('ambiance.favorites')).toBe('new')
    expect(window.localStorage.getItem('ambiance.favorites')).toBeNull()
  })

  it('opens on the last colour, the saved looks and the chosen Afterglow, and writes over none of them', async () => {
    const [{ useSettingsStore }, { useLightStore }, { useFavoritesStore }, { useAfterglowDesignStore }] = await Promise.all([
      import('../state/settingsStore'),
      import('../state/lightStore'),
      import('../state/favoritesStore'),
      import('../state/afterglowDesignStore'),
    ])
    await vi.waitFor(() => expect([useSettingsStore, useLightStore, useFavoritesStore, useAfterglowDesignStore].every((s) => s.persist.hasHydrated())).toBe(true))
    expect(useSettingsStore.getState().haptics).toBe(false)
    expect(useLightStore.getState()).toMatchObject({ power: true, selectedZone: 1, speed: 5, zones: { 1: zone } })
    expect(useFavoritesStore.getState().items.map((i) => i.name)).toEqual(['Night drive'])
    expect(useAfterglowDesignStore.getState().design).toBe('galaxy')
    await new Promise((r) => setTimeout(r, 150))
    for (const k of ['ambiance.light', 'ambiance.favorites', 'ambiance.afterglowDesign']) expect(JSON.parse(disk.get(k)).state).toMatchObject(saved[k].state)
  })
})
