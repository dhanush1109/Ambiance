package com.ambiance.hycross.ui.stage

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.CabinMoods
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Link
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.cabin.SceneJson
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.Habits
import com.ambiance.hycross.smart.SmartSettings
import com.ambiance.hycross.sound.CarSound
import com.ambiance.hycross.ui.effects.EffectBar
import com.ambiance.hycross.ui.effects.Effects
import com.ambiance.hycross.ui.glass.LocalBackdrop
import com.ambiance.hycross.ui.glass.behindGlass
import com.ambiance.hycross.ui.glass.rememberBackdrop
import com.ambiance.hycross.ui.home.LightName
import com.ambiance.hycross.ui.home.Dock
import com.ambiance.hycross.ui.home.Wheel
import com.ambiance.hycross.ui.home.Why
import com.ambiance.hycross.ui.home.WhyLine
import com.ambiance.hycross.ui.home.lights
import com.ambiance.hycross.ui.light.CabinPicture
import com.ambiance.hycross.ui.light.LightField
import com.ambiance.hycross.ui.light.LightState
import com.ambiance.hycross.ui.light.PictureClock
import com.ambiance.hycross.ui.light.Place
import com.ambiance.hycross.ui.moods.Moods
import com.ambiance.hycross.ui.moods.PhotoBody
import com.ambiance.hycross.ui.moods.photoLight
import com.ambiance.hycross.ui.music.GlowBody
import com.ambiance.hycross.ui.music.Music
import com.ambiance.hycross.ui.music.SoundCard
import com.ambiance.hycross.ui.music.glow
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.Said
import com.ambiance.hycross.ui.parts.Say
import com.ambiance.hycross.ui.parts.Sheet
import com.ambiance.hycross.ui.parts.SmallButton
import com.ambiance.hycross.ui.settings.DaysBody
import com.ambiance.hycross.ui.settings.LightsCheckBody
import com.ambiance.hycross.ui.settings.ReadyBody
import com.ambiance.hycross.ui.settings.SendLooksBody
import com.ambiance.hycross.ui.settings.SettingsBody
import com.ambiance.hycross.ui.settings.VoiceSettings
import com.ambiance.hycross.ui.theme.Bounded
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.voice.Asks
import com.ambiance.hycross.ui.voice.Speaking
import com.ambiance.hycross.ui.voice.VoiceBody
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.ln

/** What lies over the stage. */
private sealed interface Over {
    data object Settings : Over
    data object Ready : Over
    data object Days : Over
    data object Looks : Over
    data class Photo(val colours: Pair<String, String>) : Over
    data object Check : Over
    data object Status : Over
    data object Glow : Over
    data class Look(val look: SavedLook) : Over
}

/** What is being coloured, and where the wheel came out of. */
private data class Painting(val part: Part, val from: Offset, val open: Boolean = true)

/**
 * The whole app: the light over all of the screen with the car in it, and on that, each screen's own things.
 *
 * On Home the car fills the phone. For the other screens it turns on its side, grows small and moves to the top, so what
 * is chosen there is seen on it at once.
 */
