import { useEffect, useState } from 'react'

/**
 * True once something has been on screen for `ms`, per `key`.
 *
 * An entrance cascade is right the first time a list is shown and wrong every
 * time after. Screens come back from display:none, which restarts CSS
 * animations, and items that mount later (a search match, a row React put back
 * in a new place) would each replay it on their own. The caller drops the
 * entrance once this turns true.
 *
 * A timer rather than animationend, as elsewhere in the app: jsdom fires none,
 * and under reduced motion the animation lasts a millisecond.
 *
 * @param {boolean} active  the thing is actually showing (its tab is the current one)
 * @param {number} ms       how long its entrance takes, delays included
 * @param {string} [key]    a new key (another effects family) is owed a new entrance
 */
export function useSettled(active, ms, key = 'once') {
  // Every key that has been shown, not only the last one. Remembering just the
  // last, going back to a family seen a moment ago played its cascade again.
  const [done, setDone] = useState(() => new Set())
  const settled = done.has(key)

  useEffect(() => {
    if (!active || settled) return undefined
    const timer = setTimeout(() => setDone((seen) => new Set(seen).add(key)), ms)
    return () => clearTimeout(timer)
  }, [active, ms, key, settled])

  return settled
}
