/**
 * Shared answers for anything that moves by script rather than by stylesheet.
 *
 * The stylesheet has a global kill switch for motion (theme/glass.css), but it
 * cannot reach the Web Animations API, a scroll, or a timer. Code that moves
 * things asks here instead, so the two reduced-motion switches and the car
 * screen are decided in one place rather than re-derived in each component.
 */
import { isCarShell } from './carShell'

/** False when either reduced-motion switch is on: the Settings toggle, or the system's. */
export function motionAllowed() {
  if (typeof document === 'undefined' || typeof window === 'undefined') return false
  if (document.body?.dataset.reduceMotion === '1') return false
  return !(
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  )
}

/** True on the car screen, where nothing new moves for decoration. */
export function calm() {
  if (typeof document === 'undefined') return false
  return document.documentElement.dataset.shell === 'car' || isCarShell()
}

/**
 * A motion token as the stylesheet defines it, so a curve or a duration lives
 * in tokens.css and nowhere else. jsdom resolves no custom properties, hence
 * the fallback.
 *
 * @param {string} name      e.g. '--ease-drawer'
 * @param {string} fallback  what to use where the stylesheet cannot be read
 */
export function motionToken(name, fallback) {
  if (typeof document === 'undefined' || typeof getComputedStyle !== 'function') return fallback
  try {
    return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback
  } catch {
    return fallback
  }
}

/** A duration token in milliseconds ('240ms' and '0.24s' both give 240). */
export function motionMs(name, fallback) {
  const raw = motionToken(name, '')
  const n = parseFloat(raw)
  if (!Number.isFinite(n)) return fallback
  return raw.endsWith('ms') ? n : n * 1000
}

/**
 * Finish, at once, every one-shot CSS animation inside `el`.
 *
 * Screens are hidden with display:none (App.jsx), and coming back from
 * display:none restarts every CSS animation in the subtree, not just the
 * screen's own entrance. Left alone, each return to a tab replays whatever
 * happened there earlier: the light sweep that means "just connected", the
 * sheen on a mood applied ten minutes ago, the whole card cascade. Finishing
 * them before the first painted frame keeps the first showing and silences
 * the repeats. The same goes for a row React has merely put back in a new
 * place: re-inserting a node restarts its entrance too.
 *
 * Only CSS animations are touched. A transition has nothing to replay, and a
 * glide started by script must be left to land.
 *
 * @param {Element|null} el
 * @param {Element|null} [keep]  whose own animation carries on (a screen's
 *   amb-screen-in). Defaults to `el`; pass null to settle everything.
 */
export function settleReplays(el, keep = el) {
  if (!el || typeof el.getAnimations !== 'function') return
  let running
  try {
    running = el.getAnimations({ subtree: true })
  } catch {
    return
  }
  for (const animation of running) {
    const effect = animation.effect
    if (!effect || !('animationName' in animation)) continue
    if (keep && effect.target === keep) continue
    // Loops (a breathing dot, an effect preview) carry on; finish() would throw on them.
    if (effect.getComputedTiming?.().iterations === Infinity) continue
    try {
      animation.finish()
    } catch {
      /* an animation that cannot finish is left to run */
    }
  }
}

/**
 * Put the page at `top` without gliding there. html is scroll-behavior: smooth
 * (tokens.css), which is right for a deliberate jump to the top and wrong for
 * restoring a place: that should simply be where it was left.
 */
export function scrollInstant(top) {
  if (typeof window === 'undefined' || typeof document === 'undefined') return
  // Nothing to do when already there. This is also what keeps jsdom's
  // not-implemented scrollTo out of the test console: nothing scrolls there,
  // so there is never a difference to act on.
  if (Math.abs((window.scrollY || 0) - top) < 1) return
  const root = document.documentElement
  const was = root.style.scrollBehavior
  root.style.scrollBehavior = 'auto'
  window.scrollTo(0, top)
  root.style.scrollBehavior = was
}

/**
 * A ref for something that opens by a transition. It is put in the page in its
 * closed pose and opened in the same breath: reading a size makes the browser
 * take note of where it starts, so the stylesheet's [data-mounted] rule has
 * somewhere to come from.
 *
 * A transition, not keyframes, because it can be told to turn round halfway:
 * closed while it is still opening, it goes on from where it is.
 * (@starting-style would do this in CSS alone, but iOS 14 does not know it.)
 */
export function arrive(el) {
  if (!el) return
  void el.offsetWidth
  el.dataset.mounted = ''
}

/** Back to the top of the page: gliding, unless motion is reduced or this is the car. */
export function scrollToTop() {
  if (typeof window === 'undefined' || (window.scrollY || 0) < 1) return
  if (!motionAllowed() || calm()) scrollInstant(0)
  else window.scrollTo({ top: 0, behavior: 'smooth' })
}
