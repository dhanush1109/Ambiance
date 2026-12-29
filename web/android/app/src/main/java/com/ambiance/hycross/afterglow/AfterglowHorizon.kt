package com.ambiance.hycross.afterglow

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Log
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

/*
 * Afterglow's no-lyrics view and its own words.
 *
 * - A song without timed lyrics gets the sound horizon across the screen, and
 *   Afterglow's own words under it.
 * - A song with lyrics gets the words in the lyric line's place wherever nobody sings for a
 *   while: an intro, a solo, a blank or ♪ line, an outro.
 * - Both move with the music ([AfterglowMusic]).
 *
 * Gentle, since the driver sees it from the corner of an eye: fewer ridges
 * and sparks, a smaller wave in the words. Night stays slow and calm: low spikes, no bursts, no
 * sparks, and a word every other beat.
 */

/**
 * The beat the sound horizon and the words move with, where no words time it.
 *
 * Once the owner has let Ambiance hear the music (Android files it under the microphone), the sound the phone plays comes in as
 * three levels ([SoundLevels]) and a sudden rise in the bass is a beat (or in the mids, for music
 * without a kick drum). Until then, or when the music brings no beat for 3 s, the mood's own
 * tempo keeps time, a stronger beat at the start of each bar.
 */
internal class AfterglowMusic(private val ctx: Context) {
    private var sound: SoundLevels? = null
    private var stream = 0 // what it listens to: a player's own, or 0 for all the phone plays
    private var ownSeen = 0
    private var tryWhole = false
    private var tryAt = 0L
    private var seq = -1
    private var liveAt = -1_000_000L
    private var hearAt = 0L
    private var avgB = 0f
    private var avgM = 0f
    private var rawB = 0f
    private var rawM = 0f
    private var rawH = 0f
    private var onsetAt = -1_000_000L
    private val onsets = ArrayDeque<Long>()
    private var tempoNext = 0.0
    private var tempoN = 0
    private var lastBeat = 0L
    private var kickTo = 0f
    private val rawSpec = FloatArray(16)
    private val lvSpec = FloatArray(16)

    /** The sound is coming in just now. */
    var live = false
        private set
    /** ... with its spectrum (16 bands). */
    var spectrum = false
        private set
    /** The levels as drawn, 0–1, eased so they never jump, and the last beat eased in and out. */
    var bass = 0f
        private set
    var mid = 0f
        private set
    var high = 0f
        private set
    var kick = 0f
        private set
    /** The time between beats lately, ms. */
    var beatIv = 600f
        private set
    /** Beats so far, heard or kept by the tempo. */
    var beats = 0
        private set
    var heardBeats = 0
        private set

    /**
     * Called every frame. [want]: something moves with the music, and it plays, in [player]. A beat
     * goes to [onBeat] with its strength, 0–1, and whether it was heard or only kept by the tempo.
     */
    fun listen(now: Long, want: Boolean, player: String?, mood: String, onBeat: (Float, Long, Boolean) -> Unit) {
        if (!want) {
            stopSound()
            live = false
            spectrum = false
            return
        }
        // start hearing once allowed: checked every few seconds, since the owner may just have allowed it
        if (sound == null && now >= tryAt) {
            tryAt = now + 3000
            if (allowed()) {
                val s = SoundLevels()
                val own = PlayerSounds.of(player)
                stream = if (tryWhole) 0 else own
                ownSeen = own
                if (s.start(stream)) {
                    sound = s
                    Log.i(TAG, if (stream == 0) "listening to all the phone plays" else "listening to $player ($stream)")
                } else {
                    // it cannot be had there: the other way round next
                    if (own != 0) tryWhole = !tryWhole
                    tryAt = now + (if (own != 0 && tryWhole) 500 else 15000)
                }
            }
        }
        // the player's own stream and the whole output, in turn, until one is not silent
        val own = PlayerSounds.of(player)
        if (sound != null && (sound!!.silentFor() > (if (sound!!.heardAny()) PAUSE_MS else SILENT_MS) || (own != 0 && own != ownSeen))) {
            if (own != ownSeen) tryWhole = false // it has just said where it plays
            else if (own != 0) tryWhole = !tryWhole
            ownSeen = own
            if (own != 0 || stream != 0) stopSound()
        }
        sound?.let { s ->
            val raw = s.read()
            if (raw.isNotEmpty()) {
                val v = raw.split(',')
                val n = v.getOrNull(3)?.toIntOrNull() ?: -1
                val b = v.getOrNull(0)?.toFloatOrNull()
                val m = v.getOrNull(1)?.toFloatOrNull()
                val h = v.getOrNull(2)?.toFloatOrNull()
                // the fourth number counts the analyses: the same one read twice is skipped
                if (b != null && m != null && h != null && n != seq) {
                    seq = n
                    spectrum = v.size >= 20
                    if (spectrum) for (i in 0 until 16) rawSpec[i] = v[4 + i].toFloatOrNull() ?: 0f
                    hear(b, m, h, now, onBeat)
                }
            }
        }
        live = now - liveAt < 1200
        if (!live) spectrum = false
        // heard, and beating: the music leads. Nothing heard, or no beat for 3 s (a quiet part):
        // the tempo keeps things moving until a beat comes again
        if (live && now - onsetAt < 3000) return
        val iv = 60000.0 / (TEMPO[mood] ?: 96)
        if (now >= tempoNext) {
            tempoNext = if (tempoNext != 0.0 && now - tempoNext < iv) tempoNext + iv else now + iv
            tempoN++
            beat(if (tempoN % 4 == 1) 0.85f else 0.42f, now, false, onBeat)
        }
    }

