import { useEffect } from 'react'
import { CABIN_MOODS, followCabinMood, leaveCabinMood, setCabinMood, useCabinMood } from '../services/cabinMoods'
import { haptics } from '../services/haptics'
import { useUiStore } from '../state/uiStore'
import './cabinMoods.css'

/** One tap for the whole cabin, on the car's screen: four large buttons. The one that is on, tapped again, ends. */
export default function CabinMoods({ disabled = false }) {
  const now = useCabinMood((s) => s.id)
  const showToast = useUiStore((s) => s.showToast)
  useEffect(followCabinMood, [])
  return (
    <section className="cabinmoods" aria-label="The whole cabin">
      {CABIN_MOODS.map((m) => (
        <button
          key={m.id}
          type="button"
          className={`cabinmood${now === m.id ? ' is-on' : ''}`}
          aria-pressed={now === m.id}
          disabled={disabled}
          style={{ '--front': m.front, '--feet': m.feet }}
          onClick={() => {
            haptics.tap()
            if (now === m.id) leaveCabinMood()
            else if (setCabinMood(m.id)) showToast(m.name, 'ok')
          }}
        >
          <span className="cabinmood-drop" aria-hidden="true" />
          <span>{m.name}</span>
        </button>
      ))}
    </section>
  )
}
