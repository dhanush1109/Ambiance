package com.ambiance.hycross.afterglow

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.car.CardiFrames
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.SmartSettings
import com.ambiance.hycross.smart.SongMemory
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Music Sync: the car's ambient lights following Afterglow.
 *
 * While Music Sync is on, Afterglow lights the cabin with what it shows. Each song's colours (the cover's, cast in the
 * song's mood, the same four Afterglow paints with) go to the two groups the controller can set apart, the front cabin and
 * the handles and feet. Every beat Afterglow shows lifts the brightness and lets it settle, the way the glow on screen swells
 * and fades, and with each new line, or every few beats, both groups move on to the song's next colours in a soft fade. How
 * far and how fast is the mood's: neon is quick, night slow and faint. Never a flash: this is a car being driven.
 *
 * The beats are Afterglow's own: the sung words, the mood's tempo, or the sound when hearing the music is allowed. They come
 * from whichever Afterglow is drawing, the car screen's or the phone's ([AfterglowPainter]), or from [AfterglowConductor] when
 * none is. The car screen leads when both are.
 *
 * It sends through Ambiance's one link to the controller ([LightsLink]), which it asks for while music plays and lets go of
 * a while after: only the look is decided here.
 */
object AfterglowLights {
    private const val TAG = "AfterglowLights"

    /** How often the brightness settles after a beat. */
    private const val TICK_MS = 60L
    /** Afterglow sent something this recently: keep the lights. Later the link goes, so another phone can have them. */
    private const val ACTIVE_MS = 120_000L
    /**
     * The least time from one rise of the brightness to the next: never more than three a second, whatever the song does.
     * It is a cabin someone drives in, and three flashes a second is where they begin to harm some people.
     */
    private const val RISE_MS = 340L
    /** The other screen's cues count again once the leading one has been quiet this long. */
    private const val OWNER_MS = 4_000L
    /** Whose colours and beats: Afterglow on the phone, on the car screen, or with no screen. */
    enum class Source { PHONE, CAR, BACKGROUND }

    /**
     * How the lights move in a mood: the brightness (0–9) they rest at, how far a full beat lifts it and how fast it settles;
     * the least time a pair of colours stays, and how long the fade to the next takes.
     */
    private class Feel(val base: Int, val lift: Int, val fallMs: Float, val holdMs: Long, val fadeMs: Long)
    private val FEELS = mapOf(
        "night" to Feel(3, 2, 900f, 5_000, 2_000),
        "dream" to Feel(4, 4, 520f, 2_800, 1_100),
        "cool" to Feel(4, 4, 400f, 2_200, 900),
        "warm" to Feel(4, 5, 320f, 1_700, 600),
        "neon" to Feel(4, 5, 240f, 1_100, 350),
    )
    /** The colours move on at this many beats, or at once on a strong one (a new line), once [Feel.holdMs] is over. */
    private const val BEATS_A_COLOUR = 4
    private const val STRONG = 0.6f
    /** No beat heard for this long (a quiet part, or nothing can be heard): the words and the tempo lead again. */
    private const val HEARD_MS = 3_000L
    /** This many beats heard in so long is lively: some 100 a minute. */
    private const val LIVELY_MS = 10_000L
    private const val LIVELY_BEATS = 16
    private const val FADE_STEP_MS = 120L
    /** The handles and feet's share of the front's brightness. */
    private const val REAR = 0.8f

    private val thread = HandlerThread("afterglow-lights").apply { start() }
    private val h = Handler(thread.looper)

    // Music Sync, as MusicSyncBridge keeps it (so it survives the process)
    private var app: Context? = null
    private var loaded = false
    @Volatile private var on = false

    private var asking = false // Music Sync has asked for the lights and not let go again
    private var waiting = false // on, but no song has played yet: the lights stay the driver's until one does
    private var linkSeen = -1 // the link that has the look; told about again (a refused command, a screen opened), it is no new one

    // the look
    private var mood = "dream"
    private var colours = intArrayOf() // the song's, as the strips can show them
    private var place = 0 // which of them the front has; the handles and feet have the next
    private var beatsHere = 0
    private var movedAt = 0L
    private var front = 0 // as sent, mid-fade too
    private var rear = 0
    private var fadeFrom = 0 to 0
    private var fadeAt = 0L
    private var owner: Source? = null
    private var ownerAt = 0L
    private var level = 0f
    private var roseAt = 0L
    private val heardLately = ArrayDeque<Long>()
    private var heardAt = -1_000_000L // the last beat heard in the music itself
    private var shownFront = -1
    private var shownRear = -1
    private var lastTick = 0L
    /** Each screen's newest colours, kept while Music Sync is off: a song's colours come once, as it starts, so
     *  turning Music Sync on halfway through a song still has them. */
    private class Pal(val cols: IntArray, val mood: String, val at: Long)
    private val lastPal = HashMap<Source, Pal>()
    // for the log
    private var beats = 0
    private var heardBeats = 0
    private var writes = 0
    private var statAt = 0L