    /** One analysis of the sound: a sudden rise above the recent level is a beat. */
    private fun hear(b: Float, m: Float, h: Float, now: Long, onBeat: (Float, Long, Boolean) -> Unit) {
        val dtR = ((now - (if (hearAt == 0L) now - 50 else hearAt)) / 1000f).coerceIn(0.01f, 0.25f)
        hearAt = now
        liveAt = now
        val riseB = b - avgB
        val riseM = m - avgM
        avgB += (b - avgB) * min(1f, dtR / 0.4f)
        avgM += (m - avgM) * min(1f, dtR / 0.4f)
        rawB = b
        rawM = m
        rawH = h
        val gap = now - onsetAt
        val kickHit = riseB > 0.1f && b > 0.3f && gap > 260
        val midHit = gap > 1500 && riseM > 0.12f && m > 0.35f // music without a kick drum
        if (!kickHit && !midHit) return
        onsetAt = now
        onsets.addLast(now)
        while (onsets.isNotEmpty() && now - onsets.first() > 6000) onsets.removeFirst()
        heardBeats++
        beat(min(1f, 0.35f + max(riseB, riseM)), now, true, onBeat)
    }

    private fun beat(s: Float, now: Long, heard: Boolean, onBeat: (Float, Long, Boolean) -> Unit) {
        val iv = now - lastBeat
        lastBeat = now
        if (iv in 151..1999) beatIv += (iv - beatIv) * 0.3f
        beats++
        kickTo = max(kickTo, s)
        onBeat(s, now, heard)
    }

    /** Eases the drawn levels toward what was heard, or, without sound, a gentle stand-in that swells with the tempo's beat. */
    fun levels(dt: Float, t: Float, playing: Boolean) {
        val tb = if (live) rawB else 0.18f + 0.65f * kickTo
        val tm = if (live) rawM else 0.32f + 0.1f * sin(t * 0.6f)
        val th = if (live) rawH else 0.28f + 0.18f * sin(t * 1.7f + 1f)
        bass = follow(bass, if (playing) tb else 0f, dt)
        mid = follow(mid, if (playing) tm else 0f, dt)
        high = follow(high, if (playing) th else 0f, dt)
        kick = follow(kick, kickTo, dt)
        kickTo *= exp(-dt * 5f)
        for (i in 0 until 16) lvSpec[i] = follow(lvSpec[i], if (playing && live && spectrum) rawSpec[i] else 0f, dt)
    }

    /** The sound at a place in the spectrum (0 deep bass … 1 treble), 0–1: as heard, or made from
     *  the three levels (or the tempo's stand-in) when that is all there is. */
    fun specAt(band: Float): Float {
        if (live && spectrum) {
            val p = band.coerceIn(0f, 1f) * 15f
            val i = min(14, p.toInt())
            return lvSpec[i] + (lvSpec[i + 1] - lvSpec[i]) * (p - i)
        }
        return if (band < 0.5f) bass + (mid - bass) * (band * 2f) else mid + (high - mid) * ((band - 0.5f) * 2f)
    }

    /** How lively the music is, 0–1: the beats heard lately, or the mood's tempo. */
    fun liveliness(mood: String): Float = when {
        mood == "night" -> 0f
        live -> ((onsets.size / 6f - 0.8f) / 1.4f).coerceIn(0f, 1f)
        else -> (((TEMPO[mood] ?: 96) - 80) / 40f).coerceIn(0f, 1f)
    }

    fun stop() = stopSound()

    private fun stopSound() {
        val s = sound ?: return
        sound = null
        tryAt = 0L
        s.stop()
    }

    private fun allowed(): Boolean = try {
        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val TAG = "AfterglowMusic"
        /** Silence for this long while music plays: the sound goes somewhere else (Android Auto's own output). */
        private const val SILENT_MS = 2_500L
        /** ... but a stream that has been heard may just be at a quiet place in the song. */
        private const val PAUSE_MS = 10_000L
        /** Each mood's own tempo, beats a minute. */
        val TEMPO = mapOf("warm" to 100, "cool" to 92, "night" to 70, "dream" to 84, "neon" to 124)
    }
}

/** Eases [v] toward [to]: up over about an eighth of a second, down over about a quarter. */
private fun follow(v: Float, to: Float, dt: Float) = v + (to - v) * min(1f, dt * (if (to > v) 8f else 4f))

/**
 * The sound horizon, where the lyrics would be when a song has none: ridges of fine light running to the horizon like a landscape made
 * of sound, rising and rolling with the bass; spikes of sound shooting up from the crest,
 * white-hot at the foot, sparks flying off the tallest; big soft lights behind; a faint mirror of
 * the spikes below; and the horizon filling with light as the song plays. Night: slow and low, no
 * bursts, no sparks.
 *
 * Kept light (the car screen is drawn in software): few ridges, no dark land
 * between them, and the light along the horizon is drawn into the small background ([drawBackGlow]).
 */
