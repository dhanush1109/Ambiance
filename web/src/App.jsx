import { useEffect, useLayoutEffect, useRef } from 'react'
import NavBar from './components/NavBar'
import StatusPill from './components/StatusPill'
import Icon from './components/Icon'
import Toast from './components/Toast'
import AmbientBackdrop from './components/AmbientBackdrop'
import LaunchOverlay from './components/LaunchOverlay'
import LightsCheck from './components/LightsCheck'
import VoiceButton from './components/VoiceButton'
import VoiceSheet from './components/VoiceSheet'
import HomeScreen from './screens/HomeScreen'
import MoodsScreen from './screens/MoodsScreen'
import EffectsScreen from './screens/EffectsScreen'
import FavoritesScreen from './screens/FavoritesScreen'
import DashcamScreen from './screens/DashcamScreen'
import SettingsScreen from './screens/SettingsScreen'
import { useUiStore } from './state/uiStore'
import { useLightStore, dominantHex } from './state/lightStore'
import { useSettingsStore } from './state/settingsStore'
import { useClipStore } from './state/clipStore'
import { useBreakpoint } from './hooks/useBreakpoint'
import { controller } from './services/controller'
import { paintWhenLinked } from './services/cabin'
import { followCarScreen, startAutoReconnect } from './services/reconnect'
import { followMusicSyncElsewhere } from './services/musicSync'
import { initBackButton } from './services/backButton'
import './services/sharedStores'
import { initVoice } from './services/voice'
import { initSmart } from './services/smart'
import { isCarShell } from './services/carShell'
import { scrollInstant, settleReplays } from './services/motion'
import { initKeepAwake, initStatusBar } from './services/nativeShell'
import { initTimeOfDayScheduler } from './engine/timeOfDayScheduler'
import { hexToRgb } from './protocol/hex'
import './App.css'

const SCREENS = {
  home: HomeScreen,
  moods: MoodsScreen,
  effects: EffectsScreen,
  favorites: FavoritesScreen,
  dashcam: DashcamScreen,
  settings: SettingsScreen,
}

export default function App() {
  const tab = useUiStore((s) => s.tab)
  const setTab = useUiStore((s) => s.setTab)
  const breakpoint = useBreakpoint()
  const light = useLightStore(dominantHex)
  const reduceGlass = useSettingsStore((s) => s.reduceGlass)
  const reduceMotion = useSettingsStore((s) => s.reduceMotion)
  const booted = useRef(false)

  // --accent is the app's fixed premium colour and never changes. --light is
  // the live cabin colour — it drives the car, its previews, and the ambient
  // backdrop, and nothing else. Splitting these is what stops the whole
  // interface turning orange whenever the cabin is set to orange.
  useEffect(() => {
    const { r, g, b } = hexToRgb(light)
    const root = document.documentElement
    root.style.setProperty('--light', light)
    root.style.setProperty('--light-soft', `rgba(${r}, ${g}, ${b}, 0.18)`)
    root.style.setProperty('--light-glow', `rgba(${r}, ${g}, ${b}, 0.55)`)
  }, [light])

  useEffect(() => {
    document.body.dataset.reduceGlass = reduceGlass ? '1' : '0'
  }, [reduceGlass])

  useEffect(() => {
    const flag = reduceMotion ? '1' : '0'
    document.body.dataset.reduceMotion = flag
    // Also on <html>: the accent transition lives on :root, which a
    // body[data-*] selector cannot reach.
    document.documentElement.dataset.reduceMotion = flag
  }, [reduceMotion])

  // StrictMode double-invokes effects in dev; this must only ever run once
  useEffect(() => {
    if (booted.current) return undefined
    booted.current = true

    controller.init()
    paintWhenLinked()
    // The car screen may have turned Music Sync on while the app was closed: find out first
    followMusicSyncElsewhere().finally(startAutoReconnect)
    followCarScreen()
    initVoice()
    initSmart()
    initKeepAwake()
    initStatusBar()
    initTimeOfDayScheduler()

    // Dashcam → Telegram Drive: any paired phone that opens the app will
    // pull clips while on the camera Wi-Fi and push them when it next has
    // internet. The shared ledger stops two phones uploading the same clip.
    // Not from the car screen: it has no file store, and the phone does it.
    if (!isCarShell()) useClipStore.getState().start()

    return undefined
  }, [])

  // Its own effect with real cleanup, so StrictMode's mount/unmount/mount
  // leaves exactly one listener registered.
  useEffect(() => initBackButton(), [])

  // Every screen shares one page, so each remembers how far down it was left.
  const screenEls = useRef({})
  const seenTabs = useRef(new Set())
  const lastTab = useRef(null)
  const scrollByTab = useRef({})

  useEffect(() => {
    const remember = () => {
      scrollByTab.current[useUiStore.getState().tab] = window.scrollY
    }
    window.addEventListener('scroll', remember, { passive: true })
    return () => window.removeEventListener('scroll', remember)
  }, [])

  // A screen comes back from display:none, and that restarts every CSS
  // animation inside it, not only its own entrance (see App.css). Without this
  // each return to a tab replayed whatever had happened there: the light sweep
  // that means "just connected", the sheen of a mood applied earlier, the whole
  // card cascade. A first visit keeps its entrance; a return visit gets the
  // screen's own fade and nothing else, and opens where it was left rather
  // than wherever the last tab was scrolled to.
  // A layout effect, so both are done before the first painted frame.
  useLayoutEffect(() => {
    if (lastTab.current === tab) return // StrictMode's second pass is not a return visit
    lastTab.current = tab
    const returning = seenTabs.current.has(tab)
    seenTabs.current.add(tab)
    if (returning) settleReplays(screenEls.current[tab])
    scrollInstant(scrollByTab.current[tab] ?? 0)
  }, [tab])

  const rail = breakpoint === 'tablet'

  return (
    <div className={`app${rail ? ' app-rail' : ''}`}>
      <AmbientBackdrop />
      <main className="app-main">
        {Object.entries(SCREENS).map(([id, Screen]) => (
          // Kept mounted so the cabin map never re-mounts on a tab change
          <div
            key={id}
            ref={(el) => {
              screenEls.current[id] = el
            }}
            className="app-screen"
            hidden={tab !== id}
          >
            <Screen />
          </div>
        ))}
      </main>

      <div className="app-link">
        <VoiceButton />
        <StatusPill micro />
        <button
          type="button"
          className={`app-settings pressable${tab === 'settings' ? ' is-active' : ''}`}
          aria-label="Settings"
          aria-current={tab === 'settings' ? 'page' : undefined}
          onClick={() => setTab('settings')}
        >
          <Icon name="settings" size={20} filled={tab === 'settings'} />
        </button>
      </div>
      <NavBar variant={rail ? 'rail' : 'bottom'} />
      <LightsCheck />
      <VoiceSheet />
      <Toast />
      {/* Last child, so it layers over everything without needing the rest of
          the app to know it exists. Decorative and self-unmounting. */}
      <LaunchOverlay />
    </div>
  )
}