    private val tickRun = Runnable { tick() }
    private val fadeRun = Runnable { fade() }
    private val restRun = Runnable { rest() }

    private val onLink = LightsLink.Listener { l ->
        if (l.state == LightsLink.State.READY) h.post {
            if (!on || !asking || l.link == linkSeen) return@post
            linkSeen = l.link
            if (waiting) return@post LightsLink.showAgain()
            LightsLink.claimWelcome() // the song is the welcome
            sendLook(power = true)
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------------ api --

    /** Music Sync turned on: light the cabin with the song already playing, if there is one. */
    @JvmStatic
    fun enable(context: Context) {
        val ctx = context.applicationContext
        h.post {
            load(ctx)
            on = true
            Log.i(TAG, "Music Sync on")
            // the song already playing: the newest colours any screen painted
            lastPal.entries.maxByOrNull { it.value.at }?.let { (src, p) -> takeColours(p.cols, p.mood, src) }
            ask()
            waiting = AfterglowConductor.quiet()
            if (waiting) LightsLink.send(ctx, LightsLink.Who.MUSIC, CardiFrames.power(true)) else sendLook(power = true)
        }
    }

    /** A cue from a song that plays: if it is the first, the lights are its from here on. */
    private fun joinIn() {
        if (!waiting || AfterglowConductor.quiet()) return
        waiting = false
        sendLook(power = false)
    }

    /** The lights are linked and taking the music's colours. */
    @JvmStatic
    fun linked(): Boolean = on && LightsLink.isReady()

    /** Why not, when they are not: one of [LightsLink]'s reasons. */
    @JvmStatic
    fun trouble(): String = LightsLink.state().trouble ?: LightsLink.AWAY

    /**
     * The car may be here now (Android Auto has just connected, or Ambiance or Afterglow was opened): stop waiting and reach
     * for the lights at once, if music plays.
     */
    @JvmStatic
    fun near() = LightsLink.near()

    /** Music Sync turned off: the lights are the driver's again. */
    @JvmStatic
    fun release(context: Context) {
        val ctx = context.applicationContext
        h.post {
            load(ctx)
            if (on) Log.i(TAG, "Music Sync off: letting go of the lights")
            on = false
            waiting = false
            h.removeCallbacks(fadeRun)
            h.removeCallbacks(tickRun)
            rest()
        }
    }

    /** Ask for the lights while the music lights them; [ACTIVE_MS] after its last cue they are let go. */
    private fun ask() {
        val ctx = app ?: return
        h.removeCallbacks(restRun)
        h.postDelayed(restRun, ACTIVE_MS)
        if (asking) return
        asking = true
        linkSeen = -1
        LightsLink.want(ctx, LightsLink.Who.MUSIC, true)
    }

    /** Music plays, but nothing is worked out for lights that are not there ([AfterglowConductor]): go on reaching for them. */
    internal fun stillPlaying() {
        h.post { if (on && colours.isNotEmpty()) ask() }
    }

    private fun rest() {
        h.removeCallbacks(restRun)
        if (!asking) return
        asking = false
        app?.let { LightsLink.want(it, LightsLink.Who.MUSIC, false) }
    }

    /**
     * The song's colours as [source] paints them ([colors]: Afterglow's four, the first the main glow) and its mood. [song]
     * is who it is ([SongMemory.keyOf]); [fromCover] tells its cover's own colours from ones made up from the title, which
     * give way to those the cover had when it was last seen.
     */
    @JvmStatic
    fun palette(context: Context, colors: IntArray, coverMood: String, source: Source, song: String, fromCover: Boolean) {
        if (colors.isEmpty()) return
        val ctx = context.applicationContext
        val given = colors.copyOf()
        h.post {
            load(ctx)
            var cols = given
            var songMood = coverMood
            if (fromCover) SongMemory.remember(ctx, song, given, coverMood)
            else SongMemory.recall(ctx, song)?.let { cols = it.colours; songMood = it.mood }
            lastPal[source] = Pal(cols, songMood, now())
            if (!on || !accept(source)) return@post
            takeColours(cols, songMood, source)
            ask()
            joinIn()
            sendLook(power = false)
        }
    }

    private fun takeColours(cols: IntArray, songMood: String, source: Source) {
        mood = if (FEELS.containsKey(songMood)) songMood else "dream"
        // the song's colours that read as different on the strips, so moving on always shows
        val seen = ArrayList<Int>()
        for (c in cols.map { led(it) }) if (seen.none { hueGap(it, c) < 22f }) seen += c
        if (seen.size == 1) seen += turned(seen[0], 40f) // one colour all over: a neighbour of it to move to
        val next = seen.toIntArray()
        if (next.contentEquals(colours)) return
        colours = next
        place = 0
        beatsHere = 0
        movedAt = now()
        Log.i(TAG, "song colours from the ${source.name.lowercase(Locale.ROOT)} ($mood): ${next.joinToString { hex(it) }}")
        fadeTo()
    }

    /** A beat heard in the music itself, [strength] 0–1. While there are such, they are the only ones the lights rise to. */
    @JvmStatic
    fun heard(strength: Float, source: Source) {
        if (!on) return
        h.post {
            if (!on || !accept(source)) return@post
            joinIn()
            heardAt = now()
            heardLately.addLast(heardAt)
            heardBeats++
            rise(strength)
        }
    }

    /**
     * A beat Afterglow shows, [strength] 0–1 as it lifts the glow on screen: a sung word, or the mood's tempo. A new line
     * still moves the colours on when the music's own beat is heard.
     */
    @JvmStatic
    fun beat(strength: Float, source: Source) {
        if (!on) return
        h.post {
            if (!on || !accept(source)) return@post
            joinIn()
            if (now() - heardAt > HEARD_MS) rise(strength)
            else if (strength >= STRONG) {
                moveOn(true)
                ask()
            }
        }
    }

    private fun rise(strength: Float) {
        beats++
        val feel = feel()
        val s = strength.coerceIn(0f, 1f)
        // a word's beat is a soft one on screen; on nine steps of brightness it has to be a little more to be seen
        val to = feel.base + feel.lift * s.pow(0.65f)
        if (to > level && now() - roseAt >= RISE_MS) {
            level = to
            roseAt = now()
        }
        beatsHere++
        moveOn(s >= STRONG && now() - heardAt > HEARD_MS)
        ask()
        tick()
        stats()
    }

    /** The next pair of colours, at once for a [reason] to, else after a few beats; never before the mood's hold is over. */
    private fun moveOn(reason: Boolean) {
        if (colours.size < 2 || !(reason || beatsHere >= BEATS_A_COLOUR)) return
        if (now() - movedAt < feel().holdMs) return
        place = (place + 1) % colours.size
        beatsHere = 0
        movedAt = now()
        fadeTo()
    }

    /** [source] stopped painting: whichever comes next leads at once. */
    @JvmStatic
    fun left(source: Source) {
        h.post { if (owner == source) owner = null }
    }

    // ---------------------------------------------------------------- look --

    /** The cue is from the screen that leads (the car's, while it draws), or the other one has gone quiet. */
    private fun accept(src: Source): Boolean {
        val t = now()
        val o = owner
        if (o == null || o == src || src == Source.CAR || t - ownerAt > OWNER_MS) {
            owner = src
            ownerAt = t
            return true
        }
        return false
    }

    /** Power (once a link opens), both groups' colours and the resting brightness. */
    private fun sendLook(power: Boolean) {
        if (power) send(CardiFrames.power(true))
        if (colours.isNotEmpty()) queueColours()
        level = max(level, feel().base.toFloat())
        shownFront = -1
        shownRear = -1
        tick()
    }

    private fun queueColours() {
        send(rgb(front, CardiFrames.ZONE_FRONT))
        send(rgb(rear, CardiFrames.ZONE_REAR))
    }

    /** From the colours showing to the pair at [place], over the mood's [Feel.fadeMs]. */
    private fun fadeTo() {
        fadeFrom = (if (front == 0) colours[0] else front) to (if (rear == 0) colours[1] else rear)
        fadeAt = now()
        h.removeCallbacks(fadeRun)
        fade()
    }

    private fun fade() {
        if (colours.size < 2) return
        val t = ((now() - fadeAt) / feel().fadeMs.toFloat()).coerceIn(0f, 1f)
        val k = t * t * (3f - 2f * t)
        front = between(fadeFrom.first, colours[place % colours.size], k)
        rear = between(fadeFrom.second, colours[(place + 1) % colours.size], k)
        queueColours()
        if (t < 1f) h.postDelayed(fadeRun, FADE_STEP_MS)
    }

    /** [k] of the way from [a] to [b] round the colour wheel: a mix of their reds and blues would go grey between. */
    private fun between(a: Int, b: Int, k: Float): Int {
        if (k <= 0f) return a
        if (k >= 1f) return b
        val x = AfterglowAmbience.hsl(a)
        val y = AfterglowAmbience.hsl(b)
        val turn = ((y[0] - x[0] + 540f) % 360f) - 180f
        return AfterglowAmbience.hslColor((x[0] + turn * k + 360f) % 360f, x[1] + (y[1] - x[1]) * k, x[2] + (y[2] - x[2]) * k)
    }

    private fun turned(c: Int, deg: Float): Int {
        val x = AfterglowAmbience.hsl(c)
        return AfterglowAmbience.hslColor((x[0] + deg) % 360f, max(x[1], 0.6f), min(x[2], 0.55f))
    }

    /**
     * The brightness settling back to the mood's rest after a beat: sent whenever its 0–9 step changes. The handles and feet
     * stay a little under the front, as in Ambiance's own moods. Each part is told its own level: whether the controller's
     * level for the whole cabin sets the parts or dims on top of them is not known, and the second would leave the driver's
     * next look dark.
     */
    private fun tick() {
        h.removeCallbacks(tickRun)
        val t = now()
        val dt = if (lastTick == 0L) 0f else (t - lastTick).coerceIn(0L, 500L).toFloat()
        lastTick = t
        val feel = feel()
        val base = feel.base.toFloat()
        if (level > base) level = base + (level - base) * exp(-dt / feel.fallMs)
        if (level < base || abs(level - base) < 0.05f) level = base
        // After dark, and for whoever finds it too bright, all of it is lower: it still moves, never as high.
        val ctx = app
        val music = if (ctx == null) 9 else SmartSettings.of(ctx).musicLevel
        val most = if (ctx == null) intArrayOf(9, 9) else SmartSettings.ceiling(ctx)
        val f = (level * min(music, most[0]) / 9f).roundToInt().coerceIn(1, 9)
        val r = min(level * REAR * music / 9f, level * most[1] / 9f).roundToInt().coerceIn(1, 9)
        if (f != shownFront) {
            shownFront = f
            send(CardiFrames.brightness(f, CardiFrames.ZONE_FRONT))
        }
        if (r != shownRear) {
            shownRear = r
            send(CardiFrames.brightness(r, CardiFrames.ZONE_REAR))
        }
        if (level > base) h.postDelayed(tickRun, TICK_MS) else lastTick = 0L
    }

    /** A colour the strip can show: the same hue at full strength (a screen's dark tint is just a dim LED). */
    private fun led(c: Int): Int {
        val (hue, s, _) = AfterglowAmbience.hsl(c)
        return if (s < 0.12f) AfterglowAmbience.hslColor(hue, s * 1.5f, 0.78f) // greys and whites stay soft white
        else AfterglowAmbience.hslColor(hue, max(s, 0.85f), 0.5f)
    }

    private fun hueGap(a: Int, b: Int): Float {
        val d = abs(AfterglowAmbience.hsl(a)[0] - AfterglowAmbience.hsl(b)[0]) % 360f
        return min(d, 360f - d)
    }

    /**
     * How the mood moves the lights. The mood comes from the cover, and a dance track may have a dark one: when the music is
     * heard to be lively, it is not lit like a lullaby.
     */
    private fun feel(): Feel {
        val m = if ((mood == "night" || mood == "dream") && lively()) "cool" else mood
        return FEELS.getValue(m)
    }

    private fun lively(): Boolean {
        val t = now()
        while (heardLately.isNotEmpty() && t - heardLately.first() > LIVELY_MS) heardLately.removeFirst()
        return heardLately.size >= LIVELY_BEATS
    }

    private fun rgb(c: Int, zone: Int) = CardiFrames.rgb((c shr 16) and 255, (c shr 8) and 255, c and 255, zone)

    private fun hex(c: Int) = String.format(Locale.ROOT, "#%06x", c and 0xFFFFFF)

    /** To the lights, once they are linked: until then the look is only kept, and sent whole when they are ([onLink]). */
    private fun send(frame: ByteArray) {
        val ctx = app ?: return
        if (!on || waiting || !LightsLink.isReady()) return
        if (LightsLink.send(ctx, LightsLink.Who.MUSIC, frame)) writes++
    }

    private fun stats() {
        val t = now()
        if (statAt == 0L) statAt = t
        if (t - statAt < 30_000L) return
        Log.i(TAG, "last ${(t - statAt) / 1000} s: $beats beats ($heardBeats heard), $writes commands, ${if (LightsLink.isReady()) "linked" else "not linked"}, $mood, brightness $shownFront")
        statAt = t
        beats = 0
        heardBeats = 0
        writes = 0
    }

    /** Music Sync may have been on since before this process started. */
    private fun load(ctx: Context) {
        app = ctx
        if (loaded) return
        loaded = true
        on = MusicSyncBridge.isOn(ctx)
        LightsLink.addListener(onLink)
    }
}