internal class AfterglowHorizon(private val amb: AfterglowAmbience) {
    var fade = 0f
        private set
    /** The horizon's height on screen, and where the sound last broke through it. */
    var y = 0f
        private set
    var hitX = 0f
        private set
    private var left = 0f
    private var right = 0f
    private var d = 0f
    private var target = 0f
    private var flow = 0f
    private val bars = ArrayList<Bar>()
    private val bokeh = ArrayList<Bokeh>()
    private val sparks = ArrayList<Spark>()
    private val hits = ArrayList<Hit>()
    private val rows = Array(ROWS) { FloatArray(PTS) }
    private var progShown = 0f
    private var hot = 0xFFFFD9A0.toInt()
    private var lineKey = ""
    private val rnd = Random(System.nanoTime())
    private val spikes = HashMap<Int, Bitmap>()
    private val lenses = HashMap<Int, Bitmap>()
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { xfermode = add }
    private val ridge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; xfermode = add; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; xfermode = add; color = Color.WHITE; strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
    private val path = Path()
    private val dst = RectF()

    private class Bar(
        val u: Float, val band: Float, var h: Float, var boost: Float,
        val ph: Float, val sp: Float, val wd: Float, val tall: Float, val c: Int,
    )
    private class Bokeh(var u: Float, val v: Float, val r: Float, val a: Float, val vx: Float, val ph: Float, val sp: Float, val c: Int)
    private class Spark(var x: Float, var y: Float, var vx: Float, val vy: Float, val r: Float, var life: Float, val max: Float, val c: Int)
    private class Hit(val u: Float, val s: Float, val at: Long)

    /** On screen: the beat effects come from where the sound broke through. */
    val showing get() = fade > 0.05f && d > 0f
    /** Still fading in or out (the frame rate stays up). */
    val moving get() = fade != target

    /** The song's colours changed: the lights and spikes take the new ones. */
    fun recolor() {
        bars.clear()
        bokeh.clear()
        lineKey = ""
        hot = mix(amb.palette[0], 0xFFFFE6B0.toInt(), 0.6f)
        for (b in spikes.values) b.recycle()
        spikes.clear()
        for (b in lenses.values) b.recycle()
        lenses.clear()
    }

    /** A beat: the sound breaks through the crest somewhere, a cluster of spikes shooting up, and a
     *  swell runs out along the ridges from there (a strong beat: two places). Never at night. */
    fun kick(s: Float, now: Long) {
        if (fade < 0.05f || amb.mood == "night") return
        repeat(if (s >= 0.75f) 2 else 1) {
            val u = rand(0.15f, 0.85f)
            val wd = rand(0.035f, 0.075f)
            hitX = left + u * (right - left)
            hits += Hit(u, s, now)
            for (b in bars) {
                val dd = (b.u - u) / wd
                if (abs(dd) < 3f) b.boost = max(b.boost, s * exp(-dd * dd) * rand(0.65f, 1.12f))
            }
        }
        while (hits.size > 5) hits.removeAt(0)
    }

