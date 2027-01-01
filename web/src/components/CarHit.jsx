/** Invisible, generously fattened tap/focus target for one piece. */
export default function CarHit({ piece, selected, onSelect, width = 40 }) {
  const label = `${piece.label}, ${piece.zone === 1 ? 'Front cabin' : 'Handles and feet'} zone`
  const common = {
    className: 'carhero-hit',
    role: 'button',
    tabIndex: 0,
    'aria-label': label,
    'aria-pressed': selected,
    onClick: onSelect,
    onKeyDown: (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault()
        onSelect()
      }
    },
  }

  if (piece.kind === 'ring') {
    return <circle {...common} cx={piece.cx} cy={piece.cy} r={(piece.r ?? 9) + 16} />
  }
  if (piece.kind === 'ellipse') {
    return (
      <ellipse {...common} cx={piece.cx} cy={piece.cy} rx={(piece.rx ?? 20) + 12} ry={(piece.ry ?? 12) + 14} />
    )
  }
  return <path {...common} d={piece.d} strokeWidth={width} strokeLinecap="round" fill="none" />
}
