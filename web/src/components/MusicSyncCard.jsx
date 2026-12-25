import { useEffect, useState } from 'react'
import Icon from './Icon'
import { useSettingsStore } from '../state/settingsStore'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import {
  musicSyncSupported,
  phoneServerReady,
  startMusicSync,
  stopMusicSync,
  openAfterglow,
} from '../services/musicSync'
import './MusicSyncCard.css'

/**
 * Music Sync: one switch that hands the lights to Afterglow (Phone Server),
 * so the cabin takes the playing song's cover colours and moves with its beats.
 * See services/musicSync.js for why it is a hand-over and not a copy.
 */
export default function MusicSyncCard() {
  const on = useSettingsStore((s) => s.musicSync)
  const showToast = useUiStore((s) => s.showToast)
  const [busy, setBusy] = useState(false)
  const [ready, setReady] = useState(null) // null: not asked yet

  useEffect(() => {
    let live = true
    phoneServerReady().then((ok) => live && setReady(ok))
    return () => {
      live = false
    }
  }, [])

  if (!musicSyncSupported()) return null

  const toggle = async () => {
    haptics.tap()
    setBusy(true)
    try {
      if (on) {
        await stopMusicSync()
        showToast('Music Sync off — the lights are yours again', 'ok')
      } else {
        await startMusicSync()
        showToast('Music Sync on — Afterglow has the lights', 'ok')
      }
    } catch (err) {
      showToast(err?.message || 'Music Sync could not start', 'error')
    } finally {
      setBusy(false)
    }
  }

  return (
    <section className={`music-sync card-raise${on ? ' is-on' : ''}`} aria-live="polite">
      <Icon name="music" size={26} className="music-sync-icon" />
      <div className="music-sync-body">
        <h2 className="music-sync-title">Music Sync</h2>
        {/* The lead reads on its own: the car screen shows only that (MusicSyncCard.css) */}
        <p className="music-sync-sub">
          {on ? (
            <>
              Afterglow is lighting the cabin
              <span className="music-sync-more">
                : the song’s cover colours on the front and on the handles &amp; feet, and every
                beat in the brightness. Turn it off to set the lights yourself.
              </span>
            </>
          ) : ready === false ? (
            <>
              Needs the Phone Server app
              <span className="music-sync-more">
                , whose Afterglow shows the song. Install it to let the cabin follow your music.
              </span>
            </>
          ) : (
            <>
              Let the cabin follow the music
              <span className="music-sync-more">
                . Afterglow opens with the song, and the lights take its cover’s colours and move
                with its beats.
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
        className={`switch${on ? ' is-on' : ''}`}
        disabled={busy || (!on && ready === false)}
        onClick={toggle}
      >
        <span className="switch-knob" />
      </button>
      {on ? (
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
