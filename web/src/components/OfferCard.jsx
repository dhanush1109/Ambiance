import { answerOffer, useSmartStore } from '../services/smart'
import { labelFor } from '../data/effectGroups'
import { useUiStore } from '../state/uiStore'
import { haptics } from '../services/haptics'
import { MOODS } from '../data/moods'
import './OfferCard.css'

const WHEN = { morning: 'In the morning', day: 'By day', evening: 'In the evening', night: 'At night' }

/** One quiet question on the phone's Home: the look usually chosen now, for when the car connects. */
export default function OfferCard() {
  const offer = useSmartStore((s) => s.offer)
  const showToast = useUiStore((s) => s.showToast)
  if (!offer) return null
  const { look } = offer
  const name = MOODS.find((m) => m.id === look.moodId)?.name ?? (labelFor(look.mode) || 'this look')

  const reply = (yes) => {
    haptics.tap()
    answerOffer(yes).then(() => yes && showToast(`${WHEN[offer.part]}, the cabin starts in ${name}`, 'ok'))
  }

  return (
    <section className="offer card" aria-label="A suggestion">
      <span className="offer-swatch" aria-hidden="true" style={{ '--c1': look.zones[1].hex, '--c2': look.zones[2].hex }} />
      <p className="offer-text">
        {WHEN[offer.part]} you mostly choose <b>{name}</b>. Start with it when you get in the car?
      </p>
      <div className="offer-row">
        <button type="button" className="btn" onClick={() => reply(false)}>No</button>
        <button type="button" className="btn btn-primary" onClick={() => reply(true)}>Yes</button>
      </div>
    </section>
  )
}
