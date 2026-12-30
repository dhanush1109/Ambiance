import { useLayoutEffect } from 'react'
import { useLightStore, dominantHex } from '../state/lightStore'
import { showLight } from '../services/lightVars'

/**
 * Hands the live cabin colour to the stylesheet. Draws nothing.
 *
 * A component of its own, so that only it hears the colour change. App used to
 * listen, and App is every screen: one move of a finger on the colour pad had
 * React run some five hundred components again, on six screens, five of them
 * hidden. A layout effect, so the variables land in the same frame as the car's
 * own strips and the page is styled once per move, not twice.
 */
export default function LightVars() {
  const light = useLightStore(dominantHex)
  useLayoutEffect(() => showLight(light), [light])
  return null
}