@Composable
fun Stage(resumed: Int, allow: () -> Unit, microphone: (then: () -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val density = LocalDensity.current
    val touch = LocalTouch.current
    val still = LocalStill.current
    val core = Cabin.core
    val cabin by Cabin.state.collectAsState()
    val catalogue = remember { Catalogue.of(ctx) }
    val speech = remember { Speaking.of(ctx) }
    val voice by speech.state.collectAsState()
    // only its colours: the brightness changes with every beat, and is the light's alone
    val song by remember { Cabin.musicLight.map { it?.copy(frontLevel = 0, feetLevel = 0) }.distinctUntilChanged() }.collectAsState(Cabin.musicLight.value)
    val cols = lights(cabin, catalogue, song)
    val sound by CarSound.state.collectAsState()
    val glow = glow()
    val picture by produceState(CabinPicture.now) { value = CabinPicture.load(ctx) }
    val light = remember { LightState() }
    val clock = remember { PictureClock() }
    val say = remember { Say() }
    var over by remember { mutableStateOf<Over?>(null) }
    var last by remember { mutableStateOf<Over?>(null) } // still shown while it goes
    fun show(o: Over?) {
        over = o
        if (o != null) last = o
    }
    // Fixed while the app is open: a row must not change its order under a finger
    val habits = remember { Habits.state(ctx) }
    val favourites = remember { habits.optJSONArray("favourites").let { a -> List(a?.length() ?: 0) { a!!.getString(it) } } }
    var offer by remember { mutableStateOf(Offer.of(habits, catalogue)) }
    // asked in the evening about the evening, though the screen may be days old
    LaunchedEffect(resumed) { if (offer == null) offer = Offer.of(Habits.state(ctx), catalogue) }
    light.still = still
    LaunchedEffect(voice.level) { light.voice(voice.level) }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var painting by remember { mutableStateOf<Painting?>(null) }
    var found by rememberKept(ctx, "found_the_car")
    var dragging by remember { mutableStateOf(false) }
    val scrolls = Scrolls(rememberLazyGridState(), rememberLazyGridState(), rememberScrollState())
    val dawn = remember { Animatable(0f) }
    val turned = remember { Animatable(if (tab == Tab.HOME) 0f else 1f) }
    // how far the page that was left had pushed the car away, and how far that is made good again
    var left by remember { mutableStateOf(0f) }
    val back = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    fun away() = left + ((if (tab == Tab.HOME) 0f else scrolls.of(tab)) - left) * back.value
    fun go(to: Tab) {
        if (to == tab) {
            // the page one is on, tapped again: back to its top
            scope.launch { scrolls.top(to, still) }
            return
        }
        val from = away()
        scope.launch {
            back.snapTo(if (still) 1f else 0f)
            left = from
            painting = null
            tab = to
            back.animateTo(1f, Motion.smooth())
        }
    }
    LaunchedEffect(tab) {
        val to = if (tab == Tab.HOME) 0f else 1f
        if (still) turned.snapTo(to) else turned.animateTo(to, Motion.heavy())
    }
    BackHandler(painting != null || tab != Tab.HOME) { if (painting != null) painting = painting?.copy(open = false) else go(Tab.HOME) }

    // Android's own photo picker: it hands over the one that was tapped, and no permission is needed
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val colours = withContext(Dispatchers.IO) { photoLight(ctx, uri) }
            if (colours == null) say("This photo could not be opened") else show(Over.Photo(colours))
        }
    }

    val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
    val bottom = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Ink.Black).pointerInput(Unit) {
            // Whoever is touched, a change that follows spreads from the finger
            awaitPointerEventScope {
                while (true) for (c in awaitPointerEvent(PointerEventPass.Initial).changes) {
                    if (c.pressed || c.changedToDownIgnoreConsumed()) light.touched(c.position)
                    if (c.changedToDownIgnoreConsumed()) {
                        dragging = false // a new touch is not yet a drag
                        speech.touched()
                    }
                }
            }
        },
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        light.sized(Size(w, h))
        val headY = with(density) { (top + HEAD).toPx() }
        val home = with(density) { Place(w / 2, h / 2 - 22.dp.toPx(), 1f) }
        fun place(): Place {
            val p = picture
            val pw = (p?.width ?: 1440).toFloat()
            val ph = (p?.height ?: 3120).toFloat()
            val t = turned.value
            // edge to edge on a phone; on a tablet, which is wider for its height, not so large that only the seats are left
            val big = maxOf(h / ph * 0.97f, minOf(w / pw, h / ph * 1.2f))
            val long = if (p == null) 0.9f else p.car[3] - p.car[1]
            val small = minOf(w * 0.93f, 470.dp.value * density.density) / (long * ph)
            val away = minOf(away() / density.density, 260f) // dp: further up nothing changes any more
            return Place(
                w / 2, home.y + (headY - home.y) * t - away * density.density * 0.42f * t.coerceIn(0f, 1f),
                exp(ln(big) + (ln(small) - ln(big)) * t), t * PI.toFloat() / 2,
                show = (1f - 0.92f * (away / 190f).coerceIn(0f, 1f) * t.coerceIn(0f, 1f)) * dawn.value,
                room = 0.055f - 0.022f * t.coerceIn(0f, 1f),
            )
        }

        // The car comes up out of the dark, and then its light goes on
        LaunchedEffect(picture == null) {
            if (picture == null) return@LaunchedEffect
            launch { if (still) dawn.snapTo(1f) else dawn.animateTo(1f, tween(900, easing = LinearOutSlowInEasing)) }
            if (!still) delay(260)
            combine(Cabin.state, Cabin.musicLight, LightsLink.cue) { s, m, sign -> Triple(s, m, sign) }.collect { (s, m, sign) ->
                if (!s.ready) return@collect
                // lent for a moment (smart/Signs)
                val feet = sign?.let { Light(it.hex, minOf(it.level, SmartSettings.ceiling(ctx)[1])) }
                if (s.music && m != null) light.show(if (feet == null) m else m.copy(feet = feet.hex, feetLevel = feet.level))
                else light.show(if (feet == null) s.real else s.real.copy(feet = feet), catalogue::movement, place().let { Offset(it.x, it.y) }, dragging)
            }
        }

        val backdrop = rememberBackdrop { light.watch(); away(); scrolls.moving(tab); turned.value; clock.time }
        backdrop.solid = cabin.settings.reduceGlass
        CompositionLocalProvider(LocalBackdrop provides backdrop, LocalSay provides say) {
            Box(Modifier.fillMaxSize().behindGlass(backdrop)) {
                Rehearsal(picture != null, held = { dragging }, busy = { tab != Tab.HOME || painting != null || over != null || voice.open }) { n ->
                    val list = rememberLazyGridState()
                    when (n) {
                        0 -> Moods(cabin, core, catalogue, picture, favourites, remember { PictureClock() }, list, top + PAGE, bottom + 96.dp) {}
                        1 -> Effects(cabin, core, catalogue, picture, remember { PictureClock() }, list, top + PAGE, bottom + 210.dp)
                    }
                }
                LightField(light, picture, ::place, Modifier.fillMaxSize())
                val pages = rememberSaveableStateHolder() // each is as it was left
                AnimatedContent(
                    tab, Modifier.fillMaxSize(), label = "screen",
                    transitionSpec = {
                        (fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 14 }) togetherWith (fadeOut(Motion.quick()) + slideOutVertically(Motion.quick()) { it / 24 })
                    },
                ) { t -> pages.SaveableStateProvider(t.name) {
                    when (t) {
                        // One colour for all of it is what is wanted most. A part is chosen below, or touched beside the open wheel
                        Tab.HOME -> CarToTouch(::place, picture) { at ->
                            found = true
                            touch.click()
                            light.pulse(Part.ALL)
                            painting = Painting(Part.ALL, at)
                        }
                        Tab.MOODS -> Moods(cabin, core, catalogue, picture, favourites, clock, scrolls.moods, top + PAGE, bottom + 96.dp, { photo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { show(Over.Look(it)) }
                        Tab.EFFECTS -> Effects(cabin, core, catalogue, picture, clock, scrolls.effects, top + PAGE, bottom + 210.dp)
                        Tab.MUSIC -> Music(cabin, core, cols, scrolls.music, resumed, top + PAGE, bottom + 96.dp, glow, { show(Over.Glow) }, follow = { core.music(it) }) { SoundCard(sound, cols) }
                    }
                } }
            }

            Shades(top, bottom) { (away() / density.density / 130f).coerceIn(0f, 1f) }

            // ---- the wheel, over the car and under the controls
            val p = painting
            if (p != null) {
                val room = h - with(density) { (top + 66.dp + bottom + 284.dp).toPx() }
                val r = with(density) { minOf(134.dp.toPx(), w * 0.40f, room / 2).coerceAtLeast(84.dp.toPx()) }
                val lowest = h - with(density) { (bottom + 8.dp + 64.dp + 8.dp + 190.dp + 14.dp).toPx() } - r
                val highest = with(density) { (top + 66.dp).toPx() } + r
                val middle = Offset(w / 2, p.from.y.coerceIn(minOf(highest, lowest), maxOf(highest, lowest)))
                val s = cabin.scene
                Wheel(
                    p.from, middle, r, s.light(p.part).hex, if (p.part == Part.ALL) null else s.light(if (p.part == Part.FRONT) Part.FEET else Part.FRONT).hex,
                    p.open, gone = { painting = null },
                    beside = { at ->
                        // another part of the car: that one now; anywhere else: done
                        val pic = picture
                        val touched = pic?.let { place().inPicture(at, it.width, it.height).let { (x, y) -> pic.partAt(x, y) } }
                        if (touched == null || touched == p.part) painting = p.copy(open = false)
                        else {
                            touch.click()
                            light.pulse(touched)
                            painting = p.copy(part = touched)
                        }
                    },
                ) { hex, moving ->
                    dragging = moving
                    core.colour(p.part, hex)
                }
            }

            // ---- the controls
            val bare by animateFloatAsState(if (painting?.open == true) 0f else 1f, Motion.smooth(), label = "bar")
            Bounded {
                TopBar(
                    if (tab == Tab.HOME) "Ambiance" else tab.title, cabin, if (tab == Tab.HOME || cabin.music || !cabin.scene.power) "" else catalogue.caption(cabin),
                    status = { show(Over.Status) }, listen = { speech.talk() }, settings = { show(Over.Settings) }, Modifier.padding(top = top).graphicsLayer { alpha = 0.25f + 0.75f * bare },
                )
            }
            val lost = when (cabin.link) {
                Link.BLUETOOTH_OFF -> "Bluetooth is off. Turn it on"
                Link.NOT_ALLOWED -> "Let Ambiance reach your lights"
                Link.AWAY, Link.TAKEN -> "Not connected to the car. Why?"
                else -> null
            }
            // a mood of the whole cabin has a name of its own
            val name = CabinMoods.now.collectAsState().value?.takeIf { !cabin.music && cabin.scene.power }?.title ?: catalogue.caption(cabin)
            val why = remember(cabin, resumed) { Why.of(ctx, cabin, core) { say(it) } }.takeIf { found }
            // words that come and go stand clear of the controls
            val clear = bottom + if (tab == Tab.HOME) (if (painting?.open == true) 282.dp else if (lost != null || why != null) 262.dp else 214.dp) else if (tab == Tab.EFFECTS) 186.dp else 84.dp
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).padding(bottom = bottom + 8.dp, start = 12.dp, end = 12.dp)) {
                AnimatedVisibility(
                    tab == Tab.HOME, enter = fadeIn(Motion.smooth()) + slideInVertically(Motion.smooth()) { it / 2 },
                    exit = fadeOut(Motion.quick()) + slideOutVertically(Motion.smooth()) { it / 2 },
                ) {
                    Column {
                        AnimatedVisibility(painting?.open != true, enter = fadeIn(Motion.smooth()), exit = fadeOut(Motion.quick())) {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (lost != null) SmallButton(lost) { show(Over.Status) }
                                LightName(
                                    if (found) name else "Touch the car to colour it", cabin.takeIf { found && it.scene.power && !it.music }?.let { c -> c.kept() != null },
                                ) {
                                    val kept = cabin.kept()
                                    touch.click()
                                    if (kept != null) say("You have this one already: ${kept.name}")
                                    else core.saveLook(name).let { look ->
                                        scrolls.moods.requestScrollToItem(0) // it stands first there: seen as Moods opens
                                        say("Kept as “${look.name}”", "Rename") { show(Over.Look(look)) }
                                    }
                                }
                                AnimatedContent(
                                    why, label = "why", contentKey = { it?.text },
                                    transitionSpec = { (fadeIn(Motion.smooth()) togetherWith fadeOut(Motion.quick())).using(SizeTransform(clip = false) { _, _ -> Motion.smooth() }) },
                                ) { w -> if (w != null) WhyLine(w) else Spacer(Modifier.fillMaxWidth()) }
                            }
                        }
                        Bounded {
                            Dock(
                                cabin, core, cols, painting?.takeIf { it.open }?.part,
                                paint = { part ->
                                    val was = painting?.takeIf { it.open }
                                    if (part == null) painting = was?.copy(open = false)
                                    else {
                                        found = true
                                        light.pulse(part)
                                        painting = was?.copy(part = part) ?: Painting(part, Offset(w * 0.12f, h * 0.84f))
                                    }
                                },
                                dragging = { dragging = it },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (tab == Tab.EFFECTS) EffectBar(cabin, core, cols)
                Bounded { TabBar(tab, go = ::go) }
            }

            // ---- questions that may be left unanswered
            val teach = voice.teach
            val ask = teach?.let { "Show this light whenever you say “${it.text}”?" } ?: offer?.question
            Asks(ask.takeIf { over == null && painting == null }, "Yes", "No", Modifier.align(Alignment.BottomCenter).padding(bottom = clear, start = 12.dp, end = 12.dp)) { yes ->
                touch.click()
                if (teach != null) speech.answerTeach(yes)
                else offer?.let {
                    Habits.answer(ctx, it.part, it.key, yes)
                    offer = null
                    if (yes) say(it.promise)
                }
            }

            // ---- what comes up over everything, one at a time
            val shut = { over = null }
            Sheet(over == Over.Settings, "Settings", shut, tall = true) {
                SettingsBody(cabin, core, resumed, ready = { show(Over.Ready) }, days = { show(Over.Days) }, looks = { show(Over.Looks) }, test = { show(Over.Check) }) { VoiceSettings(cabin, core, voice.can, speech, resumed) { microphone {} } }
            }
            Sheet(over == Over.Days, "Special days", shut, tall = true) { DaysBody(cabin) }
            Sheet(over == Over.Looks, "My moods on another phone", shut) { SendLooksBody(cabin, core, catalogue, shut) }
            Sheet(over is Over.Photo, "A light from your photo", shut) { (last as? Over.Photo)?.let { PhotoBody(it.colours, cabin.lit, picture, core, shut) } }
            Sheet(over == Over.Ready, "Is everything ready?", shut, tall = true) { ReadyBody(cabin, sound, voice.can, speech, resumed, allow, { microphone {} }) { show(Over.Check) } }
            Sheet(over == Over.Check, "Test my lights", shut) { LightsCheckBody(core, shut) }
            Sheet(over == Over.Status, if (cabin.link == Link.ON) "Your lights are connected" else statusWord(cabin), shut) {
                StatusBody(cabin, core, allow, test = { show(Over.Check) }, close = shut)
            }
            Sheet(over == Over.Glow, "How Afterglow looks", shut) { GlowBody(glow, cols) }
            Sheet(voice.open, "", { speech.close() }, dim = 0.18f) { VoiceBody(voice, speech, cols) { microphone { speech.talk() } } }
            Sheet(over is Over.Look, "Your mood", shut) { (last as? Over.Look)?.let { LookBody(it.look, core, shut) } }

            // over everything, the sheets too: what they answer would else be said behind them
            Said(say, Modifier.align(Alignment.BottomCenter).padding(bottom = if (over != null || voice.open) bottom + 16.dp else clear, start = 16.dp, end = 16.dp))
        }
    }
}

