import { useEffect, useRef, useState } from 'react'

/** How long the sweep runs. Matches --dur-sheen in theme/tokens.css. */
export const SHEEN_MS = 700

/**
 * The one-shot light sweep a card plays when its setting is applied
 * (.card-sheen, theme/glass.css).
 *
 * Returns [id, fire]. Render the sheen span keyed on `id` while it is not 0,
 * and call fire() from the press. A new id remounts the span, so a second
 * press replays the sweep. The timer then takes the span away: a sheen left in
 * the page would sweep again every time its tab came back from display:none,
 * as if the card had just been applied.
 */
export function useSheen() {
  const [id, setId] = useState(0)
  const seq = useRef(0)

  useEffect(() => {
    if (!id) return undefined
    const timer = setTimeout(() => setId(0), SHEEN_MS)
    return () => clearTimeout(timer)
  }, [id])

  const fire = () => {
    seq.current += 1
    setId(seq.current)
  }

  return [id, fire]
}
