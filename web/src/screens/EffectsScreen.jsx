import { useEffect, useMemo, useRef, useState } from 'react'
import EffectCard from '../components/EffectCard'
import ListenCard from '../components/ListenCard'
import Brightness from '../components/Brightness'
import { FIRST, GROUPS, SHADES, inShade, labelFor } from '../data/effectGroups'
import { useLightStore } from '../state/lightStore'
import { useCanLight } from '../hooks/useCanLight'
import { useSettled } from '../hooks/useSettled'
import { useUiStore } from '../state/uiStore'
import { controller } from '../services/controller'
import { haptics } from '../services/haptics'
import './screens.css'

/** How long a group's cascade takes: ten steps of 25ms, then the 420ms rise. */
const GRID_MS = 700

/**
 * Moving light, for someone who has never heard of a light controller. Two questions, both answered
 * by looking: how should it feel, and which colour. Eight to pick from, the rest one tap away. What
 * only matters while an effect runs (its name, its speed, stopping it) comes up when one does.
 *
 * The controller's own menus and names stay behind data/effectGroups.js.
 */
export default function EffectsScreen() {
  const [key, setKey] = useState('calm')
  const [shade, setShade] = useState('any')
  const [all, setAll] = useState(false)
  const groupIndex = Math.max(0, GROUPS.findIndex((g) => g.key === key))
  const group = GROUPS[groupIndex]

  const activeMode = useLightStore((s) => s.activeMode)
  const speed = useLightStore((s) => s.speed)
  const canLight = useCanLight()
  const tab = useUiStore((s) => s.tab)

  const found = useMemo(() => inShade(group.effects, shade), [group, shade])
  // A handful first. Two or three more are not worth a button of their own.
  const few = found.length <= FIRST + 4
  const shown = few || all ? found : found.slice(0, FIRST)
  const list = `${group.key}-${shade}`

  // The cascade is for the first showing of a list. After that its cards are simply there; the ones
  // "Show all" adds rise in once, under the eight that stay where they are.
  const settled = useSettled(tab === 'effects', GRID_MS, list)
  const grown = useSettled(tab === 'effects' && all, GRID_MS, `${list}-all`)

  // The bar goes on naming the effect while it slides away
  const [barMode, setBarMode] = useState(activeMode)
  if (activeMode && activeMode !== barMode) setBarMode(activeMode)

  // "Show all" goes when it has been pressed: the keyboard's place is then the first card it brought
  const grid = useRef(null)
  const grew = useRef(false)
  useEffect(() => {
    if (!all || !grew.current) return
    grew.current = false
    grid.current?.children[FIRST]?.querySelector('button')?.focus({ preventScroll: true })
  }, [all])

  const open = (next) => {
    if (next === key) return
    haptics.tick()
    setKey(next)
    setAll(false)
    // no white among the music effects, say: every colour, rather than an empty page
    if (!inShade(GROUPS.find((g) => g.key === next).effects, shade).length) setShade('any')
  }

  const pick = (next) => {
    haptics.tick()
    setShade(next === shade ? 'any' : next)
    setAll(false)
  }

  const play = ({ family, index, name }) => {
    haptics.tap()
    if (family === 'rgb') controller.setRgbMode(index, name)
    else controller.setSymphony(family, index, name)
  }

  const shadeName = shade === 'any' ? '' : `${SHADES.find((s) => s.key === shade).name.toLowerCase()} `

  return (
    <div className="screen">
      <h1 className="screen-title">Effects</h1>

      {/* The pad's position is the selected index, handed to CSS */}
      <div className="seg" role="tablist" aria-label="Kind of effect" style={{ '--seg-i': groupIndex }}>
        <span className="seg-pill" aria-hidden="true" />
        {GROUPS.map((g) => (
          <button
            key={g.key}
            type="button"
            role="tab"
            aria-selected={g.key === key}
            className={`seg-btn pressable${g.key === key ? ' is-active' : ''}`}
            onClick={() => open(g.key)}
          >
            <span className="seg-title">{g.title}</span>
          </button>
        ))}
      </div>

      {/* Keyed, so the line fades in with the group it describes */}
      <p key={key} className="effects-about">{group.about}</p>

      <div className="shades" role="group" aria-label="Colour">
        {SHADES.map((s) => {
          const none = !inShade(group.effects, s.key).length
          return (
            <button
              key={s.key}
              type="button"
              className={`shade pressable${s.key === shade ? ' is-active' : ''}`}
              aria-pressed={s.key === shade}
              aria-label={s.name}
              disabled={none}
              onClick={() => pick(s.key)}
            >
              <span className={`shade-dot${s.hex ? '' : ' is-any'}`} style={s.hex ? { backgroundColor: s.hex } : undefined} />
            </button>
          )
        })}
      </div>

      {group.key === 'music' ? (
        <ListenCard
          active={activeMode?.family === 'mic'}
          disabled={!canLight}
          onPress={() => {
            haptics.tap()
            controller.setListening()
          }}
        />
      ) : null}

      {/* Keyed on the list, so a new one comes in fresh rather than swapping cards in place */}
      <div
        key={list}
        ref={grid}
        className={`grid-effects${settled ? ' is-settled' : ''}${all && !few && !grown ? ' is-growing' : ''}`}
      >
        {shown.map((e, i) => (
          <div
            key={e.id}
            className="anim-rise"
            // Only the first handful stagger: past that it stops reading as
            // choreography and starts reading as lag.
            style={{ animationDelay: `${Math.min(i % FIRST, 10) * 25}ms` }}
          >
            <EffectCard
              effect={e}
              active={activeMode?.family === e.family && activeMode?.index === e.index}
              disabled={!canLight}
              onPress={play}
            />
          </div>
        ))}
      </div>

      {few || all ? null : (
        <button
          type="button"
          className="btn effects-more"
          onClick={() => {
            haptics.tap()
            grew.current = true
            setAll(true)
          }}
        >
          Show all {found.length} {shadeName}effects
        </button>
      )}

      {/* What is running, how fast, and the way to stop it, floating above the tab bar as the dock
          does on Home. Always in the page and shown by a class: mounted when a card was tapped, it
          used to push every card away from under the finger that had just pressed one. */}
      <div
        className={`effects-active glass-dock${activeMode ? ' is-on' : ''}`}
        aria-hidden={activeMode ? undefined : 'true'}
      >
        <div className="effects-now">
          <b key={labelFor(barMode)} className="effects-name tick-swap" role="status">
            {labelFor(barMode)}
          </b>
          <button
            type="button"
            className="btn"
            disabled={!activeMode}
            onClick={() => {
              haptics.tap()
              controller.returnToStatic()
            }}
          >
            Stop
          </button>
        </div>
        {/* The controller's microphone sets its own pace */}
        {barMode?.family === 'mic' ? null : (
          <Brightness
            label="Speed"
            ends={['Slow', 'Fast']}
            min={1}
            max={6}
            value={speed}
            disabled={!activeMode || !canLight}
            onChange={(v) => useLightStore.getState().setSpeed(v)}
            onCommit={(v) => controller.setSpeed(v)}
          />
        )}
      </div>
    </div>
  )
}