    /** Into the small background (scaled up later, so it is soft and cheap): the light along the
     *  horizon, swelling with the bass. [sx], [sy]: the background's size over the screen's. */
    fun drawBackGlow(cv: Canvas, sx: Float, sy: Float, bass: Float, kick: Float) {
        if (fade <= 0.01f || d <= 0f) return
        val calm = amb.mood == "night"
        val ga = (if (calm) 0.13f else 0.2f + 0.16f * bass + 0.1f * kick) * fade
        val cx = (left + right) / 2f * sx
        val cy = y * sy
        val rx = (right - left) * 0.62f * sx
        val ry = d * 0.42f * sy
        if (rx <= 1f || ry <= 0.5f) return
        val c0 = amb.palette[0]
        glowPaint.shader = RadialGradient(
            cx, cy, rx,
            intArrayOf(withAlpha(c0, (255 * ga).roundToInt()), withAlpha(c0, (255 * ga * 0.35f).roundToInt()), withAlpha(c0, 0)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
        ).apply { setLocalMatrix(Matrix().apply { setScale(1f, ry / rx, cx, cy) }) }
        cv.drawRect(cx - rx, cy - ry, cx + rx, cy + ry, glowPaint)
        glowPaint.shader = null
    }

    /**
     * Draws it across [x0]–[x1] with the horizon at [hy], [size] setting its scale (the spikes rise
     * up to about half of it, the ridges run down about half of it). [show] false fades it away;
     * paused, it dims and holds still. [peak] is how bright it gets (softer in a gap between
     * lyrics). [dtMs] 0 holds everything still.
     */
    fun draw(
        c: Canvas, dtMs: Long, now: Long, show: Boolean, playing: Boolean,
        x0: Float, x1: Float, hy: Float, size: Float, progress: Float, music: AfterglowMusic, dens: Float,
        peak: Float = 1f,
    ) {
        val dt = dtMs / 1000f
        target = if (!show) 0f else if (playing) peak else 0.55f * peak
        fade = if (dt > 0f) fade + sign(target - fade) * min(abs(target - fade), dt * 1.4f) else target
        if (fade <= 0.001f) {
            d = 0f
            hits.clear()
            sparks.clear()
            return
        }
        // follows its place smoothly (the box glides when the song panels come and go)
        if (d == 0f || dt == 0f) {
            left = x0; right = x1; y = hy; d = size
        } else {
            val k = min(1f, dt * 12f)
            left += (x0 - left) * k
            right += (x1 - right) * k
            y += (hy - y) * k
            d += (size - d) * k
        }
        val D = d
        val W = right - left
        if (D < 8f || W < 8f) return
        val colors = amb.palette
        val calm = amb.mood == "night"
        val f = fade
        val go = if (!playing) 0f else if (calm) 0.35f else 1f
        val k = music.kick * (if (calm) 0.3f else 1f)
        flow += dt * go * (if (calm) 0.8f else 0.7f + 0.9f * music.mid + 0.5f * k)
        val T = flow
        hits.removeAll { now - it.at > 1800 }

        // big soft lights far behind, drifting slowly, a touch brighter on the beat
        if (bokeh.size != BOKEH) {
            bokeh.clear()
            repeat(BOKEH) {
                bokeh += Bokeh(rnd.nextFloat(), rand(-0.95f, 0.08f), rand(0.035f, 0.1f), rand(0.1f, 0.24f),
                    rand(-0.012f, 0.012f), rand(0f, 6.28f), rand(0.25f, 0.7f), colors[rnd.nextInt(colors.size)])
            }
        }
        for (b in bokeh) {
            if (go > 0f) b.u += b.vx * dt
            if (b.u < -0.1f) b.u += 1.2f
            if (b.u > 1.1f) b.u -= 1.2f
            val r = D * b.r * (1f + 0.08f * k)
            val a = b.a * f * (0.7f + 0.3f * sin(T * b.sp + b.ph)) * (if (calm) 0.55f else 1f) * (1f + 0.5f * k)
            blit(c, lens(b.c), left + b.u * W - r, y + b.v * D - r, left + b.u * W + r, y + b.v * D + r, a)
        }

        // the ridges: each a wave across the screen, the far ones finer and flatter, a beat's swell
        // running out along them from where it struck; a wide screen gets more waves across it
        val wide = (W / (D * 1.7f)).coerceIn(1f, 2.2f)
        val xs = W * 1.08f / (PTS - 1)
        val xStart = left - W * 0.04f
        val lift = (1f + 0.75f * music.bass + 0.5f * k) * (if (calm) 0.7f else 1f)
        for (r in 0 until ROWS) {
            val z = r / (ROWS - 1f)
            val base = y + D * (0.015f + 0.47f * z.pow(1.55f))
            val amp = D * (0.014f + 0.05f * z) * lift
            val fq = (1.7f - 0.7f * z) * wide
            val ys = rows[r]
            for (i in 0 until PTS) {
                val u = i / (PTS - 1f)
                var v = 0.55f * sin(u * 8f * fq + T * 0.9f + z * 2.3f) +
                    0.3f * sin(u * 17f * fq - T * 0.62f + z * 3.9f) +
                    0.15f * sin(u * 31f * fq + T * 1.6f - z * 1.4f)
                for (hh in hits) {
                    val age = (now - hh.at) / 1000f
                    val dd = abs(u - hh.u) - age * 0.42f
                    v += hh.s * 1.1f * exp(-(dd * dd) / 0.005f) * exp(-age * 2.4f) * (0.45f + 0.55f * z)
                }
                ys[i] = base - amp * v
            }
        }
        val crest = rows[0]
        fun crestAt(x: Float): Float {
            val p = ((x - xStart) / xs).coerceIn(0f, PTS - 1.001f)
            val i = p.toInt()
            return crest[i] + (crest[i + 1] - crest[i]) * (p - i)
        }

        // the spikes of sound along the crest: the bass in the middle, the treble out to the sides
        if (bars.size != BARS) {
            bars.clear()
            repeat(BARS) { i ->
                val u = 0.04f + 0.92f * (i + rand(0.15f, 0.85f)) / BARS
                bars += Bar(
                    u, min(1f, abs(u - 0.5f) * 2f * rand(0.8f, 1.15f)), 0f, 0f, rand(0f, 6.28f), rand(1.2f, 3.4f),
                    rand(0.8f, 1.3f), if (rnd.nextFloat() < 0.2f) rand(1f, 1.25f) else rand(0.35f, 0.85f),
                    colors[rnd.nextInt(colors.size)],
                )
            }
        }
        // (the levels alone, or the tempo's stand-in, are flatter than a real spectrum: lifted a little)
        val gain = if (calm) 0.3f else if (music.spectrum) 0.9f else 1.25f
        for (b in bars) {
            b.boost *= exp(-dt * (if (calm) 3f else 3.4f))
            val wob = 0.4f + 0.6f * abs(sin(T * b.sp + b.ph))
            val to = if (playing) min(1f, max(music.specAt(b.band) * wob * gain, b.boost)) else 0f
            b.h += (to - b.h) * min(1f, dt * (if (to > b.h) (if (calm) 4f else 16f) else (if (calm) 1.6f else 2.8f)))
            if (b.h < 0.02f) continue
            val x = left + b.u * W
            val foot = crestAt(x)
            val len = D * 0.54f * b.h * b.tall
            val sw = D * 0.03f * b.wd
            blit(c, spike(b.c), x - sw / 2f, foot - len, x + sw / 2f, foot, f * (0.4f + 0.6f * b.h))
            val gz = D * (0.03f + 0.1f * b.h)
            amb.drawSprite(c, hot, x, foot, gz, al(f * (0.18f + 0.55f * b.h)))
            // sparks fly off the tallest
            if (!calm && playing && b.h > 0.45f && sparks.size < 40 && rnd.nextFloat() < dt * 6f * (b.h - 0.35f)) {
                sparks += Spark(
                    x + rand(-2f, 2f) * dens, foot - len * rand(0.55f, 1f), rand(-12f, 12f) * dens, -rand(14f, 46f) * dens,
                    rand(0.7f, 1.7f) * dens, 0f, rand(0.7f, 1.5f), if (rnd.nextFloat() < 0.5f) Color.WHITE else hot,
                )
            }
        }

        // the ridges, far to near: lines of light in the song's colours, fading out at the sides
        val key = "${left.roundToInt()}|${right.roundToInt()}|${colors.contentHashCode()}"
        if (key != lineKey) {
            lineKey = key
            val lc = intArrayOf(shiftHue(colors[0], -42f), colors[1 % colors.size], colors[0], colors[3 % colors.size], shiftHue(colors[0], 38f))
            ridge.shader = LinearGradient(
                left, 0f, right, 0f,
                intArrayOf(withAlpha(lc[0], 0), lc[0], lc[1], lc[2], lc[3], lc[4], withAlpha(lc[4], 0)),
                floatArrayOf(0f, 0.1f, 0.32f, 0.5f, 0.68f, 0.9f, 1f), Shader.TileMode.CLAMP,
            )
        }
        for (r in 0 until ROWS) {
            val z = r / (ROWS - 1f)
            val ys = rows[r]
            path.rewind()
            path.moveTo(xStart, ys[0])
            for (i in 1 until PTS) path.lineTo(xStart + i * xs, ys[i])
            if (r < 4) {
                ridge.alpha = al(f * 0.13f * (1f - r / 4f) * (1f + 0.6f * k))
                ridge.strokeWidth = 4.5f * dens
                c.drawPath(path, ridge)
            }
            ridge.alpha = al(f * (0.18f + 0.62f * (1f - z).pow(1.3f)) * (1f + 0.3f * k))
            ridge.strokeWidth = (0.9f + 0.7f * z) * dens
            c.drawPath(path, ridge)
            if (r < 2) {
                white.color = 0xFFFFF6EE.toInt()
                white.alpha = al(f * 0.3f * (1f - r / 2f))
                white.strokeWidth = 0.8f * dens
                c.drawPath(path, white)
            }
        }

        // the spikes' mirror below the horizon, faint
        for (b in bars) {
            if (b.h < 0.05f) continue
            val x = left + b.u * W
            val foot = crestAt(x)
            val len = D * 0.54f * b.h * b.tall * 0.36f
            val sw = D * 0.03f * b.wd
            c.save()
            c.scale(1f, -1f, x, foot + dens)
            blit(c, spike(b.c), x - sw / 2f, foot + dens - len, x + sw / 2f, foot + dens, f * 0.22f * b.h)
            c.restore()
        }

        // how far into the song: the horizon fills with light, a bright point at its head
        progShown += (progress - progShown) * (if (dt > 0f) min(1f, dt * 3f) else 1f)
        if (progShown > 0.003f) {
            val xe = left + W * min(1f, progShown)
            path.rewind()
            path.moveTo(xStart, crest[0])
            var i = 1
            while (i < PTS && xStart + i * xs < xe) {
                path.lineTo(xStart + i * xs, crest[i])
                i++
            }
            val ye = crestAt(xe)
            path.lineTo(xe, ye)
            white.color = Color.WHITE
            white.alpha = al(0.1f * f)
            white.strokeWidth = 4f * dens
            c.drawPath(path, white)
            white.alpha = al(0.5f * f)
            white.strokeWidth = 1.2f * dens
            c.drawPath(path, white)
            val hz = D * 0.07f
            amb.drawSprite(c, colors[2 % colors.size], xe, ye, hz, al(0.8f * f))
            amb.drawSprite(c, Color.WHITE, xe, ye, hz / 3f, al(0.8f * f))
        }

        // sparks drifting up off the spikes, fading
        val si = sparks.iterator()
        while (si.hasNext()) {
            val p = si.next()
            p.life += dt
            if (p.life >= p.max) {
                si.remove()
                continue
            }
            p.x += p.vx * dt
            p.y += p.vy * dt
            p.vx *= exp(-dt * 1.5f)
            amb.drawSprite(c, p.c, p.x, p.y, p.r * 5f, al(f * (1f - p.life / p.max)))
        }
    }

    private fun blit(c: Canvas, bmp: Bitmap, l: Float, t: Float, r: Float, b: Float, alpha: Float) {
        val a = al(alpha)
        if (a <= 0) return
        dst.set(l, t, r, b)
        bmpPaint.alpha = a
        c.drawBitmap(bmp, null, dst, bmpPaint)
    }

    /** A spike of light in one colour: white-hot at its foot, fading up into the colour and away,
     *  with a fine bright core inside a soft glow. Made once per colour. */
    private fun spike(col: Int): Bitmap = spikes.getOrPut(col) {
        val w = 16
        val h = 128
        val px = IntArray(w * h)
        val r = Color.red(col)
        val g = Color.green(col)
        val b = Color.blue(col)
        for (yy in 0 until h) {
            val up = yy / (h - 1f) // 0 at the tip, 1 at the foot
            val a = up.pow(1.5f)
            val hotK = max(0f, (up - 0.7f) / 0.3f) * 0.85f
            for (xx in 0 until w) {
                val dx = (xx + 0.5f - w / 2f) / (w / 2f)
                val prof = 0.45f * exp(-dx * dx * 4f) + 0.55f * exp(-dx * dx * 48f)
                px[yy * w + xx] = Color.argb(
                    (255 * min(1f, a * prof * 1.25f)).roundToInt(),
                    (r + (255 - r) * hotK).roundToInt(), (g + (255 - g) * hotK).roundToInt(), (b + (255 - b) * hotK).roundToInt(),
                )
            }
        }
        Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** A light far out of focus: a soft disc with a brighter rim, as a lens draws it. */
    private fun lens(col: Int): Bitmap = lenses.getOrPut(col) {
        Bitmap.createBitmap(LENS_PX, LENS_PX, Bitmap.Config.ARGB_8888).also { bmp ->
            val half = LENS_PX / 2f
            Canvas(bmp).drawRect(0f, 0f, LENS_PX.toFloat(), LENS_PX.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    half, half, half,
                    intArrayOf(withAlpha(col, 128), withAlpha(col, 143), withAlpha(col, 217), withAlpha(col, 77), withAlpha(col, 0)),
                    floatArrayOf(0f, 0.72f, 0.9f, 0.97f, 1f), Shader.TileMode.CLAMP,
                )
            })
        }
    }

