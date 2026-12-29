import { useState } from 'react'
import Icon from './Icon'
import { useUiStore, TABS } from '../state/uiStore'
import { scrollToTop } from '../services/motion'
import './NavBar.css'

/**
 * The app's navigation layer — one of only three glass surfaces.
 * Bottom bar on a phone, vertical rail on the tablet.
 * Only the active item is tinted; tinting everything would flatten the hierarchy.
 */
export default function NavBar({ variant = 'bottom' }) {
  const tab = useUiStore((s) => s.tab)
  const setTab = useUiStore((s) => s.setTab)
  const found = TABS.findIndex((t) => t.id === tab)

  // Settings is the header gear, not a tab, so with it open no slot is
  // selected. The pad keeps the slot it last had and fades (NavBar.css). It
  // used to be clamped to the first slot, which slid it under Home and made
  // two things look selected at once.
  const [slot, setSlot] = useState(Math.max(0, found))
  if (found >= 0 && found !== slot) setSlot(found)

  return (
    <nav
      className={`nav glass-nav nav-${variant}`}
      aria-label="Main"
    >
      {/* --nav-n so the sliding indicator's width tracks the real tab count
          instead of a number hard-coded in the stylesheet. */}
      <ul
        className="nav-list"
        data-none={found < 0 ? '' : undefined}
        style={{ '--nav-i': found >= 0 ? found : slot, '--nav-n': TABS.length }}
      >
        {/* One indicator that slides between tabs, rather than a pad that
            blinks on and off under each one. */}
        <span className="nav-pill" aria-hidden="true" />
        {TABS.map((t) => {
          const active = tab === t.id
          return (
            <li key={t.id}>
              <button
                type="button"
                className={`nav-item pressable${active ? ' is-active' : ''}`}
                aria-current={active ? 'page' : undefined}
                // The tab you are already on takes you back to its top
                onClick={() => (active ? scrollToTop() : setTab(t.id))}
              >
                <Icon name={t.icon} size={22} filled={active} />
                <span className="nav-label">{t.label}</span>
              </button>
            </li>
          )
        })}
      </ul>
    </nav>
  )
}
