/**
 * Blocks glide to their new place when the layout around them changes.
 *
 * A card appears above the car, a saved look is deleted, two looks swap
 * places: until now everything around the change jumped to where it belonged
 * in a single frame. watchGlide(container) remembers where each direct child
 * sits. When one has moved it plays the move as a transform, on the
 * compositor; when one has gone it leaves a fading copy behind for the length
 * of the fade.
 *
 * Three rules keep it honest:
 *
 *  1. **Purely presentational.** Nothing in React waits for it. State changes
 *     at once, as before; this only draws how the page gets there. Where the
 *     browser cannot do it (jsdom has no ResizeObserver and no
 *     Element.animate), under either reduced-motion switch, and on the car
 *     screen, it does nothing at all.
 *
 *  2. **Measured without transforms.** Positions come from offsetTop and
 *     offsetLeft, which ignore transforms, so a glide still in flight or an
 *     entrance animation never skews the next reading. Each new glide is added
 *     on top of any still running, so a second change mid-flight carries on
 *     from where the block is.
 *
 *  3. **Only what moved on screen.** When something above the viewport changes
 *     height, the browser holds the visible page still by adjusting the scroll
 *     position. The blocks then have a new place on the page and the same
 *     place on the glass, and that is not a move.
 *
 * A container opts a child out with data-glide-skip. Anything sticky or fixed,
 * and anything holding an open sheet, is left alone too: a transform on an
 * ancestor of a position:fixed sheet would re-anchor the sheet for the length
 * of the glide (the trap test/sheetReach.test.js records).
 */
import { calm, motionAllowed, motionMs, motionToken, settleReplays } from './motion'

/** Set to false if a fading copy ever misbehaves: neighbours still glide, what leaves just goes. */
const GHOSTS = true

// Fallbacks for where the stylesheet cannot be read. The tokens are the truth.
const SLIDE_MS = 320 // --dur-slide
const FADE_MS = 140 // --dur-fast
const DRAWER = 'cubic-bezier(0.32, 0.72, 0, 1)' // --ease-drawer
const EASE = 'cubic-bezier(0.22, 1, 0.36, 1)' // --ease

/* ---------------- pure parts (tested without a browser) ---------------- */

/**
 * Which blocks to move, and by how much.
 *
 * @param {Map<any, {x: number, y: number}>} before  page positions at the last reading
 * @param {Map<any, {x: number, y: number}>} after   page positions now
 * @param {number} [scrolledBy]  how far the page scrolled between the two
 *   readings without the user doing it (the browser's own anchoring)
 * @returns {{el: any, dx: number, dy: number}[]}
 */
export function planMoves(before, after, scrolledBy = 0) {
  const moves = []
  for (const [el, now] of after) {
    const was = before.get(el)
    if (!was) continue // new here: it has an entrance of its own
    const dx = was.x - now.x
    const dy = was.y - now.y + scrolledBy
    if (Math.abs(dx) >= 1 || Math.abs(dy) >= 1) moves.push({ el, dx, dy })
  }
  return moves
}

/**
 * Sort a batch of mutation records into children that are really gone,
 * children that were only put back somewhere else, and children that are new.
 *
 * React moves a keyed node by re-inserting it, which arrives as a removal and
 * an addition of the same node. Only a node that is not a child once every
 * record has been read has left.
 *
 * @returns {{gone: Element[], moved: Element[], added: Element[]}}
 */
export function sortRecords(records, container) {
  const removed = new Set()
  const added = new Set()
  for (const record of records) {
    for (const node of record.removedNodes) if (node.nodeType === 1) removed.add(node)
    for (const node of record.addedNodes) if (node.nodeType === 1) added.add(node)
  }
  const gone = []
  const moved = []
  for (const node of removed) {
    if (node.parentNode === container) moved.push(node)
    else gone.push(node)
  }
  return {
    gone,
    moved,
    added: [...added].filter((node) => node.parentNode === container && !removed.has(node)),
  }
}

/* ---------------- the watcher ---------------- */

// Where the page was scrolled to at the last reading. Shared: there is one page.
let scrollY = 0
let watchers = 0
const trackScroll = () => {
  scrollY = window.scrollY
}

/** Where a box starts on the page, transforms ignored. */
function pagePosition(el) {
  let x = 0
  let y = 0
  for (let node = el; node; node = node.offsetParent) {
    x += node.offsetLeft
    y += node.offsetTop
  }
  return { x, y }
}

const isGhost = (el) => el.classList?.contains('is-ghost')

/** A child this module must never move. */
function staysPut(el) {
  if (el.nodeType !== 1 || isGhost(el)) return true
  if (el.hasAttribute('data-glide-skip') || el.querySelector('.sheet-layer')) return true
  const { position } = getComputedStyle(el)
  return position === 'sticky' || position === 'fixed'
}

function glideFrom(el, dx, dy, timing) {
  const frames = [
    { transform: `translate(${dx}px, ${dy}px)` },
    { transform: 'translate(0px, 0px)' },
  ]
  try {
    el.animate(frames, { ...timing, composite: 'add' })
  } catch {
    // An engine without additive animations: a plain one, which only costs
    // continuity if a second change lands mid-flight.
    try {
      el.animate(frames, timing)
    } catch {
      /* left to jump, as it always did */
    }
  }
}

