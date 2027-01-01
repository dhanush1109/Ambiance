package com.ambiance.hycross.afterglow

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import android.view.Surface
import com.ambiance.hycross.smart.SongMemory
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Afterglow: the lyrics, full screen, in the song's colours, on the car screen ([AfterglowEmbed]
 * in the car package) and on the phone ([AfterglowActivity]).
 *
 * The background is the cover art, blurred, with soft pools of light in up to
 * four vivid colours from the cover drifting over it, and a light running
 * around the screen's edge in the same colours. The song's mood
 * (warm, cool, night, dream, neon) casts its colour over all of it and brings its own
 * particles, which move with the singing ([AfterglowAmbience]).
 *
 * When Afterglow opens, the lyrics fill the screen: the line before (dim)
 * above, the line being sung large in the middle, the next line under it. Sung
 * words take a gradient through the song's colours; the word being sung fills
 * in white with a coloured glow, under a glass capsule that glides from word to
 * word on a spring. The capsule can be switched off ([capsuleOn]).
 *
 * A tap makes the lyrics smaller and brings in two glass panels — the song
 * (cover, title, artist) top-left and a transport bar along the bottom. Another
 * tap gives the whole screen back to the lyrics. The change runs on a
 * critically damped spring, so a tap mid-change reverses it smoothly.
 *
 * Untouched for [IDLE_AFTER_MS], it goes idle ([awake] false): the panels leave
 * and the screen drops its controls, so only the lyrics and the colours remain.
 *
 * A song without timed lyrics gets the sound horizon instead, with Afterglow's own words
 * under it; a song with lyrics gets those words in the line's place wherever
 * nobody sings for a while ([quietAt]). Both move with the music
 * ([AfterglowMusic]: the sound the phone plays once the owner allows it,
 * otherwise the mood's own tempo).
 */
class AfterglowPainter(private val ctx: Context, private val source: AfterglowLights.Source) : SurfaceCallback {
    /** On the phone's own screen ([AfterglowActivity]), not the car's. */
    private val phone = source == AfterglowLights.Source.PHONE
    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    /** The internet has a queue of its own: with no signal a search takes many seconds, and the cover's colours waited behind it. */
    private val net = Executors.newSingleThreadExecutor()
    /** Closed: a search still under way then must plan no other one ([lookUp]), which ended the whole app 12 s later. */
    private var over = false
    private var surface: Surface? = null
    private var width = 0
    private var height = 0
    private var dpi = 160
    private var visible = Rect()
    private var stable = Rect()
    private var running = false

    private var title = ""
    private var player: String? = null
    private var artist = ""
    private var album = ""
    private var playing = false
    private var posMs = 0L
    private var posAt = 0L
    private var durMs = 0L
    private var trackKey = ""
    private var lines: List<LrclibClient.Line> = emptyList()
    private var cover: Bitmap? = null
    private var statusLine = NOTHING_YET
    private var artIdSeen = 0
    private var coloured = false // this song has its colours

    // The vivid colours for the light.
    private var vivid = DEFAULT_VIVID
    // The mood ambience: the song's mood casts its colour over [vivid] and the backdrop,
    // with the mood's own particles and beat effects over the background.
    private val amb = AfterglowAmbience(source)
    private var beatLine = -2

    // No timed lyrics: the sound horizon, with Afterglow's own words under it. Nobody singing for a
    // while (an intro, a solo, an outro): those words in the line's place. The music times both.
    private val music = AfterglowMusic(ctx)
    private val horizon = AfterglowHorizon(amb)
    private val hum by lazy { AfterglowHum(amb, fonts.serifItalic) }
    private var lookupDone = false // the lyrics lookup for this song has come back
    private var lookupAt = 0L      // ... or began this long ago
    private var lyricNote = ""     // why there are no lyrics, small under the horizon
    private var humming = false    // the words are in the line's place
    private var wordMs = 600L      // how long a word takes in this song ([LyricTiming.wordMs])
    private var horizonInGap = false // the horizon last stood under the words in a gap, not in the no-lyrics view
    private var perfAt = 0L
    private var perfN = 0
    private var perfSum = 0.0
    private var perfMax = 0.0
    private val perfPart = DoubleArray(5) // background, particles, edge light, lyrics or horizon, words
    private var perfMark = 0L

    // Lyrics only (0) ⇄ lyrics + song panels (1); the glass capsule on the word being sung.
    private var info = false
    private val mode = Spring(0f, response = 0.42f, eps = 0.001f)
    private val capX = Spring(0f, response = 0.26f)
    private val capY = Spring(0f, response = 0.26f)
    private val capW = Spring(0f, response = 0.26f)
    private val capH = Spring(0f, response = 0.26f)
    private val capA = Spring(0f, response = 0.3f, eps = 0.002f)
    private var capKey = ""

    // Android Auto's dashboard shows the app beside its own cards; a tap there is its own.
    private var dashboard = false
    private var expandedAt = 0L

    /** The glass capsule behind the word being sung; off leaves just the word's fill and glow. */
    var capsuleOn = prefs.getBoolean(KEY_CAPSULE, true)
        private set(value) {
            if (field == value) return
            field = value
            prefs.edit().putBoolean(KEY_CAPSULE, value).apply() // kept for the next time
            capA.target = if (value) 1f else 0f
            if (reduceMotion) capA.snap(capA.target)
            kick()
        }

    /**
     * What takes the lyrics' place: [THEME_MUSIC] the lyrics (always, on the phone), [THEME_SPEED] a speedometer, [THEME_TRIP] the trip so far, [THEME_MIX] the lyrics
     * with the speed under them. The Saved screen's Afterglow themes choose.
     * The song's colours, its particles and the edge light move with the music behind every one.
     */
    var theme = THEME_MUSIC
        set(value) {
            val v = if (value in THEMES) value else THEME_MUSIC
            if (field == v) return
            field = v
            kick()
        }

    /** The drive so far, as Ambiance reads it from the car; null until it says. */
    var trip: Trip? = null
        set(value) {
            field = value
            val sp = value?.speedMs ?: Float.NaN
            if (!sp.isNaN()) {
                if (!speedKnown || reduceMotion) speedS.snap(sp) else speedS.target = sp
                speedKnown = true
            } else {
                speedKnown = false
            }
            kick()
        }
    /** The design behind it all ([AfterglowDesigns]): the owner's choice, followed as it changes. */
    private var design = AfterglowDesigns.chosen(ctx)
    private val onDesign = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == AfterglowDesigns.KEY) {
            design = AfterglowDesigns.chosen(ctx)
            kick()
        }
    }
    private var shade = 0f     // how much darker the design wants the song's colours (eased)
    private var edgeShare = 1f // and how much of the edge light it leaves

    /** On the phone: the room its buttons take above the transport bar while the song panels show, dp. */
    var controlsDp = 0f

    /** The song panels are up (a tap brings them, and on the phone the buttons with them). */
    val panels get() = info

    private val speedS = Spring(0f, response = 0.8f, eps = 0.01f) // m/s, eased between the car's readings
    private var speedKnown = false

    /** A drive, as the car screen measures it (car/TripMeter). Speeds in m/s. */
    class Trip(
        /** What the car's speedometer shows; NaN when the car has not said. */
        val speedMs: Float,
        val avgMs: Float,
        val topMs: Float,
        val distM: Float,
        /** Time on the move. */
        val driveMs: Long,
        /** When the trip began, wall clock. */
        val startedAt: Long,
        /** Miles, as the car shows them. */
        val imperial: Boolean,
        /** Why there is no speed yet, or "". */
        val note: String,
    ) {
        companion object {
            /** From car/TripMeter's bundle; null when it holds no trip. */
            @JvmStatic
            fun of(d: Bundle?): Trip? {
                if (d == null || !d.containsKey("trip.dist")) return null
                return Trip(
                    speedMs = d.getFloat("trip.speed", Float.NaN),
                    avgMs = d.getFloat("trip.avg", Float.NaN),
                    topMs = d.getFloat("trip.top", Float.NaN),
                    distM = d.getFloat("trip.dist", 0f),
                    driveMs = d.getLong("trip.drive", 0L),
                    startedAt = d.getLong("trip.start", 0L),
                    imperial = d.getBoolean("trip.imperial", false),
                    note = d.getString("trip.note").orEmpty(),
                )
            }
        }
    }

    /**
     * Someone touched the screen recently. After [IDLE_AFTER_MS] without a touch the
     * painter goes idle: the song panels leave and [onAwakeChanged] lets the screen
     * strip its controls, so only the lyrics and the colours remain.
     */
    var awake = true
        private set
    var onAwakeChanged: Runnable? = null
    private var lastTouch = 0L
    private var settleOnResume = false // opened to be watched: skip the controls' moment on opening

    private var reduceMotion = false
    private var lastPaint = 0L
    private var frameDt = 0L
    private var playClock = 0f // ms of playback seen: drives the drift, the colours and the light's turn
    private var beatKey = ""
    private var beatAt = 0L

    // Background: the blurred cover (wall), the frame's colour composite (bg)
    // and a coarser copy of it that glass shows through (frost).
    private var wall: Bitmap? = null
    private var wallKey = ""
    private var bg: Bitmap? = null
    private var frost: Bitmap? = null
    private val bgMatrix = Matrix()
    private val frostMatrix = Matrix()
    private val filterPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var shadeKey = ""
    private val shadePaint = Paint()

    private val fonts by lazy { Fonts.load(ctx) }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val start = SystemClock.uptimeMillis()
            pollMedia()
            checkIdle()
            drawFrame()
            // FRAME_MS is the whole frame, drawing included (a short rest always, for touches and the host)
            val spent = SystemClock.uptimeMillis() - start
            val rest = if (phone) max(1L, PHONE_FRAME_MS - spent) else max(MIN_REST_MS, FRAME_MS - spent)
            main.postDelayed(this, if (busy()) rest else IDLE_FRAME_MS)
        }
    }

    private fun busy(): Boolean =
        playing || !mode.settled || !capX.settled || !capY.settled || !capW.settled || !capA.settled ||
            horizon.moving || hum.moving || !speedS.settled

    /** Starts painting. Whoever owns the surface hands it over through the [SurfaceCallback] calls. */
    fun start() {
        NowPlaying.hold(ctx, this, true)
        AfterglowDesigns.prefs(ctx).registerOnSharedPreferenceChangeListener(onDesign)
        resume()
    }

    fun resume() {
        if (running) return
        running = true
        AfterglowConductor.painting(ctx, this, source, true)
        info = false // every time Afterglow opens, the lyrics have the whole screen
        mode.snap(0f)
        reduceMotion = try {
            Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) {
            false
        }
        if (settleOnResume) {
            settleOnResume = false
            lastTouch = SystemClock.elapsedRealtime() - IDLE_AFTER_MS // idle on the first frame
        } else {
            touch() // the controls show for a moment on opening, then leave
        }
        main.removeCallbacks(tick)
        main.post(tick)
    }

    /**
     * Opened to be watched (Ambiance's Show Afterglow): no controls, straight to the lyrics
     * over the music's colours and light, as if nobody had touched it for a while. A touch
     * still brings the controls back.
     */
    fun settle() {
        if (!running) {
            settleOnResume = true
            return
        }
        lastTouch = SystemClock.elapsedRealtime() - IDLE_AFTER_MS
        checkIdle()
    }

    /** A touch on the screen or a control: show the controls and restart the idle timer. */
    fun touch() {
        lastTouch = SystemClock.elapsedRealtime()
        if (!awake) {
            awake = true
            onAwakeChanged?.run()
        }
    }

    private fun checkIdle() {
        // The dashboard is Android Auto's own screen: it never idles there.
        if (!awake || dashboard || SystemClock.elapsedRealtime() - lastTouch < IDLE_AFTER_MS) return
        awake = false
        if (info) {
            info = false
            mode.target = 0f
            if (reduceMotion) mode.snap(0f)
        }
        onAwakeChanged?.run()
    }

    private fun kick() {
        if (!running) return
        main.removeCallbacks(tick)
        main.post(tick)
    }

    fun pause() {
        running = false
        main.removeCallbacks(tick)
        music.stop() // stops hearing the music
        AfterglowConductor.painting(ctx, this, source, false) // the lights follow the music without it
    }

    /** For good: a painter stopped is not started again. */
    fun stop() {
        over = true
        pause()
        NowPlaying.hold(ctx, this, false)
        AfterglowDesigns.prefs(ctx).unregisterOnSharedPreferenceChangeListener(onDesign)
        onAwakeChanged = null
        surface = null
        main.removeCallbacksAndMessages(null) // no lookup or touch after this
        io.shutdown()
        net.shutdown()
    }

    /** The word capsule on or off, from a control on the screen. */
    fun toggleCapsule() {
        capsuleOn = !capsuleOn
        touch()
    }

    // ---- SurfaceCallback --------------------------------------------------

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        surface = container.surface
        width = container.width
        height = container.height
        dpi = container.dpi.takeIf { it > 0 } ?: 160
        if (visible.isEmpty) visible = Rect(0, 0, width, height)
        drawFrame()
    }

    override fun onSurfaceDestroyed(container: SurfaceContainer) {
        if (surface === container.surface) surface = null
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        if (visibleArea != visible) Log.i(TAG, "visible area $visibleArea of ${width}x$height at $dpi dpi (stable $stable)")
        visible = Rect(visibleArea)
        // In the dashboard only part of the screen is ours, beside Android Auto's cards.
        val inDashboard = width > 0 && visibleArea.width() < width * 0.7f
        if (dashboard && !inDashboard) {
            // opened full screen from the dashboard: the lyrics get the whole screen
            info = false
            mode.snap(0f)
            expandedAt = SystemClock.elapsedRealtime()
            touch()
        }
        dashboard = inDashboard
        drawFrame()
    }

    override fun onStableAreaChanged(stableArea: Rect) {
        if (stableArea != stable) Log.i(TAG, "stable area $stableArea of ${width}x$height at $dpi dpi")
        stable = Rect(stableArea)
        drawFrame()
    }

    /**
     * A tap anywhere shrinks the lyrics and brings in the song panels, or gives
     * the screen back to the lyrics (car API 5+). Not in the dashboard, where the
     * tap opens Afterglow full screen. The spring is retargeted from where it
     * is, so a second tap mid-change reverses it smoothly.
     */
    override fun onClick(x: Float, y: Float) {
        main.post {
            if (dashboard || SystemClock.elapsedRealtime() - expandedAt < EXPAND_GRACE_MS) return@post
            touch()
            info = !info
            mode.target = if (info) 1f else 0f
            if (reduceMotion) mode.snap(mode.target)
            if (phone) onAwakeChanged?.run() // its buttons come and go with the panels
            kick()
        }
    }

    // A drag or flick on the screen also counts as a touch: it wakes the controls.
    override fun onScroll(distanceX: Float, distanceY: Float) {
        main.post { if (!dashboard) touch() }
    }

    override fun onFling(velocityX: Float, velocityY: Float) {
        main.post { if (!dashboard) touch() }
    }

    // ---- media + lyrics ---------------------------------------------------

    private fun pollMedia() {
        val t = NowPlaying.current()
        if (t == null) {
            title = ""
            artist = ""
            album = ""
            playing = false
            durMs = 0L
            lines = emptyList()
            trackKey = ""
            lookupDone = false
            statusLine = if (MusicListener.connected) "Nothing playing" else "Allow notification access"
            return
        }
        title = t.title
        artist = t.artist
        album = t.album
        playing = t.playing
        player = t.pkg
        posMs = t.posMs
        durMs = t.durMs
        posAt = SystemClock.elapsedRealtime()
        val artId = t.artId
        statusLine = if (playing) "" else "Paused"

        val key = listOf(title, artist, album).joinToString("\n")
        if (key != trackKey && title.isNotBlank()) {
            trackKey = key
            statusLine = "Looking up lyrics…"
            lines = emptyList()
            lookupDone = false
            lyricNote = ""
            coloured = false
            hum.setSong(title)
            amb.setPace(0.5f)
            lookupAt = posAt
            lookUp(key, t)
        }
        if (artId == 0 && !t.artPending && !coloured && title.isNotBlank()) {
            // no cover from the player: the song's own colours and mood
            coloured = true
            cover?.takeIf { !it.isRecycled }?.recycle()
            cover = null
            artIdSeen = 0
            val sp = AfterglowAmbience.songPalette(title, artist)
            vivid = amb.setPalette(sp, SongColours.vivid(null, sp.accent))
            horizon.recolor()
            lightsFollow(fromCover = false)
        }
        if (artId != 0 && artId != artIdSeen) {
            artIdSeen = artId
            coloured = true
            io.execute {
                val full = SongColours.decode(NowPlaying.cover(artId))
                val viv = SongColours.vivid(full, SongColours.accent(full))
                // a cover with no colour to read (all black, all white): the song's own
                val mood = full?.let { AfterglowAmbience.analyse(it) } ?: AfterglowAmbience.songPalette(t.title, t.artist)
                val thumb = full?.let { downscale(it, COVER_PX) }
                if (full != null && thumb !== full) full.recycle()
                main.post {
                    if (artIdSeen != artId) { // another song since
                        thumb?.recycle()
                        return@post
                    }
                    cover?.takeIf { it !== thumb && !it.isRecycled }?.recycle()
                    cover = thumb
                    vivid = amb.setPalette(mood, viv)
                    horizon.recolor()
                    lightsFollow(fromCover = full != null)
                }
            }
        }
    }

    /** The song's lyrics, tried again until the internet is there (a car loses it often) or the song is over. */
    private fun lookUp(key: String, t: Track) {
        net.execute {
            val result = LrclibClient.lookup(t.title, t.artist, t.album)
            main.post {
                if (over || trackKey != key) return@post
                lines = result.lines
                lookupDone = true
                lyricNote = when {
                    lines.isNotEmpty() -> ""
                    result.status == "ok" && result.instrumental -> "Instrumental"
                    result.status == "ok" -> "No timed lyrics for this song"
                    result.status == "error" -> "Waiting for the internet to get the lyrics"
                    else -> "No lyrics for this song"
                }
                amb.setPace(LyricTiming.songPace(lines))
                wordMs = LyricTiming.wordMs(lines)
                if (result.status == "error") {
                    main.postDelayed({ if (trackKey == key) lookUp(key, t) }, LrclibClient.RETRY_MS)
                }
            }
        }
    }

    /** Music Sync: the car's ambient lights take the song's colours as the screen does. */
    private fun lightsFollow(fromCover: Boolean) =
        AfterglowLights.palette(ctx, amb.palette, amb.mood, source, SongMemory.keyOf(title, artist), fromCover)

    private fun nowPos(): Long {
        if (!playing) return posMs
        val p = posMs + (SystemClock.elapsedRealtime() - posAt)
        return if (durMs > 0) min(p, durMs) else p
    }

    /** The line being sung, the word in it, and how far into that word we are. */
    private fun lyricNow(): LyricNow {
        val pos = nowPos() + LyricTiming.OFFSET_MS
        val li = if (lines.isEmpty()) -1 else LrclibClient.lineAt(lines, pos)
        if (li >= 0) {
            val words = LyricTiming.words(lines[li].text).ifEmpty { listOf("…") }
            val raw = LyricTiming.wordAt(lines, li, words.size, pos)
            val idx = raw.toInt().coerceIn(0, words.size - 1)
            return LyricNow(
                li, words, idx, (raw - idx).coerceIn(0f, 1f), true,
                prev = if (li > 0) lines[li - 1].text else "",
                next = if (li + 1 < lines.size) lines[li + 1].text else "",
            )
        }
        if (lines.isNotEmpty() || (playing && statusLine.isBlank())) {
            // before the first line
            return LyricNow(-1, listOf("…"), 0, 1f, true, "", lines.firstOrNull()?.text.orEmpty())
        }
        val words = LyricTiming.words(statusLine.ifBlank { NOTHING_YET })
        return LyricNow(-1, words, -1, 0f, false, "", "")
    }

    // ---- frame ------------------------------------------------------------

    private fun drawFrame() {
        val surf = surface ?: return
        if (!surf.isValid || width <= 0 || height <= 0) return
        // Software canvas on purpose in the car: when Android Auto swaps the surface (dashboard
        // ⇄ full screen) a hardware canvas aborts the whole process natively
        // ("drawRenderNode called on a context with no surface"); this one throws. The phone's
        // surface only goes when its screen says so, and has many more pixels to fill.
        val canvas = try {
            if (phone) surf.lockHardwareCanvas() else surf.lockCanvas(null)
        } catch (_: Exception) {
            return
        } ?: return
        try {
            val t0 = System.nanoTime()
            paint(canvas, width, height)
            notePerf((System.nanoTime() - t0) / 1e6)
        } catch (e: Exception) {
            Log.w(TAG, "paint failed", e)
        } finally {
            try {
                surf.unlockCanvasAndPost(canvas)
            } catch (_: Exception) {}
        }
    }

    /** Every half minute while it runs: how long a frame takes to paint, and what the music did. */
    private fun notePerf(ms: Double) {
        perfN++
        perfSum += ms
        perfMax = max(perfMax, ms)
        val now = SystemClock.elapsedRealtime()
        if (perfAt == 0L) perfAt = now
        if (now - perfAt < 30_000L) return
        Log.i(
            TAG, String.format(
                Locale.US,
                "%d frames, paint %.1f ms (max %.1f) at %dx%d [bg %.1f, particles %.1f, edge %.1f, lyrics/horizon %.1f, words %.1f]; " +
                    "horizon %.2f, words %.2f, %s; beats %d (heard %d)",
                perfN, perfSum / perfN, perfMax, width, height,
                perfPart[0] / perfN, perfPart[1] / perfN, perfPart[2] / perfN, perfPart[3] / perfN, perfPart[4] / perfN,
                horizon.fade, hum.fade,
                if (music.spectrum) "hearing the music's spectrum" else if (music.live) "hearing the music" else "the mood's tempo",
                music.beats, music.heardBeats,
            ),
        )
        perfAt = now
        perfN = 0
        perfSum = 0.0
        perfMax = 0.0
        perfPart.fill(0.0)
    }

    /** Adds the time since the last mark to part [i] of the frame (see [notePerf]). */
    private fun lap(i: Int) {
        val t = System.nanoTime()
        if (i >= 0) perfPart[i] += (t - perfMark) / 1e6
        perfMark = t
    }

    private fun paint(c: Canvas, w: Int, h: Int) {
        val dens = dpi / 160f
        fun dp(v: Float) = v * dens
        val now = SystemClock.elapsedRealtime()
        val area = if (visible.isEmpty) Rect(0, 0, w, h) else visible
        frameDt = if (lastPaint == 0L) 0L else (now - lastPaint).coerceIn(0L, 250L)
        lastPaint = now
        if (playing && !reduceMotion) playClock += frameDt

        val st = lyricNow()
        val dtFx = if (reduceMotion) 0L else frameDt
        // a song without timed lyrics: the sound horizon; a stretch nobody sings: Afterglow's own words.
        // Both move with the music (heard, or the mood's tempo), which lifts the edge light too.
        val showLyrics = theme == THEME_MUSIC || theme == THEME_MIX
        val horizonView = showLyrics && title.isNotBlank() && lines.isEmpty() && (lookupDone || now - lookupAt > LOOKUP_PATIENCE_MS)
        humming = showLyrics && !horizonView && LyricTiming.quiet(lines, st.line, nowPos() + LyricTiming.OFFSET_MS, durMs, wordMs, humming)
        // the speed and the trip have no words of their own: the ambience beats with the music throughout
        val wantMusic = playing && !reduceMotion && (horizonView || humming || !showLyrics)
        hum.want = wantMusic && showLyrics
        // the cabin's lights move with the beat itself, while words are sung too
        val lights = playing && AfterglowLights.linked()
        music.listen(now, wantMusic || lights, player, amb.mood) { s, at, heard ->
            if (heard && lights) AfterglowLights.heard(s, source)
            if (!wantMusic) return@listen
            beatAt = at
            amb.beat(s, at)
            horizon.kick(s, at)
            hum.beat(s, at, music)
        }
        music.levels(dtFx / 1000f, now / 1000f, playing)
        if (wantMusic && music.live) amb.easeEnergy(0.15f + 0.7f * music.mid, dtFx / 1000f)
        amb.centre(horizon.showing, horizon.hitX, horizon.y)
        val seen = if (horizonView) AfterglowDesigns.ALL else design // the sound horizon keeps the full mix
        amb.design = seen
        val ease = min(1f, frameDt / 1000f * 2.5f)
        shade += ((SHADE[seen] ?: 0f) - shade) * ease
        edgeShare += ((EDGE_SHARE[seen] ?: 1f) - edgeShare) * ease
        val lvl = 0.28f + max(0, st.wordIdx).toFloat() / max(st.words.size, 1) * 0.4f
        // the edge light lifts a little on every new word
        val beatNow = "$trackKey|${st.line}|${st.wordIdx}"
        if (beatNow != beatKey) {
            beatKey = beatNow
            if (playing && st.line >= 0) {
                beatAt = now
                // the ambience pulses with the singing, harder on a new line; a busy line runs it faster
                val firstOfLine = st.line != beatLine
                beatLine = st.line
                if (!reduceMotion) {
                    if (firstOfLine) amb.setEnergy(LyricTiming.energy(lines, st.line, st.words.size))
                    amb.beat(if (firstOfLine) 1f else 0.55f, now)
                }
            }
        }
        val beat = (1f - (now - beatAt) / BEAT_MS.toFloat()).coerceIn(0f, 1f).let { it * it }

        if (dashboard) mode.snap(0f) else mode.step(frameDt)
        if (reduceMotion) speedS.snap(speedS.target) else speedS.step(frameDt)
        val m = mode.value.coerceIn(0f, 1f)

        val edge = (if (playing) 0.5f + 0.22f * lvl + 0.2f * beat else 0.34f) * edgeShare
        lap(-1)
        drawBackground(c, w, h, dens, edge, now)
        lap(0)
        amb.draw(c, w, h, dtFx, now, playing, dens)
        lap(1)
        drawEdgeLine(c, w, h, dens, edge)
        lap(2)

        // ---- song panels, materialising (fade + a short slide) as the lyrics make room
        val pill = pillLayout(w, area, dens)
        val bar = if (durMs > 0L && title.isNotBlank()) {
            RectF(area.left + dp(20f), area.bottom - dp(54f), area.right - dp(20f), area.bottom - dp(14f))
        } else null
        if (m > 0.001f) {
            layer(c, w, h, m) {
                c.translate(0f, -(1f - m) * dp(16f))
                drawPill(c, pill, dens, now)
            }
            if (bar != null) layer(c, w, h, m) {
                c.translate(0f, (1f - m) * dp(16f))
                drawGlass(c, bar, bar.height() / 2f, dens, heavy = true)
                drawTransport(c, RectF(bar.left + dp(18f), bar.top, bar.right - dp(18f), bar.bottom), dens)
            }
        }

        // ---- the lyrics: the whole screen, or the space between the panels
        val fullTop = area.top + dp(12f)
        // the lyrics and the speed: the speed has a band of its own under the lyrics (the transport's, with the song panels)
        val speedBand = if (theme == THEME_MIX) dp(66f) * (1f - m) else 0f
        val fullBottom = area.bottom - dp(12f) - speedBand
        val infoTop = max(pill.rect.bottom, area.top.toFloat()) + dp(8f)
        val infoBottom = (bar?.top ?: area.bottom.toFloat()) - dp(10f + controlsDp)
        val box = RectF(
            area.left + dp(32f), fullTop + (infoTop - fullTop) * m,
            area.right - dp(32f), fullBottom + (infoBottom - fullBottom) * m,
        )
        val upright = h > w // a phone held upright: narrow, so the lyrics take more of the width
        val alone = if (seen == AfterglowDesigns.WORDS) 1.18f else 1f // the words alone: larger
        val big = (area.width() * (if (upright) 0.108f else 0.062f) * alone).coerceIn(dp(30f), dp(66f * alone))
        val small = (area.width() * if (upright) 0.082f else 0.046f).coerceIn(dp(26f), dp(52f))
        lap(-1)
        when (theme) {
            THEME_SPEED -> drawSpeedTheme(c, box, dens)
            THEME_TRIP -> drawTripTheme(c, box, dens)
            else -> {
                if (horizonView) horizonInGap = false
                if (horizonView || (horizon.fade > 0f && !horizonInGap)) drawHorizonView(c, box, area, dens, now, horizonView, dtFx)
                if (!horizonView) drawLyrics(c, box, area, st, dens, big + (small - big) * m, settling = !mode.settled, now, dtFx)
            }
        }
        if (theme == THEME_MIX && m < 0.999f) drawSpeedChip(c, area, dens, 1f - m)
        lap(3)
        hum.draw(c, dtFx, now, playing, music)
        lap(4)
    }

    // ---- themes: the speed and the trip ------------------------------------------

    private fun perHour(ms: Float, imperial: Boolean) = ms * if (imperial) 2.236936f else 3.6f
    private fun speedUnit(imperial: Boolean) = if (imperial) "mph" else "km/h"

    /** A distance as the car shows it: one decimal under a hundred. */
    private fun distParts(m: Float, imperial: Boolean): Pair<String, String> {
        val v = max(0f, if (imperial) m / 1609.344f else m / 1000f)
        val n = if (v < 100f) String.format(Locale.US, "%.1f", v) else v.roundToInt().toString()
        return n to (if (imperial) "mi" else "km")
    }

    /** Time on the move: minutes, then hours and minutes. */
    private fun driveParts(ms: Long): Pair<String, String> {
        val min = (ms / 60_000L).toInt().coerceAtLeast(0)
        return if (min < 60) "$min" to "min" else String.format(Locale.US, "%d:%02d", min / 60, min % 60) to "h"
    }

    /** The speed now, as a whole number in the car's unit, or a dash. */
    private fun speedNow(imperial: Boolean): String =
        if (speedKnown) perHour(max(0f, speedS.value), imperial).roundToInt().toString() else DASH

    private fun avgParts(t: Trip?): Pair<String, String> {
        val imp = t?.imperial == true
        val v = t?.avgMs ?: Float.NaN
        return (if (v.isNaN() || t == null || t.distM < 50f) DASH else perHour(v, imp).roundToInt().toString()) to speedUnit(imp)
    }

    private fun topParts(t: Trip?): Pair<String, String> {
        val imp = t?.imperial == true
        val v = t?.topMs ?: Float.NaN
        return (if (v.isNaN() || v <= 0f) DASH else perHour(v, imp).roundToInt().toString()) to speedUnit(imp)
    }

    private fun waitingNote(t: Trip?) = t?.note?.takeIf { it.isNotBlank() } ?: "Waiting for the car's speed"

    /** The song's colours round a dial, from its start angle (degrees) over [sweep] degrees. */
    private fun dialShader(cx: Float, cy: Float, start: Float, sweep: Float): Shader {
        val n = min(4, vivid.size).coerceAtLeast(1)
        val cols = IntArray(n + 1) { mix(vivid[min(it, n - 1)], Color.WHITE, 0.18f) }
        val pos = FloatArray(n + 1) { it / n.toFloat() * (sweep / 360f) }
        return SweepGradient(cx, cy, cols, pos).apply { setLocalMatrix(Matrix().apply { setRotate(start, cx, cy) }) }
    }

    /**
     * A value with its unit after it, small, centred on [cx] with its label above: one figure
     * of the speed's row or the trip's grid. [size] is the figure's.
     */
    private fun drawFigure(c: Canvas, cx: Float, top: Float, size: Float, label: String, value: String, unit: String, maxW: Float, dens: Float) {
        val lp = text(fonts.text600, (size * 0.3f).coerceIn(11f * dens, 15f * dens), 0.1f, 0x99FFFFFF.toInt())
        val vp = text(fonts.display800, size, -0.01f, Color.WHITE).apply { fontFeatureSettings = "tnum" }
        val up = text(fonts.text600, size * 0.38f, 0.02f, 0xBFFFFFFF.toInt())
        val lab = ellipsize(label.uppercase(Locale.getDefault()), lp, maxW)
        val labelH = lp.textSize * 1.5f
        c.drawText(lab, cx - lp.measureText(lab) / 2f, baseline(lp, top, labelH), lp)
        var vw = vp.measureText(value)
        val gap = size * 0.14f
        var uw = if (unit.isEmpty()) 0f else up.measureText(unit) + gap
        if (vw + uw > maxW && vw + uw > 0f) { // a long one: smaller, never cut
            val k = maxW / (vw + uw)
            vp.textSize *= k
            up.textSize *= k
            vw = vp.measureText(value)
            uw = if (unit.isEmpty()) 0f else up.measureText(unit) + gap * k
        }
        val x = cx - (vw + uw) / 2f
        val base = baseline(vp, top + labelH, vp.textSize * 1.1f)
        c.drawText(value, x, base, vp)
        if (unit.isNotEmpty()) c.drawText(unit, x + vw + (uw - up.measureText(unit)), base, up)
    }

    /**
     * The speed: a dial in the song's colours, three quarters round, filling with the speed the
     * car shows (eased between its readings, never jumping), the top speed marked on it, the
     * figure large in the middle; the average, the distance and the time on the move under it.
     */
    private fun drawSpeedTheme(c: Canvas, box: RectF, dens: Float) {
        fun dp(v: Float) = v * dens
        if (box.width() <= dp(40f) || box.height() <= dp(80f)) return
        val t = trip
        val imp = t?.imperial == true
        val rowH = (box.height() * 0.22f).coerceIn(dp(58f), dp(92f))
        val dialH = box.height() - rowH - dp(10f)
        // three quarters of a circle stand 1 + sin 45° radii tall
        val r = min(box.width() * 0.42f, dialH / 1.72f)
        if (r < dp(30f)) return
        val cx = box.centerX()
        val cy = box.top + (dialH - r * 1.707f) / 2f + r
        val stroke = (r * 0.08f).coerceIn(dp(6f), dp(16f))
        val arc = RectF(cx - r, cy - r, cx + r, cy + r)
        val aa = Paint.ANTI_ALIAS_FLAG
        c.drawArc(arc, 135f, 270f, false, Paint(aa).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            color = Color.argb(48, 255, 255, 255)
        })
        val full = if (imp) DIAL_MPH else DIAL_KMH
        if (speedKnown) {
            val frac = (perHour(max(0f, speedS.value), imp) / full).coerceIn(0f, 1f)
            if (frac > 0.001f) c.drawArc(arc, 135f, 270f * frac, false, Paint(aa).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                shader = dialShader(cx, cy, 135f, 270f)
            })
        }
        val top = t?.topMs ?: 0f
        if (top > 0.5f) { // the top speed so far, a bright notch on the dial
            val a = Math.toRadians((135.0 + 270.0 * (perHour(top, imp) / full).coerceIn(0f, 1f)))
            c.drawCircle(cx + r * cos(a).toFloat(), cy + r * sin(a).toFloat(), stroke * 0.3f, Paint(aa).apply { color = Color.argb(230, 255, 255, 255) })
        }
        val num = speedNow(imp)
        val np = text(fonts.display800, r * 0.66f, -0.03f, Color.WHITE).apply {
            fontFeatureSettings = "tnum"
            setShadowLayer(r * 0.12f, 0f, 0f, withAlpha(vivid[0], 120))
        }
        val numBase = cy + np.textSize * 0.36f - r * 0.06f
        c.drawText(num, cx - np.measureText(num) / 2f, numBase, np)
        val up = text(fonts.text600, (r * 0.11f).coerceIn(dp(12f), dp(20f)), 0.14f, 0xB3FFFFFF.toInt())
        val unit = speedUnit(imp).uppercase(Locale.getDefault())
        c.drawText(unit, cx - up.measureText(unit) / 2f, numBase + up.textSize * 1.9f, up)
        if (!speedKnown) {
            val wp = text(fonts.text500, (r * 0.085f).coerceIn(dp(11f), dp(15f)), 0.01f, 0x99FFFFFF.toInt())
            val w = ellipsize(waitingNote(t), wp, r * 1.5f)
            c.drawText(w, cx - wp.measureText(w) / 2f, cy + r * 0.62f, wp)
        }
        // the row: average, distance, time on the move
        val rowTop = box.bottom - rowH
        val cell = box.width() / 3f
        val size = min(rowH * 0.46f, cell * 0.24f)
        val cells = listOf(
            Triple("Average", avgParts(t).first, avgParts(t).second),
            Triple("Distance", if (t == null) DASH else distParts(t.distM, imp).first, distParts(t?.distM ?: 0f, imp).second),
            Triple("Driving", if (t == null) DASH else driveParts(t.driveMs).first, driveParts(t?.driveMs ?: 0L).second),
        )
        for ((i, f) in cells.withIndex()) {
            drawFigure(c, box.left + cell * (i + 0.5f), rowTop, size, f.first, f.second, f.third, cell - dp(12f), dens)
        }
    }

    /**
     * The trip: how far, how long on the move, the average and the top speed, large in a grid
     * of four, under when it began; the speed now along the bottom.
     */
    private fun drawTripTheme(c: Canvas, box: RectF, dens: Float) {
        fun dp(v: Float) = v * dens
        if (box.width() <= dp(60f) || box.height() <= dp(90f)) return
        val t = trip
        val imp = t?.imperial == true
        val hp = text(fonts.text600, dp(14f), 0.12f, 0xB3FFFFFF.toInt())
        val started = t?.startedAt?.takeIf { it > 0L }?.let { DateFormat.getTimeFormat(ctx).format(Date(it)) }
        val head = ellipsize(if (started != null) "TRIP  ·  SINCE ${started.uppercase(Locale.getDefault())}" else "TRIP", hp, box.width())
        val headH = dp(30f)
        c.drawText(head, box.centerX() - hp.measureText(head) / 2f, baseline(hp, box.top, headH), hp)
        val fp = text(fonts.text600, dp(16f), 0.02f, 0xD9FFFFFF.toInt()).apply { fontFeatureSettings = "tnum" }
        val foot = if (speedKnown) "${speedNow(imp)} ${speedUnit(imp)} now" else waitingNote(t)
        val footH = dp(34f)
        val f = ellipsize(foot, fp, box.width())
        c.drawText(f, box.centerX() - fp.measureText(f) / 2f, baseline(fp, box.bottom - footH, footH), fp)

        val grid = RectF(box.left, box.top + headH + dp(6f), box.right, box.bottom - footH - dp(6f))
        if (grid.height() < dp(60f)) return
        val cw = grid.width() / 2f
        val ch = grid.height() / 2f
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(40, 255, 255, 255); strokeWidth = max(1f, dens) }
        c.drawLine(grid.centerX(), grid.top + ch * 0.18f, grid.centerX(), grid.bottom - ch * 0.18f, line)
        c.drawLine(grid.left + cw * 0.12f, grid.centerY(), grid.right - cw * 0.12f, grid.centerY(), line)
        val size = min(ch * 0.42f, cw * 0.3f)
        val d = distParts(t?.distM ?: 0f, imp)
        val dr = driveParts(t?.driveMs ?: 0L)
        val av = avgParts(t)
        val tp = topParts(t)
        val cells = listOf(
            Triple("Distance", if (t == null) DASH else d.first, d.second),
            Triple("Driving", if (t == null) DASH else dr.first, dr.second),
            Triple("Average", av.first, av.second),
            Triple("Top speed", tp.first, tp.second),
        )
        val groupH = (size * 0.3f).coerceIn(dp(11f), dp(15f)) * 1.5f + size * 1.1f // drawFigure's label and figure
        for ((i, cell) in cells.withIndex()) {
            val col = i % 2
            val row = i / 2
            val cx = grid.left + cw * (col + 0.5f)
            val top = grid.top + ch * row + (ch - groupH) / 2f
            drawFigure(c, cx, top, size, cell.first, cell.second, cell.third, cw - dp(20f), dens)
        }
    }

    /** The lyrics and the speed: the speed now and the trip's average in a glass capsule under the lyrics. */
    private fun drawSpeedChip(c: Canvas, area: Rect, dens: Float, alpha: Float) {
        fun dp(v: Float) = v * dens
        val t = trip
        val imp = t?.imperial == true
        val h = dp(48f)
        val np = text(fonts.display800, dp(28f), -0.01f, Color.WHITE).apply { fontFeatureSettings = "tnum" }
        val up = text(fonts.text600, dp(13f), 0.1f, 0xB3FFFFFF.toInt())
        val num = speedNow(imp)
        val unit = speedUnit(imp).uppercase(Locale.getDefault())
        val av = avgParts(t)
        val extra = if (speedKnown && av.first != DASH) "AVG ${av.first}" else if (!speedKnown) waitingNote(t) else ""
        val ep = text(fonts.text600, dp(13f), 0.06f, 0x99FFFFFF.toInt())
        val pad = dp(20f)
        val gap = dp(8f)
        val sep = if (extra.isNotEmpty()) dp(25f) else 0f
        var extraT = extra
        val maxW = area.width() - dp(40f)
        val fixed = pad * 2 + np.measureText(num) + gap + up.measureText(unit) + sep
        if (extraT.isNotEmpty()) extraT = ellipsize(extraT, ep, max(0f, maxW - fixed))
        val w = fixed + (if (extraT.isNotEmpty()) ep.measureText(extraT) else 0f)
        val rect = RectF(area.centerX() - w / 2f, area.bottom - dp(14f) - h, area.centerX() + w / 2f, area.bottom - dp(14f))
        drawGlass(c, rect, h / 2f, dens, heavy = true, alpha = alpha)
        val a = (alpha * 255).roundToInt().coerceIn(0, 255)
        np.alpha = a
        up.alpha = (0xB3 * alpha).roundToInt()
        ep.alpha = (0x99 * alpha).roundToInt()
        val base = baseline(np, rect.top, h)
        var x = rect.left + pad
        c.drawText(num, x, base, np)
        x += np.measureText(num) + gap
        c.drawText(unit, x, base, up)
        x += up.measureText(unit)
        if (extraT.isNotEmpty()) {
            val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb((90 * alpha).roundToInt(), 255, 255, 255) }
            c.drawCircle(x + sep / 2f, rect.centerY(), dp(2f), dot)
            c.drawText(extraT, x + sep, base, ep)
        }
    }

    /**
     * No timed lyrics: the sound horizon across the screen ([area]), Afterglow's own words under it
     * and a small note of why (or "Paused"), together in the middle of [box]. [show] false lets it
     * fade away (the next song has lyrics).
     */
    private fun drawHorizonView(c: Canvas, box: RectF, area: Rect, dens: Float, now: Long, show: Boolean, dtFx: Long) {
        fun dp(v: Float) = v * dens
        if (box.width() <= 0f || box.height() <= 0f) return
        val humSize = (box.width() * 0.05f).coerceIn(dp(20f), dp(38f))
        val note = if (!playing) "Paused" else lyricNote
        val noteH = if (note.isNotBlank()) dp(24f) else 0f
        val humH = humSize * 1.18f * hum.rows + humSize * 0.5f
        // the spikes rise up to about 0.6 of the scale above the horizon, the ridges run half of it below
        val d = min(box.width() * 0.62f, (box.height() - humH - noteH) / 1.12f).coerceAtLeast(dp(40f))
        val groupH = d * 1.12f + humH + noteH
        val top = box.centerY() - groupH / 2f
        val prog = if (durMs > 0L) (nowPos().toFloat() / durMs).coerceIn(0f, 1f) else 0f
        horizon.draw(c, dtFx, now, show, playing, area.left.toFloat(), area.right.toFloat(), top + d * 0.6f, d, prog, music, dens)
        if (!show) return
        hum.place(box.centerX(), top + d * 1.12f + humH / 2f, humSize, box.width() * 0.92f)
        if (note.isNotBlank() && horizon.fade > 0.01f) {
            val p = text(fonts.text600, dp(13f), 0.02f, PREV)
            p.alpha = (Color.alpha(PREV) * min(1f, horizon.fade)).roundToInt()
            val t = ellipsize(note, p, box.width())
            c.drawText(t, box.centerX() - p.measureText(t) / 2f, baseline(p, top + d * 1.12f + humH, noteH), p)
        }
    }

    private inline fun layer(c: Canvas, w: Int, h: Int, alpha: Float, draw: () -> Unit) {
        val save = if (alpha < 0.999f) {
            c.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (alpha * 255).roundToInt().coerceIn(0, 255))
        } else c.save()
        draw()
        c.restoreToCount(save)
    }

    // ---- background ---------------------------------------------------------

    /**
     * Composed small and scaled up, since every part of it is soft: the cover,
     * blurred and drifting, with pools of the song's colours wandering over it
     * (screen-blended, so they light it rather than paint over it). Then a
     * light scrim, darker behind the lyrics, so white text always reads, and
     * the edge light's soft glow ([edge] is its strength). The scrim and the
     * glow are soft too, so they are drawn small with the rest: each was a
     * full-screen pass of its own on the car's software canvas.
     */
    private fun drawBackground(c: Canvas, w: Int, h: Int, dens: Float, edge: Float, now: Long) {
        val cov = cover?.takeIf { !it.isRecycled }
        val key = if (cov == null) "none" else "${System.identityHashCode(cov)}:$w×$h"
        if (key != wallKey) {
            wallKey = key
            wall?.recycle()
            wall = cov?.let { buildWall(it, w, h) }
        }

        val bw = BG_PX
        val bh = max(8, (BG_PX * h / w.toFloat()).roundToInt())
        var b = bg
        if (b == null || b.width != bw || b.height != bh) {
            b?.recycle()
            b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            bg = b
        }
        val cv = Canvas(b)
        cv.drawColor(amb.backdrop)
        val t = playClock / 1000f
        val wb = wall
        if (wb != null) {
            val zoom = 1.12f + 0.04f * sin(t * TAU / 47f)
            val s = max(bw / wb.width.toFloat(), bh / wb.height.toFloat()) * zoom
            val wm = Matrix()
            wm.setScale(s, s)
            wm.postTranslate(
                (bw - wb.width * s) / 2f + bw * 0.03f * sin(t * TAU / 61f),
                (bh - wb.height * s) / 2f + bh * 0.03f * cos(t * TAU / 53f),
            )
            cv.drawBitmap(wb, wm, filterPaint)
        }
        val pool = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
        val reach = max(bw, bh).toFloat()
        for (i in 0 until min(4, vivid.size)) {
            val col = vivid[i]
            val px = bw * (0.5f + 0.42f * sin(t * TAU / POOL_PERIOD[i] + i * 1.9f))
            val py = bh * (0.5f + 0.42f * cos(t * TAU / (POOL_PERIOD[i] * 1.3f) + i * 2.6f))
            val r = reach * (0.5f + 0.08f * sin(t * TAU / 23f + i))
            pool.shader = RadialGradient(
                px, py, r,
                intArrayOf(withAlpha(col, POOL_ALPHA), withAlpha(col, POOL_ALPHA * 2 / 5), withAlpha(col, 0)),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            cv.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), pool)
        }
        amb.drawGlow(cv, bw, bh) // the beat, soft, from the middle
        horizon.drawBackGlow(cv, bw / w.toFloat(), bh / h.toFloat(), music.bass, music.kick) // the light along the horizon

        // glass shows a coarser copy (taken before the scrim): shrunk again, it reads as frosted when scaled up
        val fw = FROST_PX
        val fh = max(4, (FROST_PX * h / w.toFloat()).roundToInt())
        var f = frost
        if (f == null || f.width != fw || f.height != fh) {
            f?.recycle()
            f = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
            frost = f
        }
        Canvas(f).apply {
            drawBitmap(b, null, Rect(0, 0, fw, fh), filterPaint)
            // glass over a dark design is dark too, or its white text is lost on a bright cover
            if (shade > 0.01f) drawColor(Color.argb((255 * shade * 0.85f).roundToInt(), 0, 0, 0))
        }
        frostMatrix.setScale(w / fw.toFloat(), h / fh.toFloat())

        // scrim: light overall, deeper in a soft band behind the lyrics
        val sk = "$bw×$bh"
        if (sk != shadeKey) {
            shadeKey = sk
            val cx = bw / 2f
            val cy = bh / 2f
            val rx = bw * 0.62f
            shadePaint.shader = RadialGradient(
                cx, cy, rx,
                intArrayOf(Color.argb(120, 0, 0, 0), Color.argb(70, 0, 0, 0), Color.argb(40, 0, 0, 0)),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            ).apply { setLocalMatrix(Matrix().apply { setScale(1f, (bh * 0.75f) / rx, cx, cy) }) }
        }
        cv.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), shadePaint)
        if (shade > 0.01f) cv.drawColor(Color.argb((255 * shade).roundToInt(), 0, 0, 0)) // a darker sky for the design
        amb.drawSoft(cv, bw, bh, now)
        drawEdgeGlow(cv, bw, bh, dens * bw / w.toFloat(), edge)

        bgMatrix.setScale(w / bw.toFloat(), h / bh.toFloat())
        c.drawBitmap(b, bgMatrix, filterPaint)
    }

    /** The cover cropped to the screen's shape, shrunk, saturated a little and blurred. */
    private fun buildWall(cov: Bitmap, w: Int, h: Int): Bitmap? = try {
        val bw = WALL_PX
        val bh = max(8, (WALL_PX * h / w.toFloat()).roundToInt())
        val s = max(bw / cov.width.toFloat(), bh / cov.height.toFloat())
        val m = Matrix().apply {
            setScale(s, s)
            postTranslate((bw - cov.width * s) / 2f, (bh - cov.height * s) / 2f)
        }
        val out = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(cov, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.5f) })
        })
        boxBlur(out, WALL_BLUR)
        out
    } catch (e: Exception) {
        Log.w(TAG, "wallpaper failed", e)
        null
    }

    // ---- edge light -------------------------------------------------------

    /**
     * A light around the screen running through the song's colours: a fine bright line
     * ([drawEdgeLine], full size), glowing inward ([drawEdgeGlow], drawn into the small background,
     * since it is soft). [dens] is the density at the size drawn.
     */
    private fun edgePaint(w: Int, h: Int): Paint {
        val cx = w / 2f
        val cy = h / 2f
        val cols = IntArray(vivid.size + 1) { mix(vivid[it % vivid.size], Color.WHITE, 0.12f) }
        val sweep = SweepGradient(cx, cy, cols, null)
        sweep.setLocalMatrix(Matrix().apply { setRotate((playClock / 1000f * LIGHT_DEG_PER_S) % 360f, cx, cy) })
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            shader = sweep
        }
    }

    private fun drawEdgeGlow(c: Canvas, w: Int, h: Int, dens: Float, strength: Float) {
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val r = 18f * dens
        val depth = 20f * dens
        val p = edgePaint(w, h)
        // Each stroke straddles the screen edge, so only its inner half shows;
        // stacked from wide to narrow they fade off smoothly into the screen.
        for (i in 0 until GLOW_STEPS) {
            val f = i / (GLOW_STEPS - 1f)
            p.strokeWidth = 2f * depth * (1f - 0.85f * f)
            p.alpha = (255 * strength * 0.16f).roundToInt().coerceIn(0, 255)
            c.drawRoundRect(rect, r, r, p)
        }
    }

    private fun drawEdgeLine(c: Canvas, w: Int, h: Int, dens: Float, strength: Float) {
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val r = 18f * dens
        val p = edgePaint(w, h)
        p.strokeWidth = 3f * dens // the light itself
        p.alpha = (255 * min(1f, strength * 1.4f)).roundToInt().coerceIn(0, 255)
        c.drawRoundRect(rect, r, r, p)
    }

    // ---- glass --------------------------------------------------------------

    /**
     * Frosted glass: a soft shadow, the background behind the panel in its
     * coarser (frosted) copy, a tint, a sheen over the upper half and a
     * hairline edge brightest on top, where light catches the material.
     * [heavy] panels are darker with a deeper shadow; light ones (the word
     * capsule) are brighter and tinted with the song's first colour.
     */
    private fun drawGlass(c: Canvas, rect: RectF, radius: Float, dens: Float, heavy: Boolean, alpha: Float = 1f) {
        val a = alpha.coerceIn(0f, 1f)
        if (a <= 0.01f || rect.width() <= 0f || rect.height() <= 0f) return
        fun al(x: Int) = (x * a).roundToInt().coerceIn(0, 255)
        val aa = Paint.ANTI_ALIAS_FLAG

        c.drawRoundRect(rect, radius, radius, Paint(aa).apply {
            color = Color.argb(al(if (heavy) 255 else 30), 12, 10, 16)
            setShadowLayer(
                (if (heavy) 22f else 10f) * dens, 0f, (if (heavy) 10f else 3f) * dens,
                Color.argb(al(if (heavy) 100 else 50), 0, 0, 0),
            )
        })
        val fb = frost
        c.drawRoundRect(rect, radius, radius, Paint(aa or Paint.FILTER_BITMAP_FLAG).apply {
            if (fb != null && !fb.isRecycled) {
                shader = BitmapShader(fb, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(frostMatrix) }
                this.alpha = al(if (heavy) 255 else 140)
            } else {
                color = Color.argb(al(if (heavy) 255 else 120), 34, 28, 40)
            }
        })
        c.drawRoundRect(rect, radius, radius, Paint(aa).apply {
            color = if (heavy) Color.argb(al(70), 8, 6, 12) else Color.argb(al(40), 255, 255, 255)
        })
        if (!heavy) {
            c.drawRoundRect(rect, radius, radius, Paint(aa).apply { color = withAlpha(vivid[0], al(70)) })
        }
        c.drawRoundRect(rect, radius, radius, Paint(aa).apply {
            shader = LinearGradient(
                0f, rect.top, 0f, rect.top + rect.height() * 0.55f,
                Color.argb(al(if (heavy) 26 else 50), 255, 255, 255), Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        })
        val i = dens * 0.5f
        c.drawRoundRect(
            RectF(rect.left + i, rect.top + i, rect.right - i, rect.bottom - i), radius - i, radius - i,
            Paint(aa).apply {
                style = Paint.Style.STROKE
                strokeWidth = dens
                shader = LinearGradient(
                    0f, rect.top, 0f, rect.bottom,
                    Color.argb(al(if (heavy) 120 else 160), 255, 255, 255), Color.argb(al(20), 255, 255, 255),
                    Shader.TileMode.CLAMP,
                )
            },
        )
    }

    private fun drawCover(c: Canvas, rect: RectF) {
        val radius = rect.width() * 0.22f
        val aa = Paint.ANTI_ALIAS_FLAG
        c.drawRoundRect(rect, radius, radius, Paint(aa).apply {
            color = 0xFF1A0A10.toInt()
            setShadowLayer(rect.width() * 0.16f, 0f, rect.width() * 0.07f, Color.argb(120, 0, 0, 0))
        })
        val cov = cover
        c.drawRoundRect(rect, radius, radius, Paint(aa or Paint.FILTER_BITMAP_FLAG).apply {
            if (cov != null && !cov.isRecycled) {
                val s = max(rect.width() / cov.width, rect.height() / cov.height)
                shader = BitmapShader(cov, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    setLocalMatrix(Matrix().apply {
                        setScale(s, s)
                        postTranslate(rect.centerX() - cov.width * s / 2f, rect.centerY() - cov.height * s / 2f)
                    })
                }
            } else {
                shader = LinearGradient(
                    rect.left, rect.top, rect.right, rect.bottom,
                    vivid[0], vivid[min(1, vivid.size - 1)],
                    Shader.TileMode.CLAMP,
                )
            }
        })
        c.drawRoundRect(rect, radius, radius, Paint(aa).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, rect.width() / 60f)
            color = Color.argb(40, 255, 255, 255)
        })
    }

    // ---- song panels ----------------------------------------------------------

    private class Pill(val rect: RectF, val cover: RectF, val textX: Float, val textW: Float, val title: String, val sub: String)

    /**
     * The song capsule's place, top-left. The visible area starts below the
     * action strip's band, but the strip only holds the top-end corner, so the
     * capsule keeps the top-left spot and stops short of the strip.
     */
    private fun pillLayout(w: Int, area: Rect, dens: Float): Pill {
        fun dp(v: Float) = v * dens
        val stripReserve = when {
            phone -> dp(76f) // the close button
            area.top > 0 -> max(area.top.toFloat(), dp(96f)) + dp(12f)
            else -> dp(20f)
        }
        val h = dp(56f)
        val top = if (phone) area.top + dp(12f) else dp(18f) // the phone's camera is up there
        val left = area.left + dp(20f)
        val inset = dp(7f)
        val side = h - inset * 2f
        val titleText = title.ifBlank { "Afterglow" }
        val subText = subtitle()
        val textX = left + inset + side + dp(12f)
        val barsW = dp(14f)
        val maxRight = min(area.right - dp(20f), w - stripReserve)
        val textW = min(
            max(titlePaint(dens).measureText(titleText), subPaint(dens).measureText(subText)),
            maxRight - textX - barsW - dp(30f),
        ).coerceAtLeast(dp(40f))
        return Pill(
            RectF(left, top, textX + textW + dp(14f) + barsW + dp(18f), top + h),
            RectF(left + inset, top + inset, left + inset + side, top + inset + side),
            textX, textW, titleText, subText,
        )
    }

    private fun titlePaint(dens: Float) = text(fonts.display700, 15.5f * dens, -0.012f, FG)
    private fun subPaint(dens: Float) = text(fonts.text500, 12f * dens, 0.012f, SOFT)

    private fun drawPill(c: Canvas, p: Pill, dens: Float, now: Long) {
        fun dp(v: Float) = v * dens
        drawGlass(c, p.rect, p.rect.height() / 2f, dens, heavy = true)
        drawCover(c, p.cover)
        val tp = titlePaint(dens)
        val sp = subPaint(dens)
        val titleH = tp.textSize * 1.25f
        val subH = sp.textSize * 1.3f
        val blockTop = p.rect.centerY() - (titleH + dp(1f) + subH) / 2f
        c.drawText(ellipsize(p.title, tp, p.textW), p.textX, baseline(tp, blockTop, titleH), tp)
        c.drawText(ellipsize(p.sub, sp, p.textW), p.textX, baseline(sp, blockTop + titleH + dp(1f), subH), sp)
        val barsW = dp(14f)
        drawBars(c, p.rect.right - dp(18f) - barsW, p.rect.centerY(), barsW, now)
    }

    private fun subtitle(): String =
        if (title.isBlank()) statusLine.ifBlank { NOTHING_YET }
        else listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")

    /** Elapsed, a thin track filled in the song's colours, and the time left ("-1:16"). */
    private fun drawTransport(c: Canvas, r: RectF, dens: Float) {
        val pos = nowPos()
        val timePaint = text(fonts.text600, 11.5f * dens, 0.02f, Color.argb(205, 255, 255, 255))
        timePaint.fontFeatureSettings = "tnum"
        val a = clockText(pos)
        val b = "-" + clockText(max(0L, durMs - pos))
        val rowH = timePaint.textSize * 1.3f
        val ty = baseline(timePaint, r.centerY() - rowH / 2f, rowH)
        c.drawText(a, r.left, ty, timePaint)
        val bw = timePaint.measureText(b)
        c.drawText(b, r.right - bw, ty, timePaint)
        val gap = 12f * dens
        val l = r.left + timePaint.measureText(a) + gap
        val rr = r.right - bw - gap
        if (rr - l < 8f * dens) return
        val th = 4f * dens
        val track = RectF(l, r.centerY() - th / 2f, rr, r.centerY() + th / 2f)
        c.drawRoundRect(track, th / 2f, th / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) })
        val frac = if (durMs > 0) (pos / durMs.toFloat()).coerceIn(0f, 1f) else 0f
        if (frac > 0f) {
            c.drawRoundRect(
                RectF(l, track.top, max(l + th, l + (rr - l) * frac), track.bottom), th / 2f, th / 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = lineGradient(l, rr, 0.35f) },
            )
        }
    }

    /** Three rounded level bars in the song's colours, moving while music plays. */
    private fun drawBars(c: Canvas, x: Float, cy: Float, width: Float, now: Long) {
        val bw = width * 0.24f
        val gap = (width - bw * 3f) / 2f
        val maxH = width * 0.95f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        var bx = x
        for (i in 0 until 3) {
            val k = if (playing && !reduceMotion) 0.3f + 0.7f * abs(sin(now / 1000f * BAR_SPEED[i] + i * 1.7f))
            else 0.35f + 0.2f * i
            val hh = maxH * k
            p.color = mix(vivid[i % vivid.size], Color.WHITE, 0.25f)
            c.drawRoundRect(RectF(bx, cy + maxH / 2f - hh, bx + bw, cy + maxH / 2f), bw / 2f, bw / 2f, p)
            bx += bw + gap
        }
    }

    // ---- lyrics -------------------------------------------------------------

    /** Left-to-right gradient through the song's colours, lifted toward white by [lift] so text stays bright. */
    private fun lineGradient(x0: Float, x1: Float, lift: Float): Shader {
        val cols = IntArray(max(2, vivid.size)) { mix(vivid[it % vivid.size], Color.WHITE, lift) }
        return LinearGradient(x0, 0f, max(x0 + 1f, x1), 0f, cols, null, Shader.TileMode.CLAMP)
    }

    /**
     * The line before (dim, small), the line being sung (large) and the next
     * line, centred together in [box]. The big line shrinks until all three fit.
     */
    private fun drawLyrics(
        c: Canvas, box: RectF, area: Rect, st: LyricNow, dens: Float, startSize: Float, settling: Boolean, now: Long, dtFx: Long,
    ) {
        if (box.height() <= 0f || st.words.isEmpty()) return
        fun dp(v: Float) = v * dens
        val k = startSize / dp(48f)
        val prevPaint = text(fonts.text600, (dp(15f) * k).coerceIn(dp(13f), dp(19f)), 0.005f, PREV)
        val nextPaint = text(fonts.text600, (dp(18f) * k).coerceIn(dp(15f), dp(22f)), -0.005f, NEXT)
        for (p in arrayOf(prevPaint, nextPaint)) p.setShadowLayer(dp(8f), 0f, dp(1f), Color.argb(110, 0, 0, 0))
        val prevGap = dp(12f)
        val nextGap = dp(14f)
        val prevH = if (st.prev.isNotBlank()) prevPaint.textSize * 1.35f + prevGap else 0f
        val nextH = if (st.next.isNotBlank()) nextPaint.textSize * 1.35f + nextGap else 0f

        var size = startSize
        var layout = layoutLine(st.words, size, box.width())
        while (layout.height + prevH + nextH > box.height() && size > dp(20f)) {
            size *= 0.92f
            layout = layoutLine(st.words, size, box.width())
        }
        // nobody singing: Afterglow's own words take the line's place (and the room they need)
        val humOn = hum.want || hum.fade > 0f
        val humSize = min(size * 0.9f, dp(56f))
        val slotH = if (humOn) max(layout.height, humSize * 1.18f * hum.rows) else layout.height
        val groupTop = box.centerY() - (prevH + slotH + nextH) / 2f
        val lineTop = groupTop + prevH
        if (humOn) hum.place(box.centerX(), lineTop + slotH / 2f, humSize, box.width() * 0.92f)
        // a stretch nobody sings: the sound horizon rises just under the words, softer than in a
        // song with no lyrics, and sinks away when the singing comes back (as on the phone);
        // drawn first, so the lines' text stays on top of its light
        val gapShow = humming && playing && !reduceMotion
        if (gapShow || (horizonInGap && horizon.fade > 0f)) {
            horizonInGap = true
            // under the next line (the car shows it), so its spikes don't run through its words
            val under = if (nextH > 0f) lineTop + slotH + nextH + dp(8f) else lineTop + slotH / 2f + humSize * 1.5f
            val hy = min(area.bottom * 0.86f, under)
            val d = min(max(area.width(), area.height()) * 0.32f, (area.bottom - hy) / 0.56f).coerceAtLeast(dp(24f))
            val prog = if (durMs > 0L) (nowPos().toFloat() / durMs).coerceIn(0f, 1f) else 0f
            horizon.draw(c, dtFx, now, gapShow, playing, area.left.toFloat(), area.right.toFloat(), hy, d, prog, music, dens, GAP_FADE)
            if (horizon.fade <= 0f) horizonInGap = false
        }
        if (prevH > 0f) {
            val t = ellipsize(st.prev, prevPaint, box.width())
            c.drawText(t, box.centerX() - prevPaint.measureText(t) / 2f, baseline(prevPaint, groupTop, prevH - prevGap), prevPaint)
        }
        val lineAlpha = if (humOn) 1f - hum.fade else 1f
        if (lineAlpha >= 0.999f) {
            drawLineLayout(c, layout, box, lineTop + (slotH - layout.height) / 2f, st, dens, settling)
        } else if (lineAlpha > 0.01f) {
            val save = c.saveLayerAlpha(box.left - size, lineTop - size, box.right + size, lineTop + slotH + size, (lineAlpha * 255).roundToInt())
            drawLineLayout(c, layout, box, lineTop + (slotH - layout.height) / 2f, st, dens, settling)
            c.restoreToCount(save)
        }
        if (nextH > 0f) {
            val t = ellipsize(st.next, nextPaint, box.width())
            val top = lineTop + slotH + nextGap
            c.drawText(t, box.centerX() - nextPaint.measureText(t) / 2f, baseline(nextPaint, top, nextH - nextGap), nextPaint)
        }
    }

    private class LineLayout(
        val paint: Paint, val rows: List<IntRange>, val widths: FloatArray,
        val gapX: Float, val rowH: Float, val gapY: Float, val height: Float,
    )

    /** Display cut, tight leading and negative tracking for the big line; words wrap into centred rows. */
    private fun layoutLine(words: List<String>, size: Float, maxW: Float): LineLayout {
        val paint = text(fonts.display800, size, -0.024f, FG)
        val gapX = size * 0.3f
        val rowH = size * 1.14f
        val gapY = size * 0.06f
        val widths = FloatArray(words.size) { paint.measureText(words[it]) }
        val rows = ArrayList<IntRange>()
        var start = 0
        var rowW = 0f
        for (i in words.indices) {
            val add = if (i == start) widths[i] else gapX + widths[i]
            if (i > start && rowW + add > maxW) {
                rows += start until i
                start = i
                rowW = widths[i]
            } else rowW += add
        }
        rows += start until words.size
        return LineLayout(paint, rows, widths, gapX, rowH, gapY, rows.size * rowH + (rows.size - 1) * gapY)
    }

    /**
     * Sung words in the song's colours, the next ones dim white, and the word
     * being sung filling in white with a coloured glow under a light glass
     * capsule that springs along from word to word (x and y separately).
     */
    private fun drawLineLayout(c: Canvas, l: LineLayout, box: RectF, top: Float, st: LyricNow, dens: Float, settling: Boolean) {
        val paint = l.paint
        val shadow = Color.argb(120, 0, 0, 0)
        // where each word sits
        val xs = FloatArray(st.words.size)
        val ys = FloatArray(st.words.size)
        var y = top
        for (row in l.rows) {
            var x = box.centerX() - (row.sumOf { l.widths[it].toDouble() }.toFloat() + l.gapX * (row.count() - 1)) / 2f
            for (i in row) {
                xs[i] = x
                ys[i] = y
                x += l.widths[i] + l.gapX
            }
            y += l.rowH + l.gapY
        }

        // the glass capsule: springs to the word being sung, jumps (and fades in) on a new line
        val idx = st.wordIdx
        if (st.asLyric && idx in st.words.indices) {
            val padX = paint.textSize * 0.2f
            val tx = xs[idx] - padX
            val ty = ys[idx] + l.rowH * 0.02f
            val tw = l.widths[idx] + padX * 2f
            val th = l.rowH * 0.98f
            val key = "${st.line}|${st.words.joinToString(" ")}"
            if (key != capKey) {
                capKey = key
                capX.snap(tx)
                capY.snap(ty)
                capW.snap(tw)
                capH.snap(th)
                capA.snap(0f)
                capA.target = if (capsuleOn) 1f else 0f
            } else {
                capX.target = tx
                capY.target = ty
                capW.target = tw
                capH.target = th
            }
            // while the whole layout is resizing the capsule stays on its word
            for (sp in arrayOf(capX, capY, capW, capH)) if (reduceMotion || settling) sp.snap(sp.target) else sp.step(frameDt)
            if (reduceMotion) capA.snap(capA.target) else capA.step(frameDt)
            if (capA.value > 0.01f) {
                val r = RectF(capX.value, capY.value, capX.value + capW.value, capY.value + capH.value)
                drawGlass(c, r, r.height() / 2f, dens, heavy = false, alpha = capA.value)
            }
        } else {
            capKey = ""
            // no capsule on screen: let its springs rest so the frame rate can drop
            for (sp in arrayOf(capX, capY, capW, capH, capA)) sp.snap(sp.target)
        }

        val sung = lineGradient(box.left, box.right, 0.42f)
        val glow = mix(vivid[0], Color.WHITE, 0.2f)
        val baseOff = baseline(paint, 0f, l.rowH)
        for (i in st.words.indices) {
            val by = ys[i] + baseOff
            when {
                !st.asLyric -> {
                    paint.shader = null
                    paint.color = FG
                    paint.setShadowLayer(8f * dens, 0f, 1.5f * dens, shadow)
                    c.drawText(st.words[i], xs[i], by, paint)
                }
                i < idx -> {
                    paint.shader = sung
                    paint.color = Color.WHITE
                    paint.setShadowLayer(8f * dens, 0f, 1.5f * dens, shadow)
                    c.drawText(st.words[i], xs[i], by, paint)
                }
                i == idx -> {
                    // fill as it is sung: dim underneath, white up to how far we are, glowing in colour
                    paint.shader = null
                    paint.color = UNSUNG
                    paint.setShadowLayer(8f * dens, 0f, 1.5f * dens, shadow)
                    c.drawText(st.words[i], xs[i], by, paint)
                    val fillTo = xs[i] + l.widths[i] * (0.12f + 0.88f * st.wordFrac)
                    c.save()
                    c.clipRect(xs[i] - paint.textSize, ys[i] - l.rowH, fillTo, ys[i] + l.rowH * 2f)
                    paint.color = Color.WHITE
                    paint.setShadowLayer(14f * dens, 0f, 0f, withAlpha(glow, 230))
                    c.drawText(st.words[i], xs[i], by, paint)
                    c.restore()
                }
                else -> {
                    paint.shader = null
                    paint.color = UNSUNG
                    paint.setShadowLayer(8f * dens, 0f, 1.5f * dens, shadow)
                    c.drawText(st.words[i], xs[i], by, paint)
                }
            }
        }
        paint.shader = null
    }

    // ---- helpers -------------------------------------------------------------

    private fun text(face: Typeface, size: Float, tracking: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = face
        textSize = size
        letterSpacing = tracking
        this.color = color
    }

    /** Baseline that centres the font's content box in a line box (CSS half-leading). */
    private fun baseline(p: Paint, lineTop: Float, lineH: Float): Float {
        val fm = p.fontMetrics
        return lineTop + (lineH - (fm.descent - fm.ascent)) / 2f - fm.ascent
    }

    private fun clockText(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
        if (maxW <= 0f || paint.measureText(text) <= maxW) return text
        var t = text
        while (t.isNotEmpty() && paint.measureText("$t…") > maxW) t = t.dropLast(1)
        return "$t…"
    }

    private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

    /** a moved [tOfB] of the way to b, for opaque colours. */
    private fun mix(a: Int, b: Int, tOfB: Float): Int {
        fun ch(x: Int, y: Int) = (x + (y - x) * tOfB).roundToInt().coerceIn(0, 255)
        return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
    }

    /** Halves the bitmap (filtered) until it is near [target] px wide: a clean downscale without shimmer. */
    private fun downscale(src: Bitmap, target: Int): Bitmap {
        var b = src
        while (b.width / 2 >= target && b.height / 2 >= 8) {
            val next = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src) b.recycle()
            b = next
        }
        return b
    }

    /** In-place blur: three horizontal + vertical box passes in premultiplied space, edges clamped. */
    private fun boxBlur(bmp: Bitmap, radius: Int) {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val ch = Array(4) { IntArray(w * h) }
        for (i in px.indices) {
            val a = px[i] ushr 24
            ch[0][i] = a
            ch[1][i] = ((px[i] shr 16) and 255) * a / 255
            ch[2][i] = ((px[i] shr 8) and 255) * a / 255
            ch[3][i] = (px[i] and 255) * a / 255
        }
        val tmp = IntArray(max(w, h))
        val span = 2 * radius + 1
        repeat(3) {
            for (plane in ch) {
                for (y in 0 until h) {
                    var sum = 0
                    for (x in -radius..radius) sum += plane[y * w + x.coerceIn(0, w - 1)]
                    for (x in 0 until w) {
                        tmp[x] = sum / span
                        sum += plane[y * w + (x + radius + 1).coerceAtMost(w - 1)] - plane[y * w + (x - radius).coerceAtLeast(0)]
                    }
                    for (x in 0 until w) plane[y * w + x] = tmp[x]
                }
                for (x in 0 until w) {
                    var sum = 0
                    for (y in -radius..radius) sum += plane[y.coerceIn(0, h - 1) * w + x]
                    for (y in 0 until h) {
                        tmp[y] = sum / span
                        sum += plane[(y + radius + 1).coerceAtMost(h - 1) * w + x] - plane[(y - radius).coerceAtLeast(0) * w + x]
                    }
                    for (y in 0 until h) plane[y * w + x] = tmp[y]
                }
            }
        }
        for (i in px.indices) {
            val a = ch[0][i].coerceIn(0, 255)
            px[i] = if (a == 0) 0 else Color.argb(
                a,
                (ch[1][i] * 255 / a).coerceIn(0, 255),
                (ch[2][i] * 255 / a).coerceIn(0, 255),
                (ch[3][i] * 255 / a).coerceIn(0, 255),
            )
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h)
    }

    /**
     * A spring in Apple's terms: damping ratio (1 = no overshoot) and response
     * (seconds). Changing [target] keeps the value and velocity, so any motion
     * can be redirected mid-flight without a jump.
     */
    private class Spring(initial: Float, private val response: Float, private val damping: Float = 1f, private val eps: Float = 0.05f) {
        var value = initial
        var target = initial
        private var velocity = 0f
        val settled get() = value == target && velocity == 0f

        fun snap(v: Float) {
            value = v
            target = v
            velocity = 0f
        }

        fun step(dtMs: Long) {
            if (settled) return
            val omega = 2f * PI.toFloat() / response
            val k = omega * omega
            val c = 2f * damping * omega
            var t = dtMs / 1000f
            while (t > 0f) {
                val h = min(t, 0.004f)
                velocity += (-k * (value - target) - c * velocity) * h
                value += velocity * h
                t -= h
            }
            if (abs(value - target) < eps && abs(velocity) < eps * 10f) snap(target)
        }
    }

    private class LyricNow(
        val line: Int, val words: List<String>, val wordIdx: Int, val wordFrac: Float,
        val asLyric: Boolean, val prev: String, val next: String,
    )

    /**
     * Inter, bundled in assets/fonts (SIL OFL, licence alongside), cut on its
     * optical-size axis: 14 for text, 32 for the big lyric — the way system
     * fonts switch between text and display designs. And Instrument Serif
     * italic for Afterglow's own words.
     */
    private class Fonts(
        val text500: Typeface, val text600: Typeface, val display700: Typeface, val display800: Typeface,
        val serifItalic: Typeface,
    ) {
        companion object {
            fun load(ctx: Context): Fonts {
                fun inter(weight: Int, opsz: Int): Typeface = try {
                    Typeface.Builder(ctx.assets, "fonts/Inter-Variable.ttf")
                        .setFontVariationSettings("'wght' $weight, 'opsz' $opsz")
                        .build()
                } catch (e: Exception) {
                    Log.w(TAG, "Inter missing", e)
                    Typeface.create(Typeface.DEFAULT, if (weight >= 600) Typeface.BOLD else Typeface.NORMAL)
                }
                // Afterglow's own words: Instrument Serif italic, as on the phone (SIL OFL, licence alongside)
                val serif = try {
                    Typeface.createFromAsset(ctx.assets, "fonts/InstrumentSerif-Italic.ttf")
                } catch (e: Exception) {
                    Log.w(TAG, "Instrument Serif missing", e)
                    Typeface.create(Typeface.SERIF, Typeface.ITALIC)
                }
                return Fonts(inter(500, 14), inter(600, 14), inter(700, 32), inter(800, 32), serif)
            }
        }
    }

    companion object {
        private const val TAG = "AfterglowSurface"
        /** Lyrics slower than this (a weak signal): the sound horizon meanwhile, not a bare "…". */
        private const val LOOKUP_PATIENCE_MS = 2500L
        private const val NOTHING_YET = "Play something on this phone"
        /** How dark each design's sky is, over the cover's colours, 0–1, and its share of the edge light. */
        private val SHADE = mapOf(
            AfterglowDesigns.GLOW to 0.5f, AfterglowDesigns.WORDS to 0.8f, AfterglowDesigns.AURORA to 0.66f,
            AfterglowDesigns.WAVES to 0.55f, AfterglowDesigns.GALAXY to 0.74f,
        )
        private val EDGE_SHARE = mapOf(
            AfterglowDesigns.GLOW to 0.7f, AfterglowDesigns.WORDS to 0.2f, AfterglowDesigns.AURORA to 0.5f,
            AfterglowDesigns.WAVES to 0.55f, AfterglowDesigns.GALAXY to 0.35f,
        )
        private const val PREFS = "ambiance_afterglow"
        private const val KEY_CAPSULE = "word_capsule"
        private const val FRAME_MS = 40L          // ~25 fps while anything moves, on the car's software canvas
        private const val PHONE_FRAME_MS = 16L    // the phone's is drawn by its graphics chip
        private const val MIN_REST_MS = 12L       // the main thread's rest between frames, however long one took
        private const val IDLE_FRAME_MS = 400L
        private const val BEAT_MS = 420L          // edge-light lift per word
        private const val EXPAND_GRACE_MS = 1000L // a tap that opened us from the dashboard is not ours
        private const val IDLE_AFTER_MS = 8000L // untouched this long: just the lyrics and the colours
        private const val COVER_PX = 256          // cover kept at about this width
        private const val WALL_PX = 128           // the cover is blurred at this width
        private const val WALL_BLUR = 2
        private const val BG_PX = 200             // the background is composed at this width, then scaled up
        private const val FROST_PX = 56           // glass shows the background at this width
        private const val POOL_ALPHA = 150
        private const val GLOW_STEPS = 7
        private const val LIGHT_DEG_PER_S = 12f
        private const val FG = 0xFFF8F4F6.toInt()
        private const val UNSUNG = 0x66FFFFFF      // 40 %
        private const val PREV = 0x70FFFFFF        // 44 %
        private const val DASH = "–"
        private const val DIAL_KMH = 160f // the speed dial's end
        private const val DIAL_MPH = 100f
        const val THEME_MUSIC = "music"
        const val THEME_SPEED = "speed"
        const val THEME_TRIP = "trip"
        const val THEME_MIX = "mix"
        val THEMES = setOf(THEME_MUSIC, THEME_SPEED, THEME_TRIP, THEME_MIX)
        private const val NEXT = 0x8CFFFFFF.toInt() // 55 %
        private const val SOFT = 0xB8FFFFFF.toInt() // 72 %
        private val DEFAULT_VIVID = intArrayOf(0xFFE24B66.toInt(), 0xFF8A5CFF.toInt(), 0xFF2EC5E8.toInt(), 0xFFFFA24A.toInt())
        private val TAU = (2 * PI).toFloat()
        private val POOL_PERIOD = floatArrayOf(29f, 37f, 43f, 53f)
        private val BAR_SPEED = floatArrayOf(7.1f, 9.3f, 5.7f)
        private const val GAP_FADE = 0.72f   // the horizon in a gap: a little softer
    }
}