/**
 * Whatever is drawn for the first time, the phone has to prepare for, and that takes longer than a picture may: the first
 * way to Moods would begin with a jolt. So once the car stands still and nobody touches anything, each page is drawn for a
 * moment, a hair high and behind the light.
 */
@Composable
private fun Rehearsal(ready: Boolean, held: () -> Boolean, busy: () -> Boolean, page: @Composable (Int) -> Unit) {
    var now by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        delay(2_600)
        for (n in 0..1) {
            while (held()) delay(300) // it would stop under the finger
            if (busy()) return@LaunchedEffect // too late: it is being seen already
            now = n
            delay(350)
            now = null
            delay(150)
        }
    }
    now?.let {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                scaleX = 0.02f
                scaleY = 0.02f
                transformOrigin = TransformOrigin(0f, 0f)
            }.clearAndSetSemantics {},
        ) { page(it) }
    }
}

/**
 * Lists go under the clock and the bars: they fade there, so words never lie on words.
 * @param under 0 to 1: how far a list has come up behind the screen's name
 */
@Composable
private fun BoxScope.Shades(top: Dp, bottom: Dp, under: () -> Float) {
    Spacer(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().height(top + 92.dp).drawBehind {
            val u = under()
            drawRect(Brush.verticalGradient(0f to Ink.Black.copy(alpha = 0.55f + 0.42f * u), 0.62f to Ink.Black.copy(alpha = 0.10f + 0.80f * u), 1f to Color.Transparent))
        },
    )
    Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom + 96.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Ink.Black.copy(alpha = 0.62f)))))
}