    private fun rand(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    private fun al(a: Float) = (255 * a).roundToInt().coerceIn(0, 255)

    companion object {
        private const val ROWS = 14 // ridges of light, from the horizon to the front
        private const val PTS = 40 // points along each ridge
        private const val BARS = 52 // spikes of sound along the crest
        private const val BOKEH = 9 // big soft lights behind
        private const val LENS_PX = 64

        private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

        private fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }

        /** The colour's hue turned by [deg], a little more saturated, its lightness kept mid. */
        private fun shiftHue(c: Int, deg: Float): Int {
            val (hue, s, l) = AfterglowAmbience.hsl(c)
            return AfterglowAmbience.hslColor((hue + deg + 360f) % 360f, min(1f, s * 1.05f + 0.05f), l.coerceIn(0.42f, 0.68f))
        }
    }
}

/**
 * Afterglow's own words, for when nobody sings: short lines in the mood's own spirit, quieter or
 * livelier with the music, and now and then the song's own title (first, when a song begins) or a
 * hum. One word lands per beat, rising into place letter by letter; the letters ride a wave that
 * swells with the music and a beat sends a ripple through them; when the line is done it drifts up
 * and away like smoke.
 */
internal class AfterglowHum(private val amb: AfterglowAmbience, face: Typeface) {
    /** Whether the words are wanted now (music playing, and the horizon or a quiet stretch on screen). */
    var want = false
    var fade = 0f
        private set
    private var ph: Phrase? = null
    private var state = IDLE
    private var shown = 0
    private var beats = 0
    private var n = 0
    private var nextAt = 0L
    private var lastReveal = 0L
    private var holdUntil = 0L
    private var leaveAt = 0L
    private var x = 0f
    private var y = 0f
    private var placed = false
    private var tx = 0f
    private var ty = 0f
    private var size = 40f
    private var maxW = 600f
    private var t = 0f
    private var wave: Wave? = null
    private var title = ""
    private val bags = HashMap<String, ArrayList<String>>()
    private val rnd = Random(System.nanoTime())
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { typeface = face }

