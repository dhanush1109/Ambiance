import { useEffect, useState } from 'react'
import { cabinMaps, loadCabin } from '../engine/cabinPicture'
import { isCarShell } from '../services/carShell'

/** True once the rendered car can be shown, which is on the car's screen only. Until then, and elsewhere, the drawn one. */
export function useCabin() {
  const [ready, setReady] = useState(() => isCarShell() && cabinMaps() !== null)
  useEffect(() => {
    if (ready || !isCarShell()) return undefined
    let here = true
    loadCabin().then((maps) => {
      if (here && maps) setReady(true)
    })
    return () => {
      here = false
    }
  }, [ready])
  return ready
}