/** One thing Ambiance has noticed: the look usually chosen at this time of day, for when the car connects (smart/Habits). */
private class Offer(val part: String, val key: String, name: String) {
    private val whenever = mapOf("morning" to "In the morning", "day" to "By day", "evening" to "In the evening", "night" to "At night")[part] ?: "Now"
    val question = "$whenever you mostly choose $name. Start with it when you get in the car?"
    val promise = "$whenever, the cabin starts in $name"

    companion object {
        fun of(habits: JSONObject, catalogue: Catalogue): Offer? {
            val o = habits.optJSONObject("offer") ?: return null
            val look = SceneJson.read(o.optJSONObject("look")?.toString())?.scene ?: return null
            return Offer(o.optString("part"), o.optString("key"), catalogue.caption(CabinState(scene = look)))
        }
    }
}

/** A yes that is kept on the phone. */
@Composable
private fun rememberKept(ctx: Context, key: String): MutableState<Boolean> {
    val prefs = remember { ctx.applicationContext.getSharedPreferences("ambiance_ui", Context.MODE_PRIVATE) }
    val state = remember { mutableStateOf(prefs.getBoolean(key, false)) }
    LaunchedEffect(state.value) { if (state.value) prefs.edit().putBoolean(key, true).apply() }
    return state
}