/**
 * Where to draw the copy of a child that has gone: the box it last had, moved
 * by however far the page has scrolled by itself since (rule 3 above). When
 * the child was above the viewport the browser holds the visible page still by
 * scrolling, and a copy left at the old place ON THE PAGE would then sit lower
 * ON THE GLASS: a card that was out of sight flashing over what is in view.
 *
 * @param {{left: number, top: number, width: number, height: number}} box
 * @param {number} [scrolledBy]
 */
export function ghostBox(box, scrolledBy = 0) {
  return { left: box.left, top: box.top + scrolledBy, width: box.width, height: box.height }
}

/** A fading picture of a child that has just been removed, where it last was on the glass. */
function leaveGhost(container, el, last, scrolledBy) {
  if (!last || typeof el.cloneNode !== 'function') return
  const box = ghostBox(last, scrolledBy)
  const ghost = el.cloneNode(true)
  ghost.classList.add('is-ghost') // theme/glass.css stops its own animations replaying
  ghost.setAttribute('aria-hidden', 'true')
  ghost.inert = true
  ghost.removeAttribute('id')
  for (const node of ghost.querySelectorAll('[id]')) node.removeAttribute('id')
  Object.assign(ghost.style, {
    position: 'absolute',
    left: `${box.left}px`,
    top: `${box.top}px`,
    width: `${box.width}px`,
    height: `${box.height}px`,
    margin: '0',
    pointerEvents: 'none',
  })
  container.appendChild(ghost)

  const done = () => ghost.remove()
  const ms = motionMs('--dur-fast', FADE_MS)
  try {
    const fade = ghost.animate(
      [
        { opacity: 1, transform: 'scale(1)' },
        { opacity: 0, transform: 'scale(0.98)' },
      ],
      { duration: ms, easing: motionToken('--ease', EASE), fill: 'forwards' },
    )
    fade.finished.then(done, done)
  } catch {
    done()
    return
  }
  // Never left to an event alone: a tab hidden mid-fade settles nothing.
  setTimeout(done, ms + 120)
}

/**
 * Start watching `container`'s direct children. Returns the function that stops it.
 *
 * @param {HTMLElement|null} container
 * @returns {() => void}
 */
export function watchGlide(container) {
  if (
    !container ||
    typeof ResizeObserver === 'undefined' ||
    typeof MutationObserver === 'undefined' ||
    typeof container.animate !== 'function' ||
    calm()
  ) {
    return () => {}
  }

  let before = new Map()
  let width = -1

  const read = () => {
    const map = new Map()
    for (const el of container.children) {
      if (staysPut(el)) continue
      map.set(el, {
        ...pagePosition(el),
        left: el.offsetLeft,
        top: el.offsetTop,
        width: el.offsetWidth,
        height: el.offsetHeight,
      })
    }
    return map
  }

  const settle = (gone = []) => {
    // Hidden with its tab: forget everything, so coming back is never a "move".
    if (container.offsetParent === null) {
      before = new Map()
      width = -1
      return
    }
    const after = read()
    // A new width is a rotation or a resize: everything reflowed, nothing "moved".
    if (container.offsetWidth === width && motionAllowed()) {
      const timing = {
        duration: motionMs('--dur-slide', SLIDE_MS),
        easing: motionToken('--ease-drawer', DRAWER),
      }
      const scrolledBy = window.scrollY - scrollY
      for (const { el, dx, dy } of planMoves(before, after, scrolledBy)) {
        glideFrom(el, dx, dy, timing)
      }
      if (GHOSTS) for (const el of gone) leaveGhost(container, el, before.get(el), scrolledBy)
    }
    before = after
    width = container.offsetWidth
    // Whatever the browser scrolled by has now been accounted for.
    scrollY = window.scrollY
  }

  const sizes = new ResizeObserver(() => settle())
  const watchChild = (el) => {
    if (el.nodeType === 1 && !isGhost(el)) sizes.observe(el)
  }
  for (const el of container.children) watchChild(el)
  sizes.observe(container)

  const children = new MutationObserver((records) => {
    const { gone, moved, added } = sortRecords(records, container)
    for (const el of added) watchChild(el)
    for (const el of gone) sizes.unobserve(el)
    // A row that was only put back in a new place has been on screen all
    // along, so the entrance its re-insertion restarts must not show.
    for (const el of moved) settleReplays(el, null)
    settle(gone.filter((el) => !isGhost(el)))
  })
  children.observe(container, { childList: true })

  // The ghost is placed against this box (theme/glass.css: [data-glide]).
  container.dataset.glide = ''
  if (watchers === 0) {
    scrollY = window.scrollY
    window.addEventListener('scroll', trackScroll, { passive: true })
  }
  watchers += 1
  settle()

  let stopped = false
  return () => {
    // Once only: the count of watchers below must not be taken down twice
    if (stopped) return
    stopped = true
    sizes.disconnect()
    children.disconnect()
    delete container.dataset.glide
    watchers -= 1
    if (watchers === 0) window.removeEventListener('scroll', trackScroll)
  }
}

/**
 * For React 19: `<div ref={glideRef}>`. A ref callback that returns its own
 * cleanup, and module-level so its identity never changes between renders
 * (a new function each render would detach and re-attach the watcher).
 */
export const glideRef = (node) => watchGlide(node)