    private class Letter(val ch: String, val x: Float, val sc: Float, val up: Float)
    private class Word(val text: String) {
        var born = 0L
        var cx = 0f
        var y = 0f
        var letters: List<Letter> = emptyList()
    }
    private class Phrase(val words: List<Word>, val tone: Int) {
        var size = 0f // the size asked for (a new one lays it out again)
        var drawSize = 0f // the size it is drawn at (smaller when it had to shrink to fit)
        var maxW = 0f
        var rows = 1
        var wide = 0f
    }
    private class Wave(val at: Long, val x: Float, val s: Float)

    /** Rows the current line takes (for the room it needs). */
    val rows get() = ph?.rows ?: 1
    /** Still fading in or out, or a line is on screen (the frame rate stays up). */
    val moving get() = fade > 0f || want

    fun setSong(name: String) {
        title = cleanTitle(name)
        n = 0
    }

    /** Where the words go: centred on ([cx], [cy]), at [textSize], no wider than [width]. */
    fun place(cx: Float, cy: Float, textSize: Float, width: Float) {
        tx = cx
        ty = cy
        size = textSize
        maxW = width
    }

    /** A beat: the next word lands (every other beat when the music is quick, or at night). */
    fun beat(s: Float, now: Long, music: AfterglowMusic) {
        if (!want) return
        if (state == IDLE) {
            if (now >= nextAt) startPhrase(now, music)
            return
        }
        if (state != SINGING) return
        beats++
        val per = if (amb.mood == "night" || music.beatIv < 430f) 2 else 1
        if (beats % per == 0 && now - lastReveal > 280) reveal(now, s)
    }

