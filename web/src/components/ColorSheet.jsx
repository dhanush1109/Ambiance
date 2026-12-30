import { useCallback, useRef } from 'react'
import Sheet from './Sheet'
import ColorField from './ColorField'
import { useLightStore } from '../state/lightStore'
import { controller } from '../services/controller'
import { ZONES } from '../protocol/catalog'
import './ColorSheet.css'

/** Colour changes stream while dragging; this keeps the radio from flooding. */
const SEND_MS = 100

/**
 * The colour picker, behind its own sheet rather than living permanently on
 * Home — it is the single largest control, and hiding it behind a tap gives
 * the cabin map the room it was actually designed for.
 */
export default function ColorSheet({ open, onClose }) {
  const zones = useLightStore((s) => s.zones)
  const selectedZone = useLightStore((s) => s.selectedZone)
  const setZoneColor = useLightStore((s) => s.setZoneColor)

  const zone = zones[selectedZone] ?? zones[3]
  const zoneName = ZONES.find((z) => z.id === selectedZone)?.name ?? 'All cabin'

  const lastSent = useRef(0)
  const trailing = useRef(null)

  // Every move reaches the store once, so the car tracks the thumb: through the
  // controller when it is also sent, straight there when it is not. (Sending
  // draws it as well. Doing both wrote, and saved, the same colour twice.)
  const onColorChange = useCallback(
    (hex) => {
      // Whatever was still waiting to be sent is an older colour than this one
      clearTimeout(trailing.current)
      const now = Date.now()
      if (now - lastSent.current >= SEND_MS) {
        lastSent.current = now
        controller.setColor(selectedZone, hex)
      } else {
        setZoneColor(selectedZone, hex)
        // Guarantee the last value lands even if the drag stops between ticks
        trailing.current = setTimeout(() => {
          lastSent.current = Date.now()
          controller.setColor(selectedZone, hex, { show: false })
        }, SEND_MS)
      }
    },
    [selectedZone, setZoneColor],
  )

  // Drawn as well as sent. It is the colour just drawn, nearly always; but a mood
  // or a voice command may have come in while the finger lay still, and then the
  // lights would take this one and the screen go on showing the other.
  const onColorCommit = useCallback(
    (hex) => {
      clearTimeout(trailing.current)
      lastSent.current = Date.now()
      controller.setColor(selectedZone, hex)
    },
    [selectedZone],
  )

  return (
    <Sheet open={open} title="Colour" onClose={onClose} anchor>
      <p className="colorsheet-zone">{zoneName}</p>
      <ColorField hex={zone.hex} onChange={onColorChange} onCommit={onColorCommit} />
    </Sheet>
  )
}