/** The car on Home: touch any of it to colour it. */
@Composable
private fun CarToTouch(place: () -> Place, picture: CabinPicture?, touched: (Offset) -> Unit) {
    Spacer(
        Modifier.fillMaxSize()
            .semantics {
                contentDescription = "The car"
                onClick("colour the lights") { touched(place().let { Offset(it.x, it.y) }); true }
            }
            .pointerInput(picture) {
                val p = picture ?: return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    val at = place().inPicture(down.position, p.width, p.height)
                    if (p.partAt(at.x, at.y) != null) {
                        up.consume()
                        touched(down.position)
                    }
                }
            },
    )
}

/** How far each screen's own list is scrolled, for the car behind it. */
class Scrolls(
    val moods: androidx.compose.foundation.lazy.grid.LazyGridState, val effects: androidx.compose.foundation.lazy.grid.LazyGridState,
    val music: androidx.compose.foundation.ScrollState,
) {
    /** In px; past the first rows it no longer matters, only that it is far. */
    fun of(tab: Tab): Float = when (tab) {
        Tab.HOME -> 0f
        Tab.MOODS -> moods.far()
        Tab.EFFECTS -> effects.far()
        Tab.MUSIC -> music.value.toFloat()
    }

    suspend fun top(tab: Tab, still: Boolean) {
        when (tab) {
            Tab.HOME -> {}
            Tab.MOODS -> if (still) moods.scrollToItem(0) else moods.animateScrollToItem(0)
            Tab.EFFECTS -> if (still) effects.scrollToItem(0) else effects.animateScrollToItem(0)
            Tab.MUSIC -> if (still) music.scrollTo(0) else music.animateScrollTo(0)
        }
    }

    /** Changes with every px, also far down. */
    fun moving(tab: Tab): Int = when (tab) {
        Tab.HOME -> 0
        Tab.MOODS -> moods.firstVisibleItemScrollOffset
        Tab.EFFECTS -> effects.firstVisibleItemScrollOffset
        Tab.MUSIC -> music.value
    }

    private fun androidx.compose.foundation.lazy.grid.LazyGridState.far(): Float =
        if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset.toFloat()
        // the first row is still laid out for a while after it has gone under the car
        else layoutInfo.visibleItemsInfo.firstOrNull { it.index == 0 }?.let { -it.offset.y.toFloat() } ?: 4_000f
}

/** From the top of the screen (below the clock) to the middle of the small car. */
private val HEAD = 142.dp
/** And to where the lists begin, under it. */
private val PAGE = 236.dp