    fun draw(c: Canvas, dtMs: Long, now: Long, playing: Boolean, music: AfterglowMusic) {
        val dt = dtMs / 1000f
        fade = (fade + dt * (if (want) 1.6f else -1.8f)).coerceIn(0f, 1f)
        if (!want && fade <= 0f) {
            ph = null
            state = IDLE
            nextAt = 0L
            placed = false
            return
        }
        // no beat for a while (very quiet music): begin anyway
        if (want && state == IDLE && ph == null && now >= nextAt + 1400) startPhrase(now, music)
        val calm = amb.mood == "night"
        val p = ph ?: return
        // a silence still lets the words come, slowly
        if (state == SINGING && now - lastReveal > (if (calm) 2400 else 1600)) reveal(now, 0.4f)
        if (state == HOLDING && now >= holdUntil) {
            state = LEAVING
            leaveAt = now
        }
        val leaveT = if (state == LEAVING) (now - leaveAt) / (if (calm) 2200f else 1500f) else 0f
        if (leaveT >= 1f) {
            ph = null
            state = IDLE
            nextAt = now + (if (calm) 1200 else 500)
            return
        }
        if (abs(p.size - size) > 0.5f || abs(p.maxW - maxW) > 1f) layout(p)
        if (!placed || dt == 0f) {
            x = tx; y = ty; placed = true
        } else {
            val k = min(1f, dt * 12f)
            x += (tx - x) * k
            y += (ty - y) * k
        }
        t += dt * (if (!playing) 0.2f else if (calm) 0.45f else 0.9f + 0.8f * music.mid)
        val sz = p.drawSize
        val amp = sz * (if (calm) 0.035f else 0.04f + 0.1f * music.mid)
        val wv = wave
        fun bump(lx: Float): Float {
            if (wv == null) return 0f
            val age = (now - wv.at) / 1000f
            if (age > 1.6f) return 0f
            val dd = abs(lx - wv.x) - age * sz * 9f
            val sd = sz * 0.8f
            return -sz * 0.26f * wv.s * (if (calm) 0.25f else 1f) * exp(-(dd * dd) / (2f * sd * sd)) * exp(-age * 1.8f)
        }
        // a soft light behind the words
        val glow = min(1f, (if (calm) 0.1f else 0.12f + 0.14f * music.kick) * fade * (1f - leaveT))
        amb.drawSprite(c, amb.palette[0], x, y, p.wide * 1.4f + sz * 2f, sz * (p.rows + 1.6f), (255 * glow).roundToInt())

        paint.textSize = sz
        val fm = paint.fontMetrics
        val mid = -(fm.ascent + fm.descent) / 2f // from a row's middle to its baseline
        val last = shown - 1
        for (i in 0 until shown) {
            val wd = p.words[i]
            val age = (now - wd.born) / 1000f
            val newest = i == last && state != LEAVING
            val sc = if (newest && !calm) 1f + 0.08f * music.kick else 1f
            val wx = x + wd.cx
            val wy = y + wd.y
            if (sc != 1f) {
                c.save()
                c.scale(sc, sc, wx, wy)
            }
            val col = if (newest) NEWEST else p.tone
            for ((li, L) in wd.letters.withIndex()) {
                val lt = easeOut((age - li * 0.035f) / (if (calm) 0.9f else 0.5f))
                var a = lt * fade * (if (newest) 1f else 0.8f)
                var lx = x + L.x
                var ly = wy + (1f - lt) * sz * 0.4f + amp * sin(L.x / sz * 0.55f + t * 2.1f) + bump(L.x)
                if (leaveT > 0f) {
                    val kk = easeOut(leaveT * 1.3f - (L.x / max(1f, p.wide) + 0.5f) * 0.3f)
                    a *= 1f - kk
                    ly -= kk * sz * 0.9f * L.up
                    lx += kk * sz * 0.5f * L.sc
                }
                if (a <= 0.01f) continue
                paint.color = col
                paint.alpha = (255 * min(1f, a)).roundToInt()
                c.drawText(L.ch, lx, ly + mid, paint)
            }
            if (sc != 1f) c.restore()
        }
    }

    private fun startPhrase(now: Long, music: AfterglowMusic) {
        val text = nextPhrase(music)
        val colors = amb.palette
        val p = Phrase(text.split(WS).filter { it.isNotBlank() }.map { Word(it) }, mix(colors[2 % colors.size], Color.WHITE, 0.45f))
        if (p.words.isEmpty()) return
        layout(p)
        ph = p
        shown = 0
        beats = 0
        state = SINGING
        reveal(now, 0.6f)
    }

    private fun reveal(now: Long, s: Float) {
        val p = ph ?: return
        if (shown >= p.words.size) return
        val wd = p.words[shown++]
        wd.born = now
        lastReveal = now
        wave = Wave(now, wd.cx, max(0.35f, s))
        if (shown >= p.words.size) {
            state = HOLDING
            holdUntil = now + (if (amb.mood == "night") 4200 else 2800) + 250L * p.words.size
        }
    }

    private fun nextPhrase(music: AfterglowMusic): String {
        n++
        val mood = amb.mood
        val calm = mood == "night"
        val name = title.split(' ').take(6).joinToString(" ")
        if (name.isNotEmpty() && n % 3 == 1) return name // the song's own name: first, then every third
        if (!calm && rnd.nextFloat() < 0.18f) return fromBag("hum", HUMS)
        val lively = if (music.liveliness(mood) > 0.5f) 1 else 0
        val set = PHRASES[mood] ?: PHRASES.getValue("dream")
        val next = fromBag(mood + lively, set[lively])
        // never the title again in other words (a song called Golden Hour, and the warm mood's own line)
        return if (next.equals(name, ignoreCase = true)) fromBag(mood + lively, set[lively]) else next
    }

