import { useUiStore } from '../state/uiStore'

/** Version 2's screens (android/.../ui) open this page for the dash cam: go there (ClassicActivity.java). */
export function initOpenTab() {
  window.addEventListener('ambiance:open', (e) => {
    if (typeof e.detail === 'string') useUiStore.getState().setTab(e.detail)
  })
}
