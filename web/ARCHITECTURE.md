# Ambiance — Module Contract (single source of truth)

**App name: `Ambiance`** (French for *ambience*). Use this name everywhere — title, nav, splash, package,
docs, about screen. Never "Lumen", never "Ambient Light".

Every module below is authored against **exactly** these paths, exports, and shapes.
Do not invent alternate names. Do not change a signature without changing this file.

Stack: **React 19 + Vite 6, plain JavaScript** (JSDoc types, no TypeScript), **zustand 5**, **vitest 3**.
Target: Android APK via Capacitor (phone + 11.5" tablet), plus desktop browser dev via the `server.py` bridge.

Hardware truth (see `../HYCROSS_ZONES.md`): 19 LED pieces, but the ATW firmware exposes only
**3 zones** — Z1 Front cabin (12 pieces), Z2 Handles & feet (7 pieces), Z3 All. Never pretend otherwise in UI.

---

## 0. Pinned device — DONE, do not rewrite

`src/config/device.js` already exists and is final:
`PINNED_DEVICE = { mac: '7B:F7:38:62:BA:8A', name: 'ATW-FWD-AAA6', hw: 'A' }`, `ENFORCE_PIN`,
`normalizeMac(addr)`, `isPinnedAddress(addr)`.

- `controller.connectPinned()` connects **directly by MAC with no scan**. Primary connect path everywhere.
- Scan is a diagnostic fallback only. Connecting to a non-pinned device is refused.
- `server.py` already accepts an unknown address, so connect-by-MAC works on the bridge with **no server change**.

## 0b. Already built and verified — DO NOT MODIFY

`src/protocol/{hex,frames,symphony,catalog}.js`, `src/test/`, `tools/gen_golden.py`, `vitest.config.js`,
`src/config/device.js`, `src/data/moods.js`, `src/data/effectGradients.js`.
381 golden-vector tests pass; the JS frames are byte-identical to the working Python. Import from these; never edit.

---

## 1. Design language — OLED night + Apple Liquid Glass, applied properly

Sourced from `apple-skills/design/liquid-glass` (quoted below) and `apple-skills/design/typography`.

**Two colours, two jobs — read this before touching any colour in this app:**
- `--accent` is a **fixed** premium System Indigo (`#5E5CE6`, Apple's own dark-mode palette). It is the
  app's one tint colour: tabs, rings, primary buttons, focus states. It never changes.
- `--light` is the **live cabin colour**, rewritten at runtime by `services/lightVars.js` (§9k). It drives
  only things that ARE the light: `CarHero`, `MiniCar`, swatches, mood previews, `Brightness`'s fill,
  `PowerButton`'s on-state, `ColorField`'s handle halo, and `AmbientBackdrop`.
  **Never mix these up.** The app used to rewrite `--accent` itself, which made the whole interface turn
  orange whenever the cabin was set to orange — that was the single biggest thing wrong with it.

**The five rules, non-negotiable, quoted from `design/liquid-glass/SKILL.md`:**
1. *"Liquid Glass is the material of the navigation layer — bars, toolbars, floating controls — never the
   content layer (tables, lists, rows in a scroll view)."* In this app that means: what **floats** is glass —
   nav bar/rail, the control dock, sheets, toasts, the running-effect bar, the status pill, the gear and the
   microphone. Controls that sit **in the page** (zone chips, quick moods, Drift, the family switcher, the
   search field, the banner, the advanced panel) wear the same thin fill and top highlight **without the
   blur**: nothing but black ever passes beneath them. Mood/effect/favourite cards and settings rows are
   **solid** — that boundary is what keeps this looking like Apple's own apps rather than glass soup.
2. *"Never glass on glass — elements sitting ON glass don't get the material again, style them with fills
   and vibrancy."* `ColorButton`, `Brightness`'s track and `PowerButton`'s off-state all live inside the
   glass dock, so they use `--fill-*` vibrancy, not another blurred layer.
3. *"Tint only the primary action — when every element is tinted, nothing stands out."* `--accent` is spent
   on the active tab, the selected chip, primary buttons and focus rings. Nothing else.
4. **Concentric radii.** Inner radius = parent radius − padding. Capsules = half the element height.
5. **Deep OLED black + an ambient backdrop.** True black so the cabin glow is the only light source —
   but blurring flat black returns flat black, so `components/AmbientBackdrop` paints a very soft (<5%
   opacity) field of `--light` behind everything. That is what every glass surface refracts; without it,
   "glass" is just a darker rectangle. It holds still on the phone and drifts on the car screen (§9k).

`src/theme/tokens.css` — exact custom property names:

```
--bg #000000        --bg-raise #0B0C0F   --surface #131519  --surface-2 #1A1D23  --surface-3 #23272F
--hairline rgba(255,255,255,.07)   --hairline-strong rgba(255,255,255,.14)
--text #FFFFFF      --text-dim #C3CAD5   --text-muted #939CAA
--gold #C9A227      --danger #FF6961     --ok #32D74B

--accent #5E5CE6 (FIXED)  --accent-soft rgba(94,92,230,.18)  --accent-glow rgba(94,92,230,.55)
--accent-press #4A48C4    --on-accent #FFFFFF   (text/icons ON a filled accent surface)
--accent-text #8B89F5     (the same hue, lighter: the few WORDS that are indigo. #A7AAFF with Increase Contrast)

--light #ff8a3d (LIVE, services/lightVars.js)  --light-soft rgba(r,g,b,.18)  --light-glow rgba(r,g,b,.55)
--on-light #000 or #FFF   (whichever reads on --light: theme/ink.js, never under 4.58:1)

--glass-thin rgba(20,22,28,.42)  --glass rgba(18,20,26,.58)  --glass-thick rgba(14,16,21,.74)
--glass-firm rgba(14,16,21,.88)  (small things alone over the page: gear, microphone, status pill)
--fill-1/2/3 rgba(255,255,255, .08/.13/.19)      (vibrancy fills — content ON glass)
--vibrant-label/-secondary/-tertiary rgba(255,255,255, .94/.7/.46)   (vibrancy text)
--lens-top rgba(255,255,255,.38)  --lens-edge rgba(255,255,255,.1)  --lens-inner rgba(0,0,0,.3)

--r-xs 8px --r-sm 12px --r-md 18px --r-lg 24px --r-xl 32px --r-pill 999px
--s1 4 --s2 8 --s3 12 --s4 16 --s5 24 --s6 32 --s7 48 --s8 64   (px)
--font-display 'Inter'   --font-body 'Inter'   (one family, varied by weight — like SF Pro, not a display/body pair)
--dur-fast 140ms --dur 240ms --dur-slow 420ms --dur-accent 400ms (now transitions --light, not --accent)
--dur-slide 320ms (a pad or a block crossing the screen)
--dur-breathe-fast 1.3s  --dur-breathe 2.4s  --dur-breathe-slow 3.6s   (every loop uses one of these)
--ease cubic-bezier(.22,1,.36,1)    --ease-spring cubic-bezier(.34,1.56,.64,1)
--ease-spring-soft cubic-bezier(.34,1.2,.64,1)   (a pad crossing several slots: about 1% overshoot)
--ease-in-out cubic-bezier(.77,0,.175,1)         (one-shot travel on screen: the connect sweep)
--ease-drawer cubic-bezier(.32,.72,0,1)          (the sheet's rise; a block gliding into place)
--ease-exit cubic-bezier(.3,0,1,1)               (only for what leaves the screen)
--ease-loop cubic-bezier(.37,0,.63,1)            (anything that breathes or drifts; never --ease)
--press-transition  transform + opacity over --dur-fast   (see §9g: named in every list that replaces .pressable's)
--sat/--sab/--sal/--sar env(safe-area-inset-*,0px)
--nav-h 72px  --rail-w 108px
```

`--light`/`--light-soft`/`--light-glow` are registered with `@property` so they **transition** — applying a
mood or a preset glides the car and its previews to the new hue; under a finger nothing fades (§9k).
`--accent` is fixed and needs no such registration. Text contrast on `#000000`: `--text-dim` ≈ 13:1,
`--text-muted` ≈ 7.6:1, both clear 7:1. `--accent` is **4.15:1** on black and less on anything lighter: fills,
rings, borders and icons (3:1), never words. Words take `--accent-text`.

`--t-tab`, `--t-caps` and `--t-caption` never go under 11px, whatever text size the phone is set to; a tab
name never over 12px.

`src/theme/glass.css` — primitives `.glass-thin`/`.glass`/`.glass-thick` (three depths, each with a
gradient specular border via `--lens-*` — this is what sells a surface as glass rather than a blurred div);
named surfaces `.glass-nav`, `.glass-dock`, `.glass-sheet` compose `--glass-thick`; `.statuspill`, `.toast`,
`.app-settings` and `.dock-panel::before` blur too, in their own files. `.chip`, `.seg`, `.search-input`,
`.home-banner`, `.home-quickchip` and `.advanced` (settings) carry the fill and highlight without a blur. Vibrancy: `.vibrant-fill-1/2/3`, `.vibrant-label/-secondary/-tertiary`.
Solid content layer, unchanged: `.card`, `.card-raise`, `.hairline`, `.pressable`, `.focus-ring`, `.sr-only`,
`.btn` (now a `--fill-2` vibrancy button — reads correctly on both cards and glass), `.btn-primary`,
`.screen`, `.screen-title`, `.section`. Shape utilities: `.shape-capsule`, `.shape-concentric`.
Shared keyframes: `amb-pulse`, `amb-rise`, `amb-fade`, `amb-breathe`, `amb-sheen`, `amb-tick`,
`amb-pop`, `amb-screen-in`.

`.screen` and `.home` inset their horizontal padding with `max(var(--s4), var(--sal)/--sar)` so a
landscape notch never clips content; `.nav-bottom` does the same. A
`@media (orientation: landscape) and (max-height: 500px)` block shrinks the hero and un-sticks the
control dock, so a phone on its side stays usable.

Fallbacks, three independent: `body[data-reduce-glass="1"]` (manual setting) → glass becomes solid
(`--surface-2`, by its token) and every blur goes.
`@media (prefers-reduced-transparency: reduce)` (Apple's own accessibility setting, distinct from the
manual toggle above) → the same. **A new blurred surface must be named in all three lists in `glass.css`**;
`appleLook.test.jsx` fails until it is. `@media (prefers-contrast: more)` →
glass becomes opaque black with a hard `--text`-coloured border, per the skill: *"Increased Contrast renders
glass elements black/white with a contrasting border."* `@media (prefers-reduced-motion: reduce)` and
`body[data-reduce-motion="1"]` → transitions ~1ms, loops off, and the car screen's `AmbientBackdrop` stops
drifting (it stays visible).

---

## 2. The hero — `src/data/pieces.js`, `src/components/CarHero.jsx`, `CarHero.css`

**This is the landing page's centrepiece and the whole point of the app: you look at it and instantly see
your car, its four doors, and what colour every part of the cabin is right now.**

`pieces.js` exports:
```js
export const CAR_VIEWBOX = '0 0 420 700'         // nose/windscreen at top, top-down view
export const DOORS = [                            // the four doors, first-class objects
  { id:'fl', label:'Front left',  row:'front', side:'left'  },
  { id:'fr', label:'Front right', row:'front', side:'right' },
  { id:'rl', label:'Rear left',   row:'rear',  side:'left'  },
  { id:'rr', label:'Rear right',  row:'rear',  side:'right' },
]
export const PIECES = [/* 19 entries */]
export const CABIN_CHROME = [/* non-lit context shapes */]
export const ZONE_PIECES = { 1: [...12 ids], 2: [...7 ids] }
```
Each `PIECES` entry: `{ id, zone: 1|2, group, label, door?: 'fl'|'fr'|'rl'|'rr', kind, d?|cx,cy,r?, hit }`.
Required ids — Zone 1 (12): `dash-l`, `dash-r`, `vent-l`, `vent-r`, `line-fl/fr/rl/rr`, `pocket-fl/fr/rl/rr`.
Zone 2 (7): `handle-fl/fr/rl/rr`, `foot-fl`, `foot-fr`, `foot-row2` (one shared 2nd-row bar).
Door pieces carry `door`, so each of the four doors owns exactly three pieces: line (Z1), pocket (Z1), handle (Z2).

`CABIN_CHROME` draws a car people recognise: body outline with rounded nose and tail, windscreen and rear glass,
**four door panels as distinct outlined shapes with visible door gaps**, three seat rows, centre console,
steering wheel, infotainment screen.

`<CarHero zones selectedZone power activeMode onSelectZone onSelectDoor />`:
- Renders the car large and centred. The four doors read as four separate panels at a glance.
- Lit pieces in **two zones, each with one shared glow filter** — never one filter per piece. **Two filter
  applications** for the entire hero. Each zone is two nested `<g>`: the inner `.carhero-glow` carries the
  SVG `filter` and the brightness as attributes, the outer `.carhero-zone` carries the classes. No stylesheet
  rule may set `filter` on the group that holds the SVG filter: a CSS `filter` replaces it (§9g).
- One radial-gradient wash behind the car, in the colour and brightness of the zone it shows, so the car sits
  in its own light. `--wash` always carries a colour; opacity alone turns it off, so power-off is a fade.
- Brightness → opacity `0.15 + 0.85 * (brightness/9)`. Power off → faint outlines only (`0.08`; the filter
  stays on, invisible at that level, so glow and strips go out together).
- Each door is a labelled, focusable hit region: tapping the door **line or pocket** selects Zone 1, the
  **handle** selects Zone 2, and door labels (FL/FR/RL/RR) sit beside each panel.
- The zone that is **not** selected steps back to 85%; choosing a zone, or tapping a piece of the one already
  chosen, dips it once (90 ms, an event: `hooks/useHeroMoments.js`). No layout shift: the caption under the
  car is a box two lines tall whatever it holds.
- `activeMode` set → both zone groups breathe + the mode name in the caption's box; never fake per-piece colours.
- Every interactive region is a real focusable control with an `aria-label` naming the part and its zone.
- Colour transitions 240 ms, disabled under reduced motion.

---

## 3. Services — `src/services/` (unchanged contract)

```js
// transport.js
/** @typedef {{op:'power',on:boolean}|{op:'color',zone,r,g,b}|{op:'brightness',zone,level}
 *           |{op:'rgbMode',index}|{op:'symphony',kind,mode}} Intent
 *  @typedef {{address,name,rssi,hw,isPinned}} Device
 *  @typedef {{kind, isConnected(), currentDevice(), scan(timeoutMs,onDevice?),
 *             connect(address,hint?), disconnect(), send(bytes,intent), onDisconnect(cb)}} Transport */
export function getTransport(): Transport      // memoised
export function transportKind(): 'native'|'bridge'|'mock'
```
`send` gets both the frame and the intent: native/mock write `bytes`; bridge ignores bytes and calls the
matching `server.py` endpoint from `intent`.

- `linkTransport.js` — **Android, phone and car screen.** The link itself is native, one for the whole app
  (§9j); this only says when the page wants the lights, hands over commands and follows the link's state.
  `phoneTransport.js` and `carTransport.js` are its two ends. `selfHealing: true`: never retry from the page.
- `nativeBleTransport.js` — the **iPhone's** link, and the scan in Settings. `@capacitor-community/bluetooth-le`. Lazy
  `BleClient.initialize({ androidNeverForLocation: true })`. Scan **unfiltered**, filter in JS by `classifyName`
  (never filter by service UUID — the ATW advert may omit FFE0). Connect by MAC. Write fallback exactly like
  `CardiController.send`: `(writeUuidFor(hw), other) × (write, writeWithoutResponse)`, cache the winner per
  session, reset on reconnect. Full 128-bit UUIDs. Import the plugin defensively so a plain browser survives.
- `bridgeTransport.js` — wraps existing `src/api.js` (unchanged) against `server.py`.
- `mockTransport.js` — records `{ts,hex,intent}`, simulated latency, `simulateDrop()`.
- `commandQueue.js` — `QUEUE_GAP_MS = 40`, `enqueue(key, run, {coalesce=true})`, `clearQueue`, `queueDepth`,
  `onQueueError`. Single FIFO chain, ≥40 ms spacing; a **pending, not in-flight** entry with the same key is
  **replaced** by the newer one. Keys: `color:1|2|3`, `bright:1|2|3`, `power`, `mode`. One retry after 120 ms.
- `storage.js` — `{ getItem, setItem, removeItem }` async; Capacitor Preferences on native, localStorage else.
- `reconnect.js` — `startAutoReconnect`, `stopAutoReconnect`, `isReconnecting`. Backoff 1→2→4→8→15→30 s.
  Boot goes straight to `connectPinned()`.
- `controller.js` — the ONLY API screens and the engine use:
  `init, scan, connectPinned, connect, disconnect, setPower, setColor(zone,hex,opts), setBrightness(zone,level,opts),
   setRgbMode, setSymphony, applyMood, applyFavorite, restoreLastState`.
  Optimistic store update, then enqueue. Zone 3 mirrors into 1 and 2 (firmware behaviour).
  `opts.manual !== false` → `lightStore.markManual()`, which halts the ambient engine.

## 4. State — `src/state/` (zustand 5)

```js
// connectionStore.js
{ status:'idle'|'scanning'|'connecting'|'connected'|'reconnecting'|'error',
  device:null|{address,name,hw}, devices:[], error:null, attempt:0,
  setStatus,setDevice,setDevices,setError,setAttempt,reset }

// lightStore.js  (persist ONLY power, zones, selectedZone via partialize)
{ power:false, selectedZone:3,
  zones:{1:{hex:'#ff8a3d',brightness:5},2:{...},3:{...}},
  activeMode:null|{family,index,name}, activeMoodId:null, driftOn:false, lastManualAt:0,
  setZoneColor,setZoneBrightness,setPower,selectZone,setActiveMode,clearMode,setMood,setDrift,markManual }
export function dominantHex(state)          // zones[selectedZone].hex
```
`setZoneColor(3,…)`/`setZoneBrightness(3,…)` also write zones 1 and 2. `setZoneColor` clears `activeMode`.
`setActiveMode` clears `activeMoodId`.

```js
// favoritesStore.js (persist) { items:[{id,name,z1,z2,mode,createdAt}], add(name?),remove,rename,reorder }
// settingsStore.js (persist) { autoReconnect:true, restoreLastState:true, welcomeAnimation:true,
//                              timeOfDayTheme:false, keepAwake:false, reduceGlass:false, reduceMotion:false, set }
// uiStore.js { tab:'home'|'moods'|'effects'|'favorites'|'settings', setTab,
//              toast:null|{id,text,tone}, showToast(text,tone?), hideToast }
```
`src/hooks/useBreakpoint.js` → `'phone' | 'tablet'` at `matchMedia('(min-width:900px)')`.

## 5. Components — `src/components/` (default exports)

```
Icon.jsx        <Icon name size=24 filled? title? />  inline SVG sprite. NO EMOJI ANYWHERE.
                names: home, moods, effects, favorites, settings, power, bluetooth, link, check,
                chevron-right, chevron-left, chevron-down, plus, trash, star, sun, moon, refresh,
                alert, close, drag, play, stop, info, car, brightness, palette, search, edit, mic,
                music, dashcam, sd, wifi
LightVars.jsx   <LightVars />  no props, draws nothing. The only component that hears every colour change
                for the stylesheet's sake (§9k).
AmbientBackdrop.jsx  <AmbientBackdrop />  no props. Mounted once in App.jsx, first child, decorative,
                     aria-hidden. Two radial fields of --light at <5% opacity — what every glass
                     surface in the app refracts. Still on the phone; drifts on the car screen, unless
                     motion is reduced. Hidden under reduceGlass (nothing left to sample it).
LaunchOverlay.jsx <LaunchOverlay />  no props. LAST child of App.jsx, z-index 100 (over toast at 90
                     and sheet at 80). TWO PATHS through one overlay; JS owns the timeline, CSS owns
                     the look, so the exit is one class (.is-leaving) whichever path ran. `data-mode`
                     carries the path — NOT a class: a `launch-video` modifier on the wrapper would
                     collide with the .launch-video class on the <video> and apply its absolute
                     positioning to the whole sheet.
                     Left out where version 2 opened the page for one thing, such as the dash cam
                     (`openedFor`, services/openTab.js): that is a new page each time.
                     VIDEO (default): src/assets/intro.mp4 (960x720, 10.006s master) at
                     playbackRate 2 — 5.0s of actual playback — then a 420ms settle into Home.
                     Runs on a FLAT BLACK PLATE with nothing behind it ever visible: `.launch` and
                     `.launch-scrim` are both an opaque `var(--bg)`, and the video carries no
                     `mix-blend-mode`. (Screen-blending the video against the live app was the
                     original design — the app showed straight through the intro — so it was
                     removed. The scrim stays a distinct element for layering but does not
                     animate.) object-fit CONTAIN, not cover — cover would still crop the car's
                     flanks away to the tallest ~40% of the frame. The source's own edges are not
                     quite pure black (measured ~rgb(4,5,8) at worst, from the glow reaching the
                     frame), so `.launch-video` carries a static `mask-image` that feathers its
                     top/bottom 10px into the plate. `--launch-zoom` (1.18) sizes the drawn car
                     toward the hero; the exit keyframe `launch-settle` scales it to 1.
                     THE START-OF-PLAYBACK GLYPH: a Chromium WebView draws its own media chrome —
                     the centred play button while it decides whether to honour autoplay, a blank
                     first paint before a frame composites — OUTSIDE the page's styling reach.
                     `::-webkit-media-controls*` selectors are inert there; a version of this
                     component that relied on them still showed the glyph on device. The fix that
                     actually works: `.launch-video` opens at `opacity: 0` and only reveals
                     (`.is-live`, a 400ms opacity transition) once JS has PROOF a frame decoded —
                     a `timeupdate` firing with `currentTime > 0`, not merely a `playing` event,
                     which can fire before anything is composited. There is also no `autoPlay`
                     attribute: the element carries `controls={false}` +
                     `controlsList="nodownload nofullscreen noremoteplayback"` as a second layer,
                     but the opacity gate is what actually does the work. `HOLD_MS` (500ms) delays
                     the first explicit `play()` call — the half-second of deliberate black the
                     owner asked the intro to open on — measured from mount, not stacked on top of
                     `START_TIMEOUT`'s own window (HOLD_MS is comfortably inside it). Muted,
                     playsInline; playbackRate is set on BOTH loadedmetadata and playing. No skip
                     control: both paths are .is-decorative, pointer-events:none, aria-hidden;
                     Home is live underneath from the first frame — but, unlike before, invisible
                     until the exit fade.
                     FALLBACK: the CSS logo bloom, 780ms then the same dissolve. Used on error, on a
                     refused/throwing play(), or when the video loads but never advances. The scrim
                     is the first child of both paths. `.launch-bloom`/`.launch-sweep` keep
                     mix-blend-mode SCREEN — unlike the video, they blend a blurred copy of the logo
                     against the SHARP copy inside the same stage, never against the live app, which
                     is how that path gets its neon glow.
                     GATE: `launchStore.gate` is `open` | `held`, default open. The overlay hold()s
                     in useLayoutEffect when it will play, and release()s at the top of leave(),
                     on HARD_CAP, and on unmount. CarHero waits while held, then runs its outline
                     tracer so the SVG draw starts on the video's last flare.
                     The effect cleanup calls pause(): unmounting at 1s must not leave 4s of muted
                     video still holding the hardware decoder behind the app.
                     Watchdog samples currentTime every 500ms, timed from mount (so its 2500ms
                     window already CONTAINS the 500ms hold, not stacked after it): still 0 after
                     2500ms -> fallback; frozen 3000ms mid-play -> hand off. It does not run while
                     document.hidden, because the WebView pauses video in the background and that
                     is not a stall; visibilitychange resumes play and re-applies the rate.
                     HARD_CAP 9000ms unmounts unconditionally — above 2500 (start) + 5000 (play) +
                     420 (exit), so it can never truncate the intro, and it is the one guarantee
                     that the app is never left behind a black sheet.
                     Every keyframe is opacity/transform only — a launch runs on the slowest frames
                     the app ever sees, so the neon bloom is a second pre-blurred copy cross-faded
                     underneath (compositor) instead of an animated filter (paint).
                     Renders null under either reduced-motion signal, decided once at mount so a
                     mid-flight settings change cannot cut the fade to a hard edge. Reduced-motion
                     never hold()s, so CarHero traces immediately.
Card.jsx        <Card raise interactive as className>   SOLID surface, not glass
CarHero.jsx     see section 2
ColorField.jsx  <ColorField hex onChange onCommit />    hue strip + sat/val pad, pointer events, 8 presets
ColorButton.jsx <ColorButton hex disabled open onPress> round swatch, opens ColorSheet
ColorSheet.jsx  <ColorSheet open onClose />              Sheet(anchor) wrapping ColorField; owns the
                                                          throttle/commit logic for the selected zone
Brightness.jsx  <Brightness value onChange />           0..9, ten discrete segments
ZoneChips.jsx   <ZoneChips value onChange />
PowerButton.jsx <PowerButton on busy onToggle />
StatusPill.jsx  <StatusPill onPress />                  reads connectionStore
NavBar.jsx      <NavBar variant="bottom"|"rail" />      THE glass surface
ControlDock.jsx <ControlDock />                         floating glass dock on Home: ColorButton +
                                                          Brightness + PowerButton in one row. Closes
                                                          ColorSheet on zone change or leaving the Home tab.
MoodCard.jsx    <MoodCard mood active onPress />
EffectCard.jsx  <EffectCard effect active disabled onPress />   // effect: from data/effectGroups.js
FavoriteCard.jsx<FavoriteCard fav onApply onRename onRemove onMove />
Toast.jsx       <Toast />
Sheet.jsx       <Sheet open title onClose anchor?>      glass, focus-trapped, Escape to close.
                On PHONE it drags away from the grab bar / header (never from
                .sheet-body, so scrollable bodies and ColorField's own pointer
                capture are never contested). Physics in ./sheetDrag.js:
                dismissal judged from the PROJECTED endpoint, upward pulls
                rubber-band, 10px hysteresis, catchable mid-flight. Escape,
                back and scrim-tap still close instantly — the drag is an
                addition, never the only way out. Tablet dialog does not drag
                and hides the handle.
```
Every tappable ≥48 px, visible `:focus-visible` ring, `aria-label` on icon-only controls, decorative SVG
`aria-hidden`, pressed feedback 80–150 ms with no layout shift.

## 6. Screens — `src/screens/`

- **`HomeScreen.jsx` — THE LANDING PAGE.** Opens here. Top: app wordmark **Ambiance** + `StatusPill`.
  Centre: `CarHero`, as large as the viewport allows — the car with its four doors, glowing live.
  Under it: the current colour and zone stated in words, `ZoneChips`, and a row of quick mood swatches.
  Floating above: `ControlDock` (glass) — a colour button, brightness, power in one row. The colour picker
  itself lives behind that button in `ColorSheet`, not inline, so the car keeps the room. Phone = single
  column, dock docked above the tab bar. Tablet ≥900 px = **two panes**, car ~58% left, controls right;
  purpose-built, not stretched. `ColorSheet` anchors to that right pane there (`Sheet anchor`), per Apple's
  guidance that a sheet springs from its source element, instead of taking the centre of the screen.
  Disconnected → prominent **Connect by MAC** CTA (`controller.connectPinned()`, no scan) and controls
  genuinely disabled. Animation active → banner naming it + one-tap return to static colour.
  One honest line: Front cabin and Handles & feet are the two controllable groups; pieces in a group share a colour.
- **`MoodsScreen.jsx`** — grid of `MoodCard` (2 cols phone / 3–4 tablet), `controller.applyMood`, staggered reveal.
- **`EffectsScreen.jsx`** — the 199 effects by how they feel (Calm, Flowing, Party, Music) and by colour, eight at
  a time, named in plain words (§9l). The controller's own families and names stay in `catalog.js`.
- **`FavoritesScreen.jsx`** — save current look, apply, rename via `Sheet`, delete with confirm, reorder via
  up/down buttons (keyboard-reachable; there is no drag-reorder, and nothing should imply one).
- **`SettingsScreen.jsx`** — pinned-device card (ATW-FWD-AAA6 / `7B:F7:38:62:BA:8A`) with **Connect by MAC** as
  the primary button and an explicit note that it needs no scan; collapsed Advanced section with the scan
  fallback that refuses non-pinned devices; all `settingsStore` toggles with plain-language descriptions;
  diagnostics (`transportKind()`, status, last error); About (3-zone truth, keystore-backup warning).

## 7. Shell — `src/App.jsx`, `src/main.jsx`

All five screens stay mounted, toggled by CSS, so `CarHero` never re-mounts. `NavBar` variant from
`useBreakpoint`. `App.jsx` writes `--accent`/`--accent-soft`/`--accent-glow` from `dominantHex()` onto
`documentElement`, mirrors `reduceGlass`/`reduceMotion` onto `body[data-*]`, calls `controller.init()` once
(StrictMode-safe), renders `Toast`. `main.jsx` imports `theme/tokens.css` then `theme/glass.css`.
**Delete `src/App.css`.**

## 8. Ambient engine — `src/engine/`

`ambient = { start(effect,opts), stop(reason), isRunning(), current() }` over `welcome | drift | timeOfDay`.
All sends go through the queue; one effect at a time.
`welcome` — on connect: power on, warm and dim, ~8 steps over ~3 s (≥250 ms apart) to the restored state;
skipped if the drop lasted <60 s. `drift` — HSL hue walk, one tick every 2–8 s, 2 writes/tick.
`timeOfDay` — dawn/day/dusk/night dual-zone presets, applied once on connect and every 30 min foregrounded.
**Stop guards (all four):** manual command (`lastManualAt`), disconnect/reconnecting, app backgrounded
(`@capacitor/app` `appStateChange`, imported defensively), firmware animation started. Zero timer leaks.

## 9. Capacitor — `capacitor.config.json`, `package.json`

`appId com.ambiance.hycross`, `appName Ambiance`, `webDir dist`, `backgroundColor #000000`,
SplashScreen `launchAutoHide:true` + `launchFadeOutDuration:200` (the native splash and
`LaunchOverlay`'s own plate are both a flat `#000`/`var(--bg)`, so this fade only needs to cover the
handoff between two things that already look identical — it is not hiding a mismatch). Plugins:
`@capacitor/app`, `@capacitor/preferences`,
`@capacitor/status-bar`, `@capacitor/splash-screen`, `@capacitor-community/bluetooth-le`,
`@capacitor-community/keep-awake`. minSdk 26 / target 35. Manifest: `BLUETOOTH_SCAN`
(`usesPermissionFlags="neverForLocation"`) + `BLUETOOTH_CONNECT`, legacy BT/location `maxSdkVersion="30"`.

## 9a. App identity — icon and splash

Source of truth is the owner's artwork, `Logo/Logo.png` (2246×1888 neon Hycross front end on black).
Never referenced directly: it is 5.6 MB, and only downscaled derivatives ship.

```
resources/icon.png             1024² logo at 82%, black    legacy pre-Android-8 launcher icon
resources/icon-foreground.png  1024² logo at 78%, alpha    adaptive foreground
resources/icon-background.png  1024² solid black           generated but unused (see below)
resources/splash.png           2732² logo at 55%, black    pre-Android-12 splash
src/assets/logo-launch.png     1200px, 1.86MB, lossless    LaunchOverlay fallback art
src/assets/intro.mp4           1280x720, 10.0s, 2.39MB     LaunchOverlay video (see below)
```

### Quality policy — the owner chose size over nothing

Everything here is **lossless**. The owner was explicit: "make the app heavy it's fine". Three earlier
size optimisations were reverted, and each has a test guarding against its return. Do not reintroduce
them to shrink the APK.

| Asset | Was optimised to | Now | Why reverted |
|---|---|---|---|
| `intro.mp4` | CRF 20 re-encode, 1.57 MB | stream copy, 2.39 MB | a re-encode at any quality is still generation loss |
| splash drawables | 256-colour palette, 2.53 MB | full 24-bit, 8.46 MB | quantising a neon gradient invites banding |
| `logo-launch` | JPEG q90, 121 KB | PNG, 1.86 MB | JPEG ringing shows on line-work against black |

`intro.mp4` comes from `Logo/Intro.mp4` (2.61 MB, H.264 High + AAC stereo, 1280x720, 24 fps, 10.006 s).
The video stream is copied **bit for bit** — `ffmpeg` measures SSIM 1.000000 and infinite PSNR against
the source. The only thing dropped is the AAC track, because the intro is muted by design: an app that
makes noise on launch while the phone is paired to the car's head unit is wrong, and 2x playback
would pitch the audio anyway. `launch.test.jsx` asserts the shipped file has no `mp4a` sample entry,
and that it is larger than 2.2 MB — which is what catches a re-encode sneaking back in.

```powershell
# from web/, with ffmpeg-static installed as a devDependency.
# -c:v copy is the whole point: no re-encode, so no generation loss.
node_modules\ffmpeg-static\ffmpeg.exe -y -i "..\Logo\Intro.mp4" `
  -c:v copy -an -movflags +faststart src\assets\intro.mp4
```

`+faststart` keeps `moov` ahead of `mdat` so the first frame decodes without reading the whole file.
Android's aapt stores `.mp4` uncompressed, so the APK grows by the file's full size. Current debug APK:
**17.16 MB.**

Regenerate with `npx @capacitor/assets generate --android --iconBackgroundColor '#000000'
--splashBackgroundColor '#000000' --splashBackgroundColorDark '#000000'`. **Three things must then be
re-applied by hand — the generator overwrites them:**

1. **`mipmap-anydpi-v26/ic_launcher{,_round}.xml`.** The generator wraps every layer in
   `<inset 16.7%>`, which is right for the foreground (that inset *is* the adaptive safe zone, so the
   source art should be near full-bleed — pre-shrinking it shrinks it twice) but wrong for the
   background: an inset image leaves the outer ring transparent, exactly the part a launcher reveals
   during parallax or with a mask wider than the safe zone. So the background is `@color/launcher_bg`,
   which fills all 108 dp by definition and costs no bytes. The same files also add `<monochrome>` for
   Android 13+ themed icons, which the generator does not emit at all.
2. **`mipmap-*/ic_launcher_monochrome.png`** (6 densities, 108 dp canvas, logo at 78% to match the
   foreground). Built from the logo's own luminance as the alpha channel — the artwork is light on
   black, so its brightness already *is* its shape — with flat white RGB for the launcher to tint.
3. Nothing else. The generated splashes stay **full 24-bit** — they were once palette-quantised to
   2.53 MB, and that was reverted (see the quality policy above). Leave them at 8.46 MB.

`values/styles.xml` pins `windowSplashScreenBackground` and `windowSplashScreenIconBackgroundColor` to
black. Android 12+ ignores the splash drawable and composes its own system splash from the adaptive
icon on the theme's background; left unset that background follows the system light/dark setting, and
a phone in light mode would put this pale neon outline on white.

## 9b. Premium pass — additions

Layered on top of everything above. Nothing here changes the protocol, the
transports, the queue or the engine's internals.

**Tokens** (`theme/tokens.css`): `--t-wordmark`, `--t-caps`, `--track-caps`,
`--dur-accent`, `--dur-sheen`, `--dur-draw`. `.caps-label` is the tracked-caps
instrument-label voice used by every secondary heading (applied via CSS, so DOM
text stays sentence case). A fixed `body::before` vignette lifts the black.

`--accent` / `--accent-soft` / `--accent-glow` are registered with `@property`
so they animate; `:root` transitions them over `--dur-accent`. `App.jsx` mirrors
`reduceMotion` onto **both** `body` and `documentElement` — `body[data-*] *`
cannot select `:root`, so the html flag is what disables that transition.

**Reduced motion** zeroes `animation-delay` and `transition-delay` as well as
durations. Without that, the intro's delayed lights-up would leave the car dark.

**Keyframes/utilities** (`theme/glass.css`): `amb-sheen`, `amb-tick`,
`amb-screen-in`; `.tick-swap` (keyed value readouts), `.card-sheen` (one-shot
sweep — remount with a changing key to replay; wired into MoodCard and
EffectCard on press).

**CarHero v2.** `pieces.js` exports `BODY_D`, the single bezier outline shared by
the body fill, the intro tracer, the sweep clip and MiniCar. Layer order: floor
pool → gradient shell + rim → cabin/glass/doors/seats → sheen → door labels →
tracer → zone 1 → zone 2 → sweep → hit regions. Still **exactly two filters**.
The wash no longer uses `filter: blur` — softness is in the gradient stops.
Two once-only moments: the outline draws itself on first mount, and connecting
sweeps a light down the body. **Deviation from §2:** CarHero subscribes to
`connectionStore.status` itself to detect that connect — its props are unchanged.

**`components/MiniCar.jsx`** — static, filter-free, `aria-hidden`, no focusable
nodes (its labels would otherwise collide with the real map's hit regions).
Rotated 90° so the car fills a wide swatch; strokes ×3 to survive the scale.
Used by MoodCard. FavoriteCard deliberately keeps its compact dual swatch, and
so do the Home quick chips — a car is illegible at that size.

**`services/haptics.js`** — `tick` (8ms, selection), `tap` (15ms, applied),
`success` ([10,30,20], connected — a short rising triple), `error`
([30,60,30], link lost or command failed — a heavy symmetric double-thump,
deliberately unmistakable from success in a pocket). Gated on the `haptics`
setting and on `navigator.vibrate` existing. Also exports `createDetent(fn,
gapMs)`, the rate limiter `Brightness` uses so a drag feels detented instead
of buzzing.
**Single owner:** fired only from press handlers, from `controller.connect()`
on success, and from the two adverse choke points inside `controller.init()`
(the transport's `onDisconnect` and `onQueueError`) — never from
`setColor`/`setBrightness` or the engine, so drags and drift stay silent, and
one underlying fault never double-buzzes.

**Drift** has a chip on Home (`ambient.start('drift')` / `ambient.stop`), which
is the only UI entry point to the engine.

**Assets:** `resources/icon.svg` + `splash.svg` (monogram as paths, no font
dependency). See BUILD_APK.md for `@capacitor/assets`.

## 9c. Shell and edge cases

**Fonts are bundled**, not fetched — `main.jsx` imports latin-only `@fontsource`
weights (9 woff2, ~148KB). A car is offline more often than not, and a CDN font
would fall back to a system face exactly when it matters.

**`services/backButton.js`** — Android back closes the top sheet, else returns to
Home, else minimises. `backAction()` is a pure function so the priority is
testable. Registering any listener suppresses Capacitor's default
finish-the-activity, making exit deliberate. `Sheet` registers itself in
`uiStore.sheets` (with its real `onClose`, so parent state clears) and locks
body scroll while open.

**`services/nativeShell.js`** — `initKeepAwake()` subscribes to the setting for
the app's lifetime (it was previously a decorative toggle). `initStatusBar()`
paints the bar black; note `Style.Dark` means *dark background*, i.e. light
icons.

**`engine/timeOfDayScheduler.js`** — the 30-minute re-apply §8 promises. Pure
`shouldReapply()` guard: **once the driver changes anything, it stands down for
the rest of the session** rather than waiting out a quiet period, which would
eventually overwrite a deliberate choice. Also yields to drift and to firmware
animations.

**App.jsx boot subscription is intentionally never unsubscribed** — it is
app-lifetime, and returning it as cleanup under the `booted` guard meant a
StrictMode remount tore it down and then skipped re-creating it, silently
disabling restore-on-connect in every dev session.

## 9d. No page-wide horizontal scroll

`html, body { overflow-x: clip }` in tokens.css, plus `overflow: clip` on `.carhero`
itself. **`clip`, not `hidden`** — `hidden` creates a new scroll container and
would break `position: sticky` on the floating dock and the tablet's sticky car
pane; `clip` clips paint without doing that. The thing being clipped is
deliberate: `.carhero-wash`'s light pool is `inset: -10% -16%`, bleeding past
the car on purpose, and the glow filters paint at `x:-60%, width:220%`. Both
still render fully — only the page's ability to scroll to see the overflow is
removed.

**No sideways scroll inside a control either.** The page-level clip above hides
overflow, so an inner scroller that overflows hides its own content with nothing
to say so. Two surfaces used to do exactly that on a 390px phone and both are
now wrapped/gridded — see §9e. `motion.test.jsx` guards it: neither
`HomeScreen.css` nor `screens.css` may contain `overflow-x: auto`,
`scrollbar-width: none`, `::-webkit-scrollbar`, or `scroll-snap-type`.

## 9e. Motion pass — every state change is animated

The rule: a control that changes state animates the change, and anything that
appears also has a way of leaving. Everything below is opacity/transform only,
reuses the existing tokens, and dies under both reduced-motion switches
(`glass.css` media query + `body[data-reduce-motion="1"]`).

**Sliding selection pads.** `NavBar`'s pill (`transform: translateX(calc(var(--nav-i) * 100%))`)
generalised to the two other multi-choice controls, because a highlight that
blinks out here and in over there reads as two events rather than one movement:

- `.zonechip-pill` — `--zone-i` from the selected index (clamped, so an
  unrecognised zone parks it on the first chip). The active chip drops its own
  accent block *and its backdrop-filter*, which would otherwise smear the pad's
  crisp border sitting directly behind it.
- `.seg-pill` — the switcher on Effects, one row of four, positioned by `--seg-i`

**Exits, which is what was actually missing.** A sheet had four ways in and only
one animated way out; the flick had an exit, while the scrim tap, the close
button, Escape and hardware-back all ripped it out mid-frame.

- `Sheet` now separates `open` (the caller's intent) from `visible` (what is on
  screen), holding the panel for `EXIT_MS` (240ms, matching `--dur`) while
  `.is-leaving` plays `sheet-down` / `sheet-unpop`. A timer, not
  `transitionend` — jsdom fires neither and the panel and scrim finish at
  different moments. `draggedOut` suppresses a second exit after a flick, which
  has already animated the panel away before it calls `onClose`.
  **A leaving sheet is a picture of a sheet:** it drops `role="dialog"` and
  `aria-modal` immediately and takes `aria-hidden` + `pointer-events: none`, so
  no screen reader announces a modal that is already dismissed.
- `Toast` mirrors this with `toast-lift`. The store still owns *when* a toast
  ends (single owner); the component owns only how it looks going.

**Entrances and press feedback** for things that used to pop: favourite rows
(`.anim-rise`, 30ms stagger, capped), the advanced panel and scanned device
rows, the Home connect card and running banner, the search clear button
(`amb-pop`), and both card check badges. `.pressable` added to the zone chips,
family tabs, favourite rows, and the search clear.

**Two half-transitions fixed:** the colour swatch snapped to a new hue while the
rest of the app tweened `--light`, and `StatusPill` transitioned only
`background-color` while its border and text hard-cut.

**Deliberately left alone:** the outgoing screen on a tab change is cut, not
faded. iOS cuts its own tab changes, and crossfading would require both screens
absolutely positioned and overlapping — breaking the two `position: sticky`
elements inside them. The reasoning is in `App.css` so it does not get
"fixed" later.

Dead `@keyframes amb-shimmer` removed; a test now fails on any keyframe nothing
references.

## 9f. Music Sync — `android/.../afterglow/`, `src/services/musicSync.js`

The cabin follows the music the phone plays. All of it runs inside Ambiance; it used to need the
Phone Server app, and no longer does.

| Part | Job |
|------|-----|
| `MusicListener`, `NowPlaying` | The song, its position and its cover, from Android's media sessions. Android gives these only to an app with **notification access**; no notification is read, and the manifest filters every kind out |
| `LrclibClient`, `LyricTiming` | Timed lyrics from lrclib.net, and which word is being sung |
| `SoundLevels`, `AfterglowMusic` | Beats in the sound the phone plays (`RECORD_AUDIO`, never the microphone); without it, the mood's tempo |
| `AfterglowPainter` | Afterglow itself: on the phone (`AfterglowActivity`) and on the car screen (`car/AfterglowEmbed`) |
| `AfterglowConductor` | The same colours and beats with no Afterglow on screen, or the phone locked |
| `AfterglowLights` | What the lights show: colours, beats, brightness. Sends through `lights/LightsLink` |
| `MusicSyncBridge` | The switch, shared by the phone and the car. The native side is the truth |

- **It leads, it does not own.** Music Sync sends through the app's one link (§9j). The page stops sending
  while it is on; there is no hand-over to wait for.
- **It listens to the player's own sound** (`PlayerSounds`). Android's Visualizer on session 0 hears the
  phone's output, which is silent while Android Auto has the music, so in the car no beat was ever heard.
  Players announce their audio session for equalizers; that one is heard wherever the sound goes. While
  beats are heard, only they lift the lights; the sung words and the mood's tempo are for when none are.
- **Switched on with nothing playing, it waits**: the lights stay the driver's until a song plays (`waiting`).
- While the lights are not linked, `AfterglowConductor` only looks now and then: no beats, no lyrics, little battery.
- **Known limit:** it reaches for the lights wherever music plays while it is on, not only with Android Auto.
- **Never more than three rises a second** (`RISE_MS`), and lower after dark (`SmartSettings.ceiling`).
- The lights move through the song's colours with its lines and beats (`AfterglowLights.FEELS` says
  how fast in each mood), and the card says whether they are linked, or why not.
- **Touching any light control turns Music Sync off** and sends what was chosen (`controller.handsOn`,
  `tookOver`, `replay`; `useCanLight` keeps the controls usable). They used to be disabled while it
  was on, without a word. A colour, mood or effect chosen with the lights off turns them on.
- **A cover still loading is not a song without one** (`Track.artPending`): the lights keep the last
  song's colours until it arrives, rather than flash others first.
- The car paints on a software canvas on purpose: a hardware one aborts the process when Android
  Auto swaps the surface.
- **Designs** (`AfterglowDesigns`, `src/state/afterglowDesignStore.js`): what moves behind the lyrics,
  one choice for the phone and the car, saved under `ambiance.afterglowDesign`. Their soft parts are
  drawn into the small background bitmap, or the car's software canvas could not keep up. The cabin's
  lights are the same in every design.
- **The speed is the car's own, or the phone's GPS** (`car/TripMeter`, `SpeedSource`, `PhoneSpeed`). Most added car
  screens share none, and some give a zero that never moves: after 4 s without one, or once the phone travels while
  the car says 0, the GPS is used. It needs Location allowed. Android gives it only to an app in front, a right Android
  Auto has to pass on to Ambiance; `tools/car-sim/gps.sh` tests the meter, and says how to check that right.
- Lyrics and covers that fail (no signal) are tried again while the song plays. The search for lyrics has a queue
  of its own (`net`): with a bad signal it takes many seconds, and the cover's colours used to wait behind it.
- **Samsung stops an app's screen updates** once its phone screen is left, though it may be on the car
  screen: a page that starts then is never drawn. `CarWebHost.keepDrawing` notices and redraws it.
- Not on iPhone: iOS does not tell an app what another one is playing.
- **In a real car Android Auto shows only apps recorded as installed from Google Play.**
  A plain `adb install`, or opening the APK, makes Ambiance vanish from the car (not from the Desktop
  Head Unit, which skips the check). Android 17's installer takes the name only from an app:
  `CarInstallPlugin`, Settings → *Show Ambiance in the car*. 14 to 16 take it only from the shell:
  `tools/install-for-car.ps1`.
- `AfterglowEmbedTest` (androidTest) paints the car screen on a virtual display, no car needed.

## 9g. Motion pass two — motion that misfired, nothing jumps, the car as light

§9e gave the app its moves. This pass is about moves that fired at the wrong time or not at all, and
about the places where the page still jumped. Same rules as §9e (transform and opacity only, tokens
only, dead under both reduced-motion switches), plus: no new dependency, nothing load-bearing on a
new browser feature (the iOS target is 14), and **no React state waits on an animation**. Two stated
exceptions to transform/opacity: `--wash` (a registered colour) and the tracer's `stroke-dashoffset`.

**Vocabulary.** The tokens added in §1. Every loop runs on `--ease-loop` and one of the three
`--dur-breathe*` (an ease-out lurches at each turn of a loop). Pads slide on `--dur-slide` /
`--ease-spring-soft`; the sheet rises on `--ease-drawer` and leaves on `--ease-exit`. A JS timer that
stands in for an animation (`EXIT_MS`, `DRAW_MS`, `SHEEN_MS`, `SWEEP_MS`, glide's fallbacks) equals
its token, and `motionFixes.test.jsx` fails when the two drift.

**`services/motion.js`** answers for anything moved by script, which the stylesheet's kill switch
cannot reach: `motionAllowed()` (both switches), `calm()` (the car screen), `motionToken()` /
`motionMs()` (a token as the stylesheet defines it), `settleReplays()`, `scrollInstant()`,
`scrollToTop()`.

**One-shots play once.** Screens are hidden with `display: none`, and coming back from it restarts
every CSS animation in the subtree, not only the screen's own entrance: each return to a tab replayed
the connect sweep, old sheens, check pops and the whole card cascade. `App.jsx` (a layout effect on
`tab`): a first visit plays; a return visit calls `settleReplays(screen)`, which finishes every finite
CSS animation inside it except the screen's own `amb-screen-in`. Loops, transitions and script
animations are left alone. The same effect restores each tab's own scroll position, instantly.
Things that are events are no longer hung off a state: `hooks/useHeroMoments.js` (the selection
pulse, the connect sweep), `hooks/useSheen.js` (the sheen span unmounts after `--dur-sheen`),
`hooks/useSettled.js` (a cascade's classes are dropped after its first showing: the effects grid once per
family, however often you come back to it, the saved list once, so a card shown again or a reordered row never
replays it).

**`backwards`, not `both`.** An entrance whose last keyframe is the element's natural state fills
`backwards`. `both` kept the finished animation in charge of `transform` and `opacity`, so the element
could never transition either again. Where the end state is *not* a constant, the keyframes have no
`to` at all (`amb-light-up`: the car's lights come up to the level they are really at).

**The press.** `.pressable` sets `transition`; any later rule that sets `transition` replaces the
whole list and the press then snaps. `--press-transition` is named in each such list (`.chip`,
`.nav-item`, `.seg-btn`, `.colorbtn`, `.ag-theme`, `.dc-refresh`, `.app-settings`). A new list on a
pressable control must carry it too.

**Sheet** (extends §9e; how it opens and closes is superseded by §9k). A flick puts `--sheet-exit` /
`--sheet-exit-ease` on the layer (`exitEasing()` in `sheetDrag.js` carries the flick's speed into the
curve), the dim follows with `.is-following` and takes no taps on the way out. A leaving sheet renders the
title, children and footer it last had while open. At ≥900px the dialog opens on `--dur` and leaves on
`--dur-fast`.

**Toast** (supersedes §9e's `toast-lift`). The pill is not keyed on the toast: it stays, and
`.toast-body`, keyed on the id, ticks over. The exit is a transition under `.is-leaving`, so a toast
arriving mid-exit brings the same pill back. `EXIT_MS` is 140.

**Brightness.** `--i` is counted from the level the bar was at, not from the left end. `.is-dragging`
is set by the pointer handlers themselves (a class, not state: it must be on before the change is
drawn): no delay, thicker bars, and the readout does not tick under a moving thumb. The dock takes
`.is-off` with the power off and the gauge dims with the cabin.

**Tab pad.** With Settings open no tab is selected: `data-none` on `.nav-list` fades the pad in the
slot it last had. Tapping the tab you are on scrolls to the top.

**Glide — `services/glide.js`.** `watchGlide(container)` (and `glideRef`, a module-level React 19 ref
callback that returns its cleanup) remembers where each direct child sits. When one has moved it
plays the move as an additive transform (`--dur-slide`, `--ease-drawer`); when one has gone it leaves
a fading copy (`.is-ghost`, `aria-hidden`, `inert`, ids stripped) where it was. Positions come from
`offsetTop`/`offsetLeft`, so a glide in flight never skews a reading. It compares places on the
glass, not on the page: when the browser holds the view still by scrolling (a card above the
viewport went), nothing glides and the copy stays out of sight with the card's old place. Sites:
`.home`, `.fav-list`, Settings' `.screen`. It marks its container with `data-glide`
(`position: relative`) and never touches `className`, which `carHome.test.jsx` pins. It never moves
a child that has `data-glide-skip` (the tablet's `.home-panes`: a sticky pane inside), is sticky or
fixed, or holds a `.sheet-layer`. It does nothing at all without `ResizeObserver` or
`Element.animate` (jsdom), under either reduced-motion switch, or on the car. Not nested. If it ever
misbehaves: `[data-glide] { overflow-anchor: none }` for a double shift, `GHOSTS = false` for the
copies, or remove a site's `ref={glideRef}`; each is one line.

**Jumps designed away rather than animated.** The caption under the car is one box, two lines tall;
a running effect is named inside it (`.is-mode` keeps it showing where the caption is hidden for
room: the car screen, a phone on its side). The effects "Running" bar is always mounted *after* the
grid and floats (`.effects-active.glass-dock`, sticky above the tab bar, shown by `.is-on`), so
starting an effect no longer drops the grid under the finger. The family blurb reserves two lines on
a phone. A look just saved gets `.is-new` and is scrolled into view.

**The car as light** (§2). A CSS `filter` on the group holding the SVG glow filter *replaces* it: the
selected zone lost its glow to a `brightness()` rule, and in All cabin, the default, nothing glowed.
The two nested groups are what prevents that. The connect sweep waits for the launch and the draw,
runs nose to tail, and unmounts. The outline fades over its last `--dur` instead of blinking off.

**Rare moments.** When the link comes up, disabled controls ease awake and the six quick moods
ripple 30ms apart (`--i`); the status dot pings one ring. While connecting, the connect card's icon,
Settings' pinned card and Music Sync's knob pulse. Colour handles ride a rail by `transform`
(`data-grab` turns the glide off under a finger). A saved look sweeps the same sheen as a mood.
Effect previews pan a wider child (`.effectcard-paint`) by `transform`, out of step with each other.

**How the car screen looks.** Android Auto sends the page as a video of some 700 lines, and the car stretches it over its own
screen, 4K or not. So there (and only there) the car on Home and on the mood cards is the rendered one of version 2's own
screens (`engine/cabinPicture.js`, `components/CabinPicture.jsx`; maps made by `tools/cabin-render/web.py`), worked out in a
canvas with the phone's own sums; lines, small print and the backdrop are a little stronger (`App.css`,
`AmbientBackdrop.css`). The page fills the whole surface, into Android Auto's rounded corners; `CarWebHost.edges()` says how
much of each side to keep clear, and `carShell.js` puts that into `--sat`/`--sar`/`--sab`/`--sal`. The top right corner is
Android Auto's own button: no control of ours stands there. Home is never scrolled: what is left of the height goes to the
car and the moods. `CarShapesTest` (androidTest) draws every page at any car's size, to look at.

**The car screen.** Its existing motion is unchanged, the launch video included. New decorative
motion is off there: glides (`calm()`), the ripple and the ping (`html[data-shell='car']`).

**Deliberately left alone.** The cut on a tab change, the power glyph's pop, the check-badge pops and
the launch timeline's numbers (all settled). The outline still draws on `--ease`: its hand-off from
the video has to be judged on a device before that curve changes.

Tests: `motionFixes.test.jsx`, `continuity.test.jsx` (glide as arithmetic, and against a stand-in
for the three browser pieces it leans on), `heroLight.test.jsx`.

## 9j. The light link — `android/.../lights/`

One link to the controller for everything on Android: the phone page, the car page, the car's menus, Music
Sync and the greeting. There were three, which handed the controller to each other and failed separately.

| Part | Job |
|------|-----|
| `LightsLink` | Opens while anyone `want`s it, closes 20 s after the last leaves, comes back by itself after a drop and says again what the lights showed. One command at a time, 40 ms apart |
| `LightRules` | The rules, free of Android: which commands exist, what a newer one replaces, when to retry, when a drive is a new one |
| `car/WriteRoutes` | Which channel and write type this controller takes. A write without an answer proves nothing: only *Test my lights* (`services/lightsCheck.js`) can confirm a way, and then it is remembered |

- **The microphone's off goes before the first colour of every link** (PROTOCOL.md, `<040500>`).
- **`ambiance.chosen` is what the driver picked** (`services/chosenLook.js`), apart from `ambiance.light`, which
  follows whatever is sent. It is what comes back, and what the greeting shows.
- **Two pages, one truth.** Phone and car run two copies of the page. Each hears what the other saved
  (`savedElsewhere.js`, `PageStore.java`) and shows it; neither paints an old look over a new one.
- **The welcome fade is once a drive** (`LightsLink.claimWelcome`), to whoever asks first. A drive lasts as
  long as Android Auto stays connected (`Drive`), however long the link was let go for meanwhile; without
  Android Auto, 20 minutes with no link begin a new one. After dark every fade stops at the night limit, the
  page's own too (`autoCeiling()` in `services/smart.js`, `SmartSettings.ceiling`).
- **The greeting never has the last word.** It re-reads the chosen look when the lights answer (something may
  have been tapped before that), and its commands are dropped once a screen has sent anything (`untouchedSince`).
- **A stop with Ambiance closed by Android:** on the next link in the same drive the saved look is sent
  (`savedLook()`), as the controller may have lost its power and nothing in memory says what it showed.
- **The end of a run of commands is said once more** (`Repeat`): the controller never answers, and two commands
  that travel in the same meeting of the radios can cost one of them. Not over an effect, nor while the music leads.
- A command with nobody holding the link opens it, and it closes again 20 s later.
- Controls are never dead on Android: what is touched before the controller answers goes out when it does.

### In a browser: Chrome, and Bluefy on an iPhone (`services/webBleTransport.js`)

- **The controller in the car offers writing without an answer only, on both channels** (read by the A73,
  2026-12-30: `ffe2: write-no-answer notify, ffe1: write-no-answer notify`). The page used to ask for an answer
  first, which an iPhone may never give: it said "connected" and no command arrived. It now writes only as a
  channel says it can, and every step has a time limit.
- The chooser needs a tap, once. After a drop the same device is linked again without one (`canReturn`,
  `connectPinned({ again: true })`); when that fails, the next tap on Connect asks again.
- Ambiance cannot listen there itself (`canHear()`): the voice sheet has a box, and the phone's keyboard its
  own microphone. What is said is understood by the same code.
- `test/webBle.test.jsx` has a stand-in for that controller; `tools/car-sim/browser.mjs` tries the built page in
  real Chrome on the emulator. Bluefy itself has not been tried.

## 9h. Voice — `android/.../voice/`, `src/voice/`, `src/services/voice.js`

Tap, speak, done, in English or Hindi, on the phone, without internet.

- `Ears.kt` records (the car's microphone through Android Auto, `car/CarMic`; the phone's, `PhoneMic`) and pipes the
  sound to the **on-device** recogniser. The other one refuses an app that is not in front on the phone
  (error 9), as in the car. It is woken only when speech begins: it takes a pause before it for the end.
- `understand.js` is pure: words in `words.js` (English, Hindi script, Hinglish), rules for "not", "a bit more",
  "the back too", and for telling how it is ("light kam hai") from how it should be ("light kam karo"). It takes all
  the recogniser's guesses and uses the one that makes sense. When one language makes none, the same recording is
  read in the other. `test/voice.test.js` is a table of 400 phrases: add yours there first.
- `act.js` does it through `controller.js`, so a wish behaves like a touch. Never a flashing effect. A brightness
  asked for in the dark turns the lights on. "Dimmer" counts from how bright the cabin really is, which the car's screen
  asks the app (`AmbianceCar.lit()`): after dark that is less than the look. "Party mode off" goes back until the party
  is behind, over what was changed in it since. "Stop" with nothing moving here still sends a colour: the phone may be what
  moves the lights, and stands down for it. "Surprise me" is a ready-made look other than the one there is; a test
  hands it its own way of drawing one. A look that is given a new name still answers to the old one (`LOOKS`, `words.js`).
- **Both sides read the same.** The phone's screens do all this in Kotlin (`Understanding.kt`, `Words.kt`, `Act.kt`), the
  car's screen here. A word or a rule goes into both, then `node scripts/voice-fixture.mjs` (what the page makes of
  some ten thousand wishes, for `UnderstandingTest` to compare) and `node scripts/car-catalog.mjs` (the words for the
  car's own voice button, `Wish.kt`).

- **Listening as it opens in the car** (`carListens`, off by default): opened on the car screen, by hand or with
  "Hey Google, open Ambiance", the page listens for one wish with no tap. Google's own voice button cannot be used:
  Gemini passes requests only to its partner apps. `CarWebHost.voiceOpened()` says whether someone opened it; within
  20 s of Android Auto connecting nobody did, it puts the last app back by itself. A touch or leaving the screen
  calls it off, silence or other talk ends it without a word, and Google's "Opening Ambiance" is not taken for a wish. Never during
  a call. Tried on the A73 with the car screen simulator and the real Gemini, 2026-12-31: "Open Ambiance" from Maps
  opens it and the wish is done. Asked for while it is on the screen already, Android Auto tells the app nothing.

## 9i. Smart — `android/.../smart/`

- `CarArrival`: Android Auto connecting starts the cabin, with Ambiance closed. Not nearness: the controller may
  have power in the driveway.
- `Daylight`, `Sun`: dark by the car's day/night signal near dusk and dawn, else worked out from the date; no
  location. Automatic light and Music Sync then keep to `nightLevel`; what is set by hand always wins.
- `Habits`: counts what is chosen by hand and kept, on this phone only, left out of backups. Offers once.
- `SongMemory`: each song's colours, for when its cover will not load.
- Tests without a car: `tools/car-sim/README.md`.

## 9k. Motion pass three — nothing breaks, nothing drags, and the look meets Apple's numbers

§9e gave the app its moves and §9g fixed the ones that misfired. This pass interrupted every animation
halfway, counted what a frame costs, and checked the look against Apple's published numbers, in a real
browser, before and after. It added almost no new motion.

**A sheet has two poses and a transition.** Closed is `transform: var(--closed)` (`translateY(100%)` on a
phone, a 3% scale at ≥900px); `data-mounted` on the layer opens it, `.is-leaving` closes it. Keyframes
always start from their first frame, so a sheet closed while it was still rising jumped to fully open and then
left. `data-mounted` is set by `arrive` (`services/motion.js`), a ref that reads a size first: that is what gives
the transition somewhere to come from (`@starting-style` does not exist on iOS 14). Leaving is decided in a layout
effect, so the sheet turns round in the frame of the tap. The clip player and the voice question open the same
way: use `ref={arrive}` for anything that can be closed while it is still opening.

**A hand can catch it.** `onPointerDown` reads `liveOffset()` **before** it changes anything. A sheet caught
rising, settling or flying out stays where it was caught; a mere touch on it then sends it home, or, if it had
been flicked, on by how far it had got. A hand that rested 50ms throws nothing, a `pointercancel` always goes
home, a second finger is ignored. Only what is drawn takes taps (`.sheet-layer { pointer-events: none }`), so
the page answers while a flicked sheet is still flying. A tap within 250ms of opening is let go by: the second
of a shaky pair landed on the colour pad and turned the cabin nearly black.

**Focus.** The sheet itself takes it on opening (no ring round the X), unless a field asked for it, and gives
it back on closing. Neither effect depends on `onClose`: callers pass a new one on every render, and the focus
used to leave the Rename field after every letter.

**The page lock is on `<html>`, and counted.** `html` is `overflow-x: clip`, so `overflow: hidden` on `body` stays on
`body`, cuts the page to one screen and throws it back to the top. The count (`lockPage`) is for two sheets that
close in the wrong order, as when a phone is turned: saving and restoring left the page locked for good.

**The colour sheet lives inside the dock**, on purpose: you watch the car while you pick. That has three
consequences, all in `ControlDock.css` and `Sheet.css`. On a phone `.dock-floating` carries a `transform`, so the
sheet stands on the dock with or without a blur. At ≥900px `.dock-panel` must **not** carry a blur, a filter or a
transform (its glass is a `::before`): any of them makes it the box a fixed element is measured against, and the
dialog has to hang from the top right of the *screen* to fit the car's. And `.dock-panel` has a `z-index` above the
zone chips'. On a phone held sideways the dock lies in the page, so there it gives up its transform, its blur and its
`z-index` (which counts on a flex item, static or not) and the sheet rises from the bottom of the screen, over
everything. The anchored panel is solid: glass inside glass has nothing to blur, and the page showed through.

**Sliders.** `.brightness-track` is `touch-action: pan-y`; a touch sets nothing until it has moved 10px sideways,
or lifts within 16px of where it landed. A mouse, and the car screen, act at once. A level set by hand lights all
its bars together; the cascade is for one that arrives by itself.

**The colour of a drag.** `LightVars` is the one component that hears every colour for the stylesheet's sake; `App`
used to, and App is six screens. While a handle is held `services/lightVars.js` writes `--light` and its family only
on `.ambient-backdrop` and `.dock` (anything new that is drawn from `--light` outside those two has to be added to
`SHOW_IT`), `data-light-held` switches off every fade towards the colour (the list is in `glass.css`), and the page
catches up on release, before the fades come back. `ColorSheet` draws each move once, and drops a waiting colour when
a newer one is sent; letting go always draws as well as sends, as a mood may have come in while the finger lay still. On the phone `services/storage.js` holds back `ambiance.light`, and only that key, for 100ms.

| | Before | After |
|---|---|---|
| Work per colour move, laptop at full speed | 31 ms | 6 ms |
| The same, processor slowed four times | 157 ms | 40 ms |
| Components React runs per move | 499 | 52 |
| Style passes after the finger stops | 31 | 0 |
| Frames drawn in 3 s with nobody touching | 181 | 0 |

**An idle phone screen draws nothing.** The backdrop's drift and the connected dot's breath are for the car screen
only. Anything that loops for as long as the app is open brings those 60 frames a second back.

**Dash Cam.** The clip player is registered with `registerSheet`, so back and Escape close it, leaving the tab stops
it (and a clip that was still being fetched does not open), and it fades out. The storage bar keeps its room until
there is a reading. Back ends the page version 2 opened, with whatever was on its way: the next page takes those clips up
again, once, as it first reads the list (`takeUp`, dashcamUpload.js).

**The car's half screen.** Android Auto keeps the top right corner, so the microphone, the pill and the gear stand well
in from it and reached over the titles. Home's header is one line as tall as they are, and every other screen's title
starts below them.

**The voice sheet** keeps the line for what was heard and the row to type in from the first moment, so the
microphone does not move while you speak. `failed` in the voice store says a command was understood and could not be
done; only then is there no check.

**The look.** Words in `--accent-text`, ink from `theme/ink.js` on anything filled with the light, solid means solid in
all three ways of asking for less glass, and `data-scrolled` on `<html>` darkens the edge under the phone's clock once
something has scrolled there.

Tests: `sheetHold.test.jsx`, `smooth.test.jsx`, `appleLook.test.jsx` (contrast is computed from `tokens.css`),
`voiceSheet.test.jsx`.

## 9l. The Effects page — for someone who has never heard of a light controller

`src/data/effectGroups.js`, `src/screens/EffectsScreen.jsx`. The owner asked (2026-12-30) for a page a person who
is not technical can use. What changed, and why:

- **Two questions, answered by looking.** How should it feel: Calm, Flowing, Party, Music. Which colour: eight dots.
  They replace the controller's menus ("RGB", "Magic Dazzle"), the counts, the search box and four paragraphs. The
  first card sits 255px down a phone, at the top half of the screen, instead of below the middle.
- **Eight first, the rest behind "Show all".** `PICKS` holds the eight; `test/effects.test.jsx` keeps them varied and
  proves that all 199 are still there, once each.
- **Plain names.** `friendlyName("Cyan Yellow Purple Extension")` is "Aqua, yellow & purple stretch". Only what is
  shown changes: the store, saved looks, the voice and the car's own menus keep the controller's name. Anything that
  names a running effect asks `labelFor(mode)`, so Home, Saved and Effects agree.
- **What matters only while an effect runs comes with it**: its name, Slow to Fast (`<Brightness ends>`), and Stop. No
  toast repeats what the bar says. From 700px it is one row.
- **Calm and Flowing never flash.** Party says it is best when parked. The previews of flashes and jumps hop to the
  next colour instead of blinking.
- "Blue" means blue: an effect in every colour is not in the answer, and those in one colour come first.

## 9m. The steering wheel's voice button — `android/carvoice/`, `voice/Wish.kt`, `car/WishReceiver.kt`

The button belongs to Google, and no app can have it. Google does pass "Play … on <a music app>" on, so **Car Lights**
(`carvoice/`, an app of its own: being a music app changes how Android Auto shows an app, and Ambiance's car screen
works) is a music app that plays nothing and hands the words to Ambiance, by a broadcast only an app with the same
signature may send. `Wish.kt` reads them without the page, from the page's own words (`assets/wishes.json`, written by
`scripts/car-catalog.mjs`), and `WishReceiver` turns Music Sync off, sends the look and saves it as the chosen one,
which open pages pick up. From the phone to the real lights this works (2026-12-30). **Not yet seen: Gemini passing
the words on in the car.**

## 9n. Found on the real phone (Galaxy A73, 2026-12-30)

- **Nothing saved came back at start.** Every store reads at once while the Preferences plugin is still loading; only
  the first waited, the rest were told there was no store. The last colour, the saved looks and the Afterglow design
  opened as if never saved, and the next save wrote over them. `services/storage.js` now shares one opening
  (`test/restart.test.jsx`). In a browser and in the tests localStorage hid it.
- **The recogniser may stop early.** With noise around it finds the wish over while sound still comes, closes the pipe
  and reports error 5. `Ears.kt` then reads the whole recording once more. Not yet reproduced with the change in.
- **Titles ran under the round buttons** on phones up to 384px wide, once the microphone is there: `App.css`.

## 9o. The car sound — `android/.../sound/`

A sound that suits each song, and heavy bass held back so that the doors do not buzz. It was built and measured as an
app of its own, **AutoEQ** (`Desktop/HycrossAutoEQ`), and is part of Ambiance since 2026-12-31: the owner chose one app
for the lights and the sound. It is off until the owner turns it on.

| Part | Job |
|------|-----|
| `CarSound` | What the screens use: `state` to show, and a call for each button |
| `SoundCore` | How the parts meet. Free of Android types: `SoundCoreTest` plays whole drives with a made-up phone |
| `Phone` | The real phone around it. The song, the streams and Android Auto come from `NowPlaying`, `PlayerSounds` and `CarArrival`, so nothing is watched twice |
| `engine/` | The limits of a curve, the guard against buzzing, and the effects that apply them |
| `brain/` | Which style fits a song: the owner's own, saved, words in the title, Apple's free song search, the artist |
| `SongStore`, `SoundSettings` | `files/song_sounds.json` (2,000 songs; the owner's own are never dropped; not in the cloud backup) and the preferences `ambiance_sound` |
| `SoundCard`, `AutoEqPlugin`, `autoEq.js`, `AutoEqCard.jsx` | The page's switch and line, on the phone and the car's screen, under the names they had for AutoEQ |

- **Measured, and not to be changed without measuring again** (`tools/sound`): the order headroom, curve and punch, hold
  below 129 Hz, filter, limiter (with the filter in front, the hold never acts); the 84 ms frame (with Android's 10 ms
  bass is about 25 dB rougher); a band's number is its *upper* edge, and a band switched off is mute; the filter at 12 dB
  an octave; at least 1 dB more headroom than the biggest boost; 31 and 62 Hz never above +2, every bar within 6.
- **On the player's own stream, never on all sound** (session 0): that is silent with Android Auto connected, and Maps'
  voice and calls stay as they are. Never a Visualizer on it: the lights' beat needs the only one there can be.
- Every call to an effect is on the sound's one thread, and any of them may throw. `SoundDesk.mend` repairs, and leaves a
  stream to an equaliser that insists. The plain equaliser (Android 8, or `CarSound.simple`) clicks at each change, so it
  gets one call for each.
- **Only in the car**: Android Auto, or the Bluetooth output that is the car, as the owner says; until the owner does, as
  the device says of itself. Earbuds sound as they always did. And only with the notification access Music Sync has too.
- **Off, it costs nothing**: no holder on `NowPlaying`, no receiver, no timer, no thread. On and away from the car it only
  waits for the car, and does not look at the songs.
- **No notice, and no service.** AutoEQ had both, so as not to be stopped in the middle of a drive. Android itself holds on
  to Ambiance for its music listener; Music Sync has always lived by that. Were it stopped all the same, the listener is
  started again, and the effect with it: `PlayerSounds` has written down which stream it was.
- Only the song's title and artist leave the phone, to Apple's search, and only in the car.

**Two equalisers on one stream take it from each other**, and AutoEQ may still be installed. Where it is, signed with the
same key, and switched on, it has the sound: Ambiance stands back and says so (`Reach.OTHER_APP`). Until it has answered,
Ambiance waits. The page's switch stands for whoever has the sound: off is off for both, and on is Ambiance.

- **The agreement.** Content provider `com.hycross.autoeq.remote`, exported; `call()` refuses an app signed with
  another key, and Ambiance ignores a provider of that name that is not signed with its own. `call("state")` and
  `call("switch", "on"|"off")` return a Bundle: `v` = 1, `ready`, `on`, `works`, `status`, `sound`. `state` may take 2 s
  when AutoEQ has to start; `switch` answers once it is so. A notice on `content://com.hycross.autoeq.remote/state`
  says that something changed.
- Every question is asked off the main thread, through an unstable client: AutoEQ may be updated, stopped or frozen in
  the middle, and Ambiance is to notice no more than a missing answer. It asks again after 0.7 s: Android lets the first
  question through before a freshly started AutoEQ is ready for it.
- `works` means that the player's stream is being shaped, not that anyone hears it. The song's sound stands beside the
  name, so the line below fits in one row and the card keeps its height from song to song. That line (`status`) names
  no button: it is shown where there is none.
- On the car's screen each tap has a number, and so has its answer (`autoEqTurned` {id, now}): a late one is not taken
  for the answer to the next tap.

Tests: `sound/*Test.kt`, `autoEq.test.jsx`. Measured on the Galaxy A73 as AutoEQ; the lights follow the beat the same with
it. **In Ambiance itself not yet measured on a phone, nor heard in the car**: `tools/sound/README.md`. The S26 Ultra has not
been measured at all; should its bass sound rough, `CarSound.simple`.

## 10. Conventions

- The app is called **Ambiance** in every user-visible string.
- No emoji as icons, anywhere. SVG only, consistent 1.75 px stroke.
- No hardcoded hex in components — tokens only; the one dynamic value is the live light colour.
- `VITE_TRANSPORT=mock` selects the mock transport for UI work without hardware.
- Files under ~300 lines; split rather than sprawl.
- Never claim a light state the firmware cannot deliver.
- Motion (§9e, §9g, §9k): transform and opacity only, tokens only, and it stops under both reduced-motion
  switches. An entrance plays on a first showing and fills `backwards`. A transition list on a
  pressable control names `var(--press-transition)`. Nothing in React waits on an animation, and a
  timer that stands in for one equals its token. New decorative motion stays off the car screen.
  Whatever can change its mind halfway is a transition, not keyframes, and nothing loops on an idle
  phone screen.