    /** Picks from a list without repeating until all have been used. */
    private fun fromBag(key: String, list: List<String>): String {
        val bag = bags.getOrPut(key) { ArrayList() }
        if (bag.isEmpty()) bag += list.shuffled(rnd)
        return bag.removeAt(bag.size - 1)
    }

    /** Lays the words out on one line (two if they must), centred on 0, letter by letter. */
    private fun layout(p: Phrase) {
        var sz = size
        var rows: List<List<Pair<Word, Float>>> = emptyList()
        var space = 0f
        for (tries in 0 until 4) {
            paint.textSize = sz
            space = paint.measureText(" ")
            val out = ArrayList<ArrayList<Pair<Word, Float>>>()
            out += ArrayList<Pair<Word, Float>>()
            var rw = 0f
            for (wd in p.words) {
                val ww = paint.measureText(wd.text)
                if (out.last().isNotEmpty() && rw + space + ww > maxW) {
                    out += ArrayList<Pair<Word, Float>>()
                    rw = 0f
                }
                rw += (if (out.last().isNotEmpty()) space else 0f) + ww
                out.last() += wd to ww
            }
            rows = out
            val widest = out.maxOf { r -> r.sumOf { it.second.toDouble() }.toFloat() + space * (r.size - 1) }
            if (out.size <= 2 && widest <= maxW) break
            sz *= 0.86f
        }
        paint.textSize = sz
        val lh = sz * 1.18f
        var wide = 0f
        rows.forEachIndexed { ri, row ->
            val rowW = row.sumOf { it.second.toDouble() }.toFloat() + space * (row.size - 1)
            wide = max(wide, rowW)
            var rx = -rowW / 2f
            val ry = (ri - (rows.size - 1) / 2f) * lh
            for ((wd, ww) in row) {
                wd.y = ry
                wd.cx = rx + ww / 2f
                // scripts that join their letters (Devanagari, Kannada, Arabic…): a word moves as one piece
                val chars = if (JOINED.containsMatchIn(wd.text)) listOf(wd.text)
                    else wd.text.codePoints().toArray().map { String(Character.toChars(it)) }
                val sb = StringBuilder()
                wd.letters = chars.map { ch ->
                    val L = Letter(ch, rx + paint.measureText(sb.toString()), rand(-1f, 1f), rand(0.6f, 1.2f))
                    sb.append(ch)
                    L
                }
                rx += ww + space
            }
        }
        p.size = size
        p.maxW = maxW
        p.rows = rows.size
        p.wide = wide
        // the size actually used (shrunk to fit) is what is drawn
        p.drawSize = sz
    }

    private fun rand(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)

    companion object {
        private const val IDLE = 0
        private const val SINGING = 1
        private const val HOLDING = 2
        private const val LEAVING = 3
        private const val NEWEST = 0xFFFFFAF4.toInt()
        private val WS = Regex("\\s+")
        private val JOINED = Regex("[^\\u0000-\\u024f\\u1e00-\\u1eff\\u2000-\\u206f\\u2190-\\u21ff\\u266a-\\u266f]")

        /** Lines in each mood's own spirit: [calm, lively]. */
        private val PHRASES = mapOf(
            "warm" to listOf(
                listOf("golden hour", "slow burn", "stay in the light", "warm like you", "embers in the dark", "let it glow", "sunset on repeat"),
                listOf("feel the heat", "set it on fire", "turn it up", "burning bright", "move with the flame", "hotter now"),
            ),
            "cool" to listOf(
                listOf("ocean of sound", "drifting blue", "breathe it in", "deep and slow", "rain on the glass", "cold air, warm heart"),
                listOf("ride the wave", "waves keep coming", "dive right in", "let the tide rise", "blue lights on"),
            ),
            "night" to listOf(
                listOf("under the stars", "quiet now", "close your eyes", "the night is soft", "stay a while", "moonlight", "slow and low"),
                listOf("city lights", "out in the dark", "midnight drive", "still awake"),
            ),
            "dream" to listOf(
                listOf("float away", "lost in the haze", "pink skies", "somewhere far", "soft and slow", "half asleep", "drift with me"),
                listOf("dance in the clouds", "higher and higher", "spin around", "daydreaming", "light as air"),
            ),
            "neon" to listOf(
                listOf("electric", "glow in the dark", "lights down low", "static love", "wired"),
                listOf("feel the bass", "lights up", "don't stop", "louder", "move with me", "all night long"),
            ),
        )
        private val HUMS = listOf("ooh", "mm mm", "la la la", "oh oh oh", "na na na", "ah")

        /** The title without "(feat. …)", "[Remastered]" or " - Remastered 2011". */
        fun cleanTitle(s: String): String = s
            .replace(Regex("\\s*[(\\[].*?[)\\]]"), "")
            .replace(Regex("\\s+-\\s+.*$"), "")
            .replace(WS, " ")
            .trim()

        private fun easeOut(v: Float): Float = 1f - (1f - v.coerceIn(0f, 1f)).pow(3)

        private fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }
    }
}
