import { useCallback, useEffect, useRef, useState } from 'react'
import Icon from './Icon'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import { isCarShell } from '../services/carShell'
import {
  musicSyncSupported,
  musicSyncNow,
  askMusicAccess,
  startMusicSync,
  stopMusicSync,
  openAfterglow,
} from '../services/musicSync'
import './MusicSyncCard.css'

/** What keeps the lights from following, and what to do: [the lead, the rest]. */
const TROUBLE = {
  quiet: ['Play a song and the lights join in', '. They take its cover’s colours and move with its beats.'],
  away: [
    'Looking for your car’s lights',
    ': they join in by themselves once you are in the car. If you are, close Ambiance on other phones, and the Cardi Magic app: the lights listen to one at a time.',
  ],
  taken: [
    'Another phone may have your lights',
    ', or they have no power. Close Ambiance and Cardi Magic on other phones: the lights listen to one at a time.',
  ],
  refused: ['The lights refused a command', '. If they do not follow, use Test my lights in Settings.'],
  bluetooth: ['Bluetooth is off', '. Turn it on and the lights follow the music.'],
  permission: ['Allow Nearby devices for Ambiance', ', in your phone’s settings, so it can reach the lights.'],
}
/** What Test my lights can get to the bottom of. */
const FINDABLE = new Set(['away', 'taken', 'refused'])
/** How often the card looks at the link while it is on screen and Music Sync is on. */
const LOOK_MS = 3000

/**
 * Music Sync: one switch, and the cabin takes the playing song's cover colours
 * and moves with its beats (services/musicSync.js).
 *
 * Android must first let Ambiance see what is playing. That is a trip to its
 * settings, so the card asks with a button of its own, and turns Music Sync on
 * by itself when the driver comes back with it allowed.
 */
export default function MusicSyncCard() {
  const on = useSettingsStore((s) => s.musicSync)
  const showToast = useUiStore((s) => s.showToast)
  const [busy, setBusy] = useState(false)
  const [access, setAccess] = useState(null) // null: not known yet
  const [trouble, setTrouble] = useState(null) // why the lights do not follow; null: they do, or it is not known
  const [refused, setRefused] = useState(false) // back from Android's settings, still not allowed
  const asked = useRef(false) // sent to Android's settings from here
  const supported = musicSyncSupported()

  const turn = useCallback(
    async (next) => {
      setBusy(true)
      try {
        if (next) {
          await startMusicSync()
          showToast('Music Sync on — the cabin follows the music', 'ok')
        } else {
          await stopMusicSync()
          showToast('Music Sync off — the lights are yours again', 'ok')
        }
      } catch (err) {
        showToast(err?.message || 'Music Sync could not start', 'error')
      } finally {
        setBusy(false)
      }
    },
    [showToast],
  )

  useEffect(() => {
    if (!supported) return undefined
    let live = true
    const look = async () => {
      if (document.visibilityState !== 'visible') return
      const now = await musicSyncNow()
      if (!live) return
      const ok = now.access
      setAccess(ok)
      setTrouble(now.linked === false && TROUBLE[now.trouble] ? now.trouble : null)
      if (!asked.current) return
      asked.current = false
      setRefused(ok === false)
      if (ok && !useSettingsStore.getState().musicSync) turn(true)
    }
    look()
    document.addEventListener('visibilitychange', look)
    const again = on ? setInterval(look, LOOK_MS) : null
    return () => {
      live = false
      clearInterval(again)
      document.removeEventListener('visibilitychange', look)
    }
  }, [supported, turn, on])

  if (!supported) return null

  const inCar = isCarShell()
  const blocked = access === false

  const allow = async () => {
    haptics.tap()
    asked.current = true
    try {
      await askMusicAccess()
    } catch (err) {
      asked.current = false
      showToast(err?.message || 'Android’s settings did not open', 'error')
    }
  }

  return (
    <section className={`music-sync card-raise${on ? ' is-on' : ''}`} aria-live="polite">
      <Icon name="music" size={26} className="music-sync-icon" />
      <div className="music-sync-body">
        <h2 className="music-sync-title">Music Sync</h2>
        {/* The lead reads on its own: the car screen shows only that (MusicSyncCard.css) */}
        <p className="music-sync-sub">
          {blocked ? (
            inCar ? (
              <>
                Allow it on your phone first
                <span className="music-sync-more">
                  : when parked, open Ambiance there and tap Allow under Music Sync.
                </span>
              </>
            ) : (
              <>
                Ambiance needs to see what’s playing
                <span className="music-sync-more">
                  {refused
                    ? '. If Android would not let you turn it on: open Ambiance’s App info, tap ⋮ at the top, then Allow restricted settings, and try again.'
                    : '. Android calls this notification access; Ambiance reads the song, never your notifications.'}
                </span>
              </>
            )
          ) : on && trouble ? (
            <>
              {TROUBLE[trouble][0]}
              <span className="music-sync-more">{TROUBLE[trouble][1]}</span>
            </>
          ) : on ? (
            <>
              Afterglow is lighting the cabin
              <span className="music-sync-more">
                : the song’s cover colours on the front and on the handles &amp; feet, and every
                beat in the brightness. Turn it off to set the lights yourself.
              </span>
            </>
          ) : (
            <>
              Let the cabin follow the music
              <span className="music-sync-more">
                . Afterglow opens with the song, and the lights take its cover’s colours and move
                with its beats. They keep going when you close it.
              </span>
            </>
          )}
        </p>
      </div>
      <button
        type="button"
        role="switch"
        aria-checked={on}
        aria-label="Music Sync"
        aria-busy={busy || undefined}
        // is-busy: handing the lights over takes a moment, and the knob shows
        // it is working rather than sitting still (settings.css)
        className={`switch${on ? ' is-on' : ''}${busy ? ' is-busy' : ''}`}
        disabled={busy || (!on && blocked)}
        onClick={() => {
          haptics.tap()
          turn(!on)
        }}
      >
        <span className="switch-knob" />
      </button>
      {blocked && !inCar ? (
        <button type="button" className="btn music-sync-open" onClick={allow}>
          <span className="music-sync-open-label">Allow</span>
        </button>
      ) : null}
      {on && !blocked && !inCar && FINDABLE.has(trouble) ? (
        <button
          type="button"
          className="btn music-sync-open"
          onClick={() => {
            haptics.tap()
            useUiStore.getState().setLightsCheck(true)
          }}
        >
          <span className="music-sync-open-label">Test my lights</span>
        </button>
      ) : null}
      {on && !blocked ? (
        <button
          type="button"
          className="btn music-sync-open"
          onClick={() => {
            haptics.tap()
            openAfterglow().catch(() => showToast('Afterglow did not open', 'error'))
          }}
        >
          <Icon name="play" size={16} />
          <span className="music-sync-open-label">Show Afterglow</span>
        </button>
      ) : null}
    </section>
  )
}
