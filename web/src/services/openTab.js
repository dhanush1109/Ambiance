import { useUiStore } from '../state/uiStore'

/**
 * Version 2's screens (android/.../ui) open this page for one thing, such as the dash cam: go there (ClassicActivity.java).
 * The wish may come before this page listens, so it stands in window.ambianceTab too. Back from there leads out again
 * (backButton.js), to the screens it was opened from.
 */
export function initOpenTab() {
  const go = (tab) => {
    if (typeof tab === 'string') useUiStore.setState({ tab, openedFor: tab })
  }
  go(window.ambianceTab)
  const heard = (e) => go(e.detail)
  window.addEventListener('ambiance:open', heard)
  return () => window.removeEventListener('ambiance:open', heard)
}
