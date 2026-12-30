import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import FavoriteCard from '../components/FavoriteCard'
import AfterglowDesigns from '../components/AfterglowDesigns'
import AfterglowThemes from '../components/AfterglowThemes'
import Sheet from '../components/Sheet'
import Icon from '../components/Icon'
import { useFavoritesStore } from '../state/favoritesStore'
import { useCanLight } from '../hooks/useCanLight'
import { useSettled } from '../hooks/useSettled'
import { useUiStore } from '../state/uiStore'
import { controller } from '../services/controller'
import { glideRef } from '../services/glide'
import { haptics } from '../services/haptics'
import { calm } from '../services/motion'
import './settings.css'

/** The list's cascade: eight steps of 30ms, then the 420ms rise. */
const LIST_MS = 700

/** How long a look just saved is marked new. Matches --dur, its entrance. */
const NEW_MS = 240

/**
 * A look just saved is appended at the end, which in a long list is below the
 * fold: bring it into view, so the tap on Save current has a visible answer.
 * Not on the car screen, where nothing scrolls by itself.
 */
const bringIntoView = (el) => {
  if (el && !calm()) el.scrollIntoView?.({ block: 'nearest' })
}

export default function FavoritesScreen() {
  const items = useFavoritesStore((s) => s.items)
  const add = useFavoritesStore((s) => s.add)
  const remove = useFavoritesStore((s) => s.remove)
  const rename = useFavoritesStore((s) => s.rename)
  const move = useFavoritesStore((s) => s.move)

  const canLight = useCanLight()
  const showToast = useUiStore((s) => s.showToast)
  const tab = useUiStore((s) => s.tab)

  const [renaming, setRenaming] = useState(null)
  const [draft, setDraft] = useState('')
  const [confirming, setConfirming] = useState(null)

  // The list settles in once, the first time Saved is on screen. After that
  // its rows carry no entrance at all. A reorder re-inserts a row, and a
  // re-inserted row restarted its own entrance: the look you moved blinked out
  // for its place in the stagger and rose again.
  const settled = useSettled(tab === 'favorites', LIST_MS)

  // A look saved from here arrives at once, not through the list's stagger
  const [freshId, setFreshId] = useState(null)
  const savedHere = useRef(new Set())
  const freshTimer = useRef(null)
  useEffect(() => () => clearTimeout(freshTimer.current), [])

  const save = () => {
    haptics.tap()
    const item = add()
    showToast(`Saved “${item.name}”`, 'ok')
    savedHere.current.add(item.id)
    setFreshId(item.id)
    clearTimeout(freshTimer.current)
    freshTimer.current = setTimeout(() => setFreshId(null), NEW_MS)
  }

  // The Save button, and Enter on the keyboard
  const saveName = () => {
    haptics.tap()
    rename(renaming.id, draft)
    setRenaming(null)
    showToast('Renamed', 'ok')
  }

  // Re-inserting the row that holds the focused arrow drops keyboard focus on
  // the floor, and these arrows are the keyboard's way to reorder. Put it back.
  const refocus = useRef(null)
  const reorder = (id, delta) => {
    haptics.tick()
    refocus.current = document.activeElement
    move(id, delta)
  }
  useLayoutEffect(() => {
    const el = refocus.current
    refocus.current = null
    if (!el || !el.isConnected) return
    // At either end of the list its own arrow is disabled now, and a disabled
    // button cannot keep the focus: the other arrow takes it
    const target = el.disabled ? el.parentElement?.querySelector('button:not(:disabled)') : el
    if (!target || document.activeElement === target) return
    target.focus?.({ preventScroll: true })
  }, [items])

  return (
    <div className="screen">
      <h1 className="screen-title">Saved</h1>
      <p className="screen-sub">Your own colour pairs, and how Afterglow looks.</p>

      <AfterglowDesigns />
      <AfterglowThemes />

      {/* Save current sits with the looks it saves, clear of the corner's link and settings */}
      <div className="fav-head">
        <h2 className="section-head">Looks</h2>
        <button type="button" className="btn btn-primary" onClick={save}>
          <Icon name="plus" size={18} />
          Save current
        </button>
      </div>
      {items.length === 0 ? (
        <div className="empty card">
          <Icon name="favorites" size={28} className="empty-icon" />
          <h2 className="empty-title">Nothing saved yet</h2>
          <p className="empty-text">
            Set a colour you like on the Home screen — or apply one of the Moods — then tap
            <b> Save current</b> and it will wait here for you.
          </p>
        </div>
      ) : (
        // glideRef: when a look is deleted or moved, the rows around it glide to
        // their new places and the deleted one fades (services/glide.js).
        <div className="fav-list" ref={glideRef}>
          {items.map((f, i) => {
            const fresh = f.id === freshId
            // The wrapper carries the entrance so the card keeps its own
            // layout box; the stagger reads as a list settling rather than
            // everything arriving at once. Only for the first showing, and
            // never for a look saved while the list was already there.
            const rising = !settled && !fresh && !savedHere.current.has(f.id)
            return (
            <div
              key={f.id}
              ref={fresh ? bringIntoView : undefined}
              className={`fav-row${fresh ? ' is-new' : rising ? ' anim-rise' : ''}`}
              style={rising ? { animationDelay: `${Math.min(i, 8) * 30}ms` } : undefined}
            >
            <FavoriteCard
              fav={f}
              disabled={!canLight}
              isFirst={i === 0}
              isLast={i === items.length - 1}
              onApply={(fav) => {
                haptics.tap()
                controller.applyFavorite(fav)
                showToast(fav.name, 'ok')
              }}
              onRename={(fav) => {
                setRenaming(fav)
                setDraft(fav.name)
              }}
              onRemove={(fav) => setConfirming(fav)}
              onMove={reorder}
            />
            </div>
            )
          })}
        </div>
      )}

      <Sheet
        open={!!renaming}
        title="Rename look"
        onClose={() => setRenaming(null)}
        footer={
          <>
            <button type="button" className="btn" onClick={() => setRenaming(null)}>
              Cancel
            </button>
            <button type="button" className="btn btn-primary" onClick={saveName}>
              Save
            </button>
          </>
        }
      >
        <label className="field">
          <span className="field-label">Name</span>
          <input
            className="field-input"
            value={draft}
            onChange={(e) => setDraft(e.target.value)}
            maxLength={40}
            autoFocus
            // The keyboard's own key says Done, and does what Save does
            enterKeyHint="done"
            onKeyDown={(e) => {
              if (e.key !== 'Enter' || e.nativeEvent.isComposing) return
              e.preventDefault()
              saveName()
            }}
          />
        </label>
      </Sheet>

      <Sheet
        open={!!confirming}
        title="Delete this look?"
        onClose={() => setConfirming(null)}
        footer={
          <>
            <button type="button" className="btn" onClick={() => setConfirming(null)}>
              Keep it
            </button>
            <button
              type="button"
              className="btn btn-danger"
              onClick={() => {
                haptics.tap()
                remove(confirming.id)
                setConfirming(null)
                showToast('Deleted', 'info')
              }}
            >
              Delete
            </button>
          </>
        }
      >
        <p className="sheet-text">
          “{confirming?.name}” will be removed. This cannot be undone.
        </p>
      </Sheet>
    </div>
  )
}
