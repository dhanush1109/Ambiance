package com.ambiance.hycross.afterglow

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Afterglow's ambience: the song's mood, its particles and its beats. Each beat it shows also
 * lifts the cabin's lights ([AfterglowLights]); [AfterglowConductor] uses it for that alone, and
 * never draws it.
 *
 * - The cover (or, without one, the song itself) gives a mood: warm (fire), cool (ocean), night
 *   (space), dream (haze) or neon (rave). Its colour is cast over the song's colours ([tint]) and
 *   gives the backdrop ([backdrop]), so the mood reads at a glance.
 * - Particles of the mood's own kind drift over the background: embers, bubbles, stars, soft
 *   lights, sparks.
 * - Each sung word is a beat ([beat]), a new line a strong one: embers burst up (warm), rings
 *   spread (cool), beams flare and sparks fly out (neon), the lights swell (dream). Busier lines
 *   run faster ([setEnergy]).
 * - The whole song's pace ([setPace], from how fast it is sung): a slow song gets a quiet show of
 *   little lights that twinkle and glint with the words, with fewer, slower particles and gentler
 *   beats; a fast one gets the full show.
 * - Night stays calm (fast motion there gave the owner a headache): a slow drift, a slow twinkle,
 *   the stars glimmering a little with the singing, a faint shooting star now and then.
 *
 * Gentle, since the driver sees it from the corner of an eye: few particles, a soft glow on the beat and never a flash. Nothing jumps to bright: a beat raises a target
 * and the light follows it, rising over about an eighth of a second and fading over half of one.
 */
internal class AfterglowAmbience(private val source: AfterglowLights.Source) {
    var mood = "dream"
        private set
    /** The mood's dark backdrop, under the cover. */
    var backdrop = MOODS.getValue("dream").bg
        private set

    private var colors = intArrayOf(0xFFE24B66.toInt(), 0xFFC43D7A.toInt(), 0xFFF0788C.toInt(), 0xFF6B2048.toInt())
    private val rnd = Random(System.nanoTime())
    private val parts = ArrayList<Part>()
    private val bursts = ArrayList<Burst>()
    private val ripples = ArrayList<Ripple>()
    private var shooting: Shooting? = null
    private var nextShootAt = 0L
    private var w = 0
    private var h = 0
    private var dens = 1f

    private var beatLevel = 0f
    private var energy = 0.3f
    private var lastBeatAt = -1_000_000L
    // where the beat effects start: the middle, or where the sound broke through the horizon
    private var fxX = -1f
    private var fxY = -1f
    private var horizonOn = false
    private var swell = 1f
    private var flash = 0f
    // the song's pace, 0 (slow: little lights) to 1 (fast: the full show); paceNow follows it softly
    private var pace = 0.5f
    private var paceNow = 0.5f
    private val little = ArrayList<Little>()
    // the targets the beat raises; beatLevel, flash and swell follow them softly (see [follow])
    private var pulse = 0f
    private var flashTo = 0f
    private var swellTo = 1f
    private var glimmer = 0f

    /**
     * What is drawn behind the lyrics ([AfterglowDesigns]). Every design has the song's colours and
     * its beats; only the full mix has the mood's particles. The cabin's lights are the same in all.
     */
    var design = AfterglowDesigns.ALL
        set(value) {
            if (field == value) return
            field = value
            designIn = 0f
        }
    private var designIn = 1f    // a new design fades in
    private var clock = 0f       // its own time: it flows faster on busy lines, and never jumps
    private var auroraPulse = 0f // the aurora flares with the singing, and settles slowly
    private var auroraLift = 0f
    private val dust = ArrayList<Dust>()
    private var galaxy: List<Star> = emptyList()
    private var galaxyKey = ""
    private val rays = HashMap<Int, Bitmap>()
    private val path = Path()
    private val softPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    private val sprites = HashMap<Int, Bitmap>()
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { xfermode = add }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; xfermode = add }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) }
    private val dst = RectF()

    private class Part(
        val kind: Int, var x: Float, var y: Float, val r: Float, val vx: Float, val vy: Float,
        val a: Float, val ph: Float, val sw: Float, var c: Int, var f: Float = 1f,
    )

    /** One of the little lights a slow song gets; [k] is its place in line as their number grows. */
    private class Little(
        var x: Float, var y: Float, val r: Float, val vx: Float, val vy: Float,
        val ph: Float, val sp: Float, val a: Float, val k: Float, var glint: Float, val c: Int,
    )
    private class Burst(var x: Float, var y: Float, val vx: Float, var vy: Float, val r: Float, val a: Float, val c: Int, var life: Float, val max: Float)
    private class Ripple(val x: Float, val y: Float, var r: Float, var a: Float, var life: Float = 0f)
    private class Shooting(var x: Float, var y: Float, val vx: Float, val vy: Float, var life: Float)

    private class Dust(var x: Float, var y: Float, val r: Float, val vx: Float, val vy: Float, val ph: Float)
    /** In the galaxy: angle, distance from the middle (0–1), size, strength, phase. */
    private class Star(val a: Float, val d: Float, val r: Float, val al: Float, val ph: Float, val c: Int, val cloud: Boolean)

    /** The cover's (or song's) colours: what the mood is read from. */
    class Analysis(val accent: Int, val avg: Int, val dark: Float)

    /**
     * Sets the song's mood from [a] and returns [vivid] cast in the mood's colour, for the
     * background pools, the edge light and the sung words.
     */
    fun setPalette(a: Analysis, vivid: IntArray): IntArray {
        val next = moodOf(a.accent, a.avg, a.dark)
        val m = MOODS.getValue(next)
        val k = floatArrayOf(1f, 0.8f, 0.6f, 0.5f)
        val tinted = IntArray(vivid.size) { mix(vivid[it], m.tint, m.mix * k[min(it, 3)]) }
        colors = IntArray(4) { tinted[it % tinted.size] }
        backdrop = m.bg
        for (b in sprites.values) b.recycle()
        sprites.clear()
        for (b in rays.values) b.recycle()
        rays.clear()
        if (next != mood) {
            mood = next
            shooting = null
            bursts.clear()
            ripples.clear()
            parts.clear()
        } else {
            for (p in parts) p.c = if (p.kind == STAR) pick(intArrayOf(Color.WHITE, Color.WHITE, colors[2], colors[0])) else pick(colors)
        }
        return tinted
    }

    /** The song's colours, cast in the mood's (for the sound horizon and Afterglow's own words). */
    internal val palette: IntArray get() = colors

    /** How busy the current line is, 0–1 (words a second ÷ 4). */
    fun setEnergy(e: Float) {
        energy = e.coerceIn(0f, 1f)
    }

    /** Where no words set it, the music does: [e] followed softly, over about half a second. */
    fun easeEnergy(e: Float, dt: Float) {
        energy += (e.coerceIn(0f, 1f) - energy) * min(1f, dt * 2f)
    }

    /** The sound horizon is on screen, last broken through at ([x], [y]): the beat effects start
     *  there, and the cool mood leaves its rings to the horizon's own swells. */
    fun centre(on: Boolean, x: Float, y: Float) {
        horizonOn = on
        fxX = if (on) x else -1f
        fxY = if (on) y else -1f
    }

    /** The whole song's pace, 0 (slow) to 1 (fast). */
    fun setPace(p: Float) {
        pace = if (p.isNaN()) 0.5f else p.coerceIn(0f, 1f)
        if (w == 0) paceNow = pace // not drawn: nothing eases it
    }

    /** A word was sung (0.55) or a new line began (1). */
    fun beat(strength: Float, now: Long) {
        var s = strength.coerceIn(0f, 1f)
        if (now - lastBeatAt < 350) s = min(s, 0.45f) // the glow never peaks more than about three times a second
        lastBeatAt = now
        // a slow song: one little light glints, and the beat itself is gentler
        if (little.isNotEmpty() && paceNow < 0.85f && design == AfterglowDesigns.ALL) {
            val lit = max(1, (little.size * (1f - paceNow)).roundToInt())
            val l = little[(Math.random() * lit).toInt().coerceIn(0, little.size - 1)]
            l.glint = min(1f, l.glint + 0.5f + 0.5f * s)
        }
        s *= 0.45f + 0.55f * paceNow
        pulse = max(pulse, s)
        AfterglowLights.beat(s, source) // Music Sync: the cabin's lights lift with the glow
        if (w == 0) return // nothing drawn yet, or ever
        // the other designs swell their own light; only the full mix throws particles (night only glimmers)
        if (design == AfterglowDesigns.AURORA && mood != "night") auroraPulse = max(auroraPulse, s)
        if (design != AfterglowDesigns.ALL && mood != "night") return
        val cx = if (fxX >= 0f) fxX else w / 2f
        val cy = if (fxY >= 0f) fxY else h * 0.46f
        when (mood) {
            "warm" -> repeat((5 + 12 * s).roundToInt()) {
                if (bursts.size < 140) bursts += Burst(
                    rand(w * 0.15f, w * 0.85f), h + rand(0f, 30f) * dens, rand(-30f, 30f) * dens,
                    -rand(180f, 340f) * (0.6f + s * 0.6f) * dens, rand(1.4f, 3.4f) * dens, rand(0.6f, 1f),
                    pick(intArrayOf(colors[0], colors[2], 0xFFFFD59A.toInt(), 0xFFFFB36B.toInt())), 0f, rand(1.1f, 2f),
                )
            }
            "cool" -> if (!horizonOn && ripples.size < 5) ripples += Ripple(cx, cy, 8f * dens, 0.42f * s + 0.08f)
            "night" -> glimmer = min(1f, glimmer + 0.12f * s)
            "neon" -> {
                flashTo = max(flashTo, s)
                repeat((4 + 7 * s).roundToInt()) {
                    if (bursts.size < 140) {
                        val ang = rand(0f, TAU)
                        val sp = rand(160f, 420f) * (0.5f + s) * dens
                        bursts += Burst(cx, cy, cos(ang) * sp, sin(ang) * sp, rand(1f, 2.2f) * dens, 1f, pick(colors), 0f, rand(0.5f, 0.9f))
                    }
                }
            }
            else -> swellTo = max(swellTo, 1f + 0.4f * s)
        }
    }

    /**
     * Into the small background bitmap (scaled up later, so it is cheap and soft): the beat's glow
     * from the middle. Never at night.
     */
    fun drawGlow(cv: Canvas, bw: Int, bh: Int) {
        if (mood == "night" || beatLevel <= 0.02f || design != AfterglowDesigns.ALL) return
        val c = colors[0]
        glowPaint.shader = RadialGradient(
            bw / 2f, bh * 0.46f, max(bw, bh) * 0.75f,
            intArrayOf(withAlpha(c, (255 * 0.14f * beatLevel).roundToInt()), withAlpha(c, 0)), null, Shader.TileMode.CLAMP,
        )
        cv.drawRect(0f, 0f, bw.toFloat(), bh.toFloat(), glowPaint)
    }

    /**
     * Particles and beat effects over the background, under the lyrics. [dtMs] 0 holds everything
     * still (paused, or reduced motion). Where no words time the beat, [AfterglowMusic] does.
     */
    fun draw(c: Canvas, width: Int, height: Int, dtMs: Long, now: Long, playing: Boolean, density: Float) {
        if (width != w || height != h || density != dens) {
            w = width
            h = height
            dens = density
            parts.clear()
            little.clear()
        }
        val dt = dtMs / 1000f
        designIn = min(1f, designIn + dt * 1.6f)
        beatLevel = follow(beatLevel, pulse, dt)
        auroraLift = follow(auroraLift, auroraPulse, dt)
        auroraPulse *= exp(-dt * 2.2f)
        flash = follow(flash, flashTo, dt)
        swell = follow(swell, swellTo, dt)
        val calm = mood == "night"
        paceNow += (pace - paceNow) * min(1f, dt * 0.6f)
        // slow songs drift slowly and their busy lines only nudge it; fast songs run and kick
        val speed = if (!playing) 0f else if (calm) 0.55f
            else (0.6f + 0.5f * paceNow) * (1f + (energy * 1.4f + beatLevel * 1.1f) * (0.35f + 0.65f * paceNow))
        val t = now / 1000f
        clock += dt * when (design) {
            AfterglowDesigns.GLOW -> if (!playing) 0.08f else if (calm) 0.15f else 0.45f + energy * 0.6f
            AfterglowDesigns.AURORA -> if (!playing) 0.05f else if (calm) 0.12f else 0.35f + energy * 0.5f
            AfterglowDesigns.WAVES -> if (!playing) 0.1f else if (calm) 0.35f else 0.9f + energy * 1.2f
            AfterglowDesigns.GALAXY -> if (!playing) 0.01f else if (calm) 0.04f else 0.07f + energy * 0.06f
            else -> 0f
        }
        when (design) {
            AfterglowDesigns.GLOW -> drawDust(c, t, dt)
            AfterglowDesigns.WAVES -> drawWaves(c, glow = false)
            AfterglowDesigns.GALAXY -> drawStars(c, t)
        }

        // new particles fade in and extra ones fade out as the pace changes (never popping)
        val n = wanted()
        while (parts.size < n) parts += spawn(true).also { it.f = 0f }
        for (i in parts.indices) {
            val p = parts[i]
            p.f = if (i < n) min(1f, p.f + dt * 1.2f) else p.f - dt * 1.2f
        }
        while (parts.size > n && parts[parts.size - 1].f <= 0f) parts.removeAt(parts.size - 1)

        for (i in parts.indices) {
            val p = parts[i]
            p.y += p.vy * dt * speed
            p.x += (p.vx + sin(t * 0.7f + p.ph) * p.sw * 0.12f) * dt * speed
            if (p.kind == STAR) {
                if (p.x > w + 4 * dens) p.x = -4 * dens
            } else if (p.y < -60 * dens || p.x < -80 * dens || p.x > w + 80 * dens) {
                parts[i] = spawn(false)
                continue
            }
            var alpha = p.a
            when (p.kind) {
                EMBER -> alpha *= 0.65f + 0.35f * sin(t * 9f + p.ph * 3f)
                SPARK -> alpha *= 0.65f + 0.35f * sin(t * 14f + p.ph * 3f)
                // a slow twinkle (a full breath every 6–10 s), a touch brighter with the singing
                STAR -> alpha *= (0.6f + 0.4f * sin(t * (0.6f + p.ph * 0.07f) + p.ph)) * (1f + 0.35f * glimmer)
            }
            // fade in from the bottom edge and out towards the top
            if (p.kind != STAR) alpha *= min(1f, (h - p.y) / (120f * dens) + 0.2f) * min(1f, p.y / (h * 0.35f))
            alpha *= max(0f, p.f)
            if (alpha <= 0.004f) continue
            val al = (255 * min(1f, alpha)).roundToInt()
            if (p.kind == BUBBLE) {
                strokePaint.shader = null
                strokePaint.color = p.c
                strokePaint.alpha = al
                strokePaint.strokeWidth = dens
                c.drawCircle(p.x, p.y, p.r, strokePaint)
            } else {
                val size = when (p.kind) {
                    EMBER, SPARK -> p.r * 6f
                    STAR -> p.r * 5f
                    else -> p.r * 2f * swell
                }
                drawSprite(c, p.c, p.x, p.y, size, al)
            }
        }

        // little lights: the slower the song, the more of them; each breathes on and off softly and
        // floats up a little, and a sung word makes one glint
        val amount = if (design != AfterglowDesigns.ALL) 0f else (1f - paceNow) * (if (calm) 0.5f else 1f)
        if (little.size != 40) {
            little.clear()
            repeat(40) { i ->
                little += Little(
                    rand(0f, w.toFloat()), rand(0f, h.toFloat()), rand(1f, 2.6f) * dens, rand(-3f, 3f) * dens,
                    -rand(1.5f, 6f) * dens, rand(0f, TAU), rand(1f, 2.6f), rand(0.45f, 0.9f), i / 40f, 0f,
                    if (Math.random() < 0.35) 0xFFFFF4DC.toInt() else pick(colors),
                )
            }
        }
        for (l in little) {
            val on = ((amount - l.k) * 6f).coerceIn(0f, 1f)
            l.glint *= exp(-dt * 1.6f)
            if (on <= 0f) continue
            l.x += l.vx * dt
            l.y += l.vy * dt
            if (l.y < -10f * dens) { l.y = h + 10f * dens; l.x = rand(0f, w.toFloat()) }
            if (l.x < -10f * dens) l.x = w + 10f * dens
            if (l.x > w + 10f * dens) l.x = -10f * dens
            val breath = sin(t * l.sp + l.ph)
            val alpha = l.a * on * (0.15f + 0.85f * breath * breath) * (1f + 0.8f * l.glint)
            if (alpha <= 0.01f) continue
            drawSprite(c, l.c, l.x, l.y, l.r * 6f * (1f + 0.5f * l.glint), (255 * min(1f, alpha)).roundToInt())
        }

        // thrown by beats: embers (warm) and sparks (neon), with a little gravity so they arc
        val bi = bursts.iterator()
        while (bi.hasNext()) {
            val q = bi.next()
            q.life += dt
            if (q.life >= q.max) { bi.remove(); continue }
            q.x += q.vx * dt
            q.y += q.vy * dt
            q.vy += 40f * dens * dt
            drawSprite(c, q.c, q.x, q.y, q.r * 6f, (255 * min(1f, q.a * (1f - q.life / q.max))).roundToInt())
        }

        // cool: rings spreading from the middle
        val ri = ripples.iterator()
        while (ri.hasNext()) {
            val rp = ri.next()
            rp.r += dt * max(w, h) * 0.5f
            rp.a -= dt * 0.32f
            rp.life += dt
            if (rp.a <= 0f) { ri.remove(); continue }
            val fadeIn = min(1f, rp.life / 0.25f) // each ring fades in rather than appearing at full strength
            strokePaint.shader = null
            strokePaint.color = colors[2]
            strokePaint.alpha = (255 * rp.a * fadeIn).roundToInt()
            strokePaint.strokeWidth = 2f * dens
            c.drawCircle(rp.x, rp.y, rp.r, strokePaint)
            strokePaint.alpha = (255 * rp.a * 0.5f * fadeIn).roundToInt()
            strokePaint.strokeWidth = dens
            c.drawCircle(rp.x, rp.y, rp.r * 0.82f, strokePaint)
        }

        // neon: four beams sweeping up from the bottom, flaring on beats
        if (mood == "neon" && playing && design == AfterglowDesigns.ALL) {
            val feet = floatArrayOf(0.12f, 0.37f, 0.63f, 0.88f)
            for (i in feet.indices) {
                val fx0 = w * feet[i]
                val fy0 = h + 10f * dens
                val ang = -PI.toFloat() / 2f + sin(t * (0.7f + i * 0.13f) + i * 1.7f) * 0.5f
                val ex = fx0 + cos(ang) * h * 1.25f
                val ey = fy0 + sin(ang) * h * 1.25f
                val col = colors[i % colors.size]
                strokePaint.shader = LinearGradient(
                    fx0, fy0, ex, ey,
                    withAlpha(col, (255 * (0.08f + 0.24f * flash)).roundToInt()), withAlpha(col, 0), Shader.TileMode.CLAMP,
                )
                strokePaint.alpha = 255
                strokePaint.strokeWidth = (2f + 6f * flash) * dens
                c.drawLine(fx0, fy0, ex, ey, strokePaint)
            }
            strokePaint.shader = null
        }

        // night: a slow, faint shooting star once in a while (never set off by the singing)
        if (mood == "night" && playing && dt > 0f && (design == AfterglowDesigns.ALL || design == AfterglowDesigns.GALAXY)) {
            if (shooting == null && now > nextShootAt) {
                shooting = Shooting(rand(w * 0.1f, w * 0.7f), rand(h * 0.05f, h * 0.3f), rand(200f, 290f) * dens, rand(60f, 110f) * dens, 0f)
                nextShootAt = now + rand(15000f, 30000f).toLong()
            }
            shooting?.let { s ->
                s.life += dt
                s.x += s.vx * dt
                s.y += s.vy * dt
                val a = max(0f, sin(PI.toFloat() * min(1f, s.life / 1.6f)))
                strokePaint.shader = LinearGradient(
                    s.x, s.y, s.x - s.vx * 0.18f, s.y - s.vy * 0.18f,
                    withAlpha(Color.WHITE, (255 * 0.55f * a).roundToInt()), withAlpha(Color.WHITE, 0), Shader.TileMode.CLAMP,
                )
                strokePaint.alpha = 255
                strokePaint.strokeWidth = 1.6f * dens
                c.drawLine(s.x, s.y, s.x - s.vx * 0.18f, s.y - s.vy * 0.18f, strokePaint)
                strokePaint.shader = null
                if (s.life >= 1.6f) shooting = null
            }
        }

        // the beat's targets settle back; night's glimmer over a few seconds
        pulse *= exp(-dt * 3.5f)
        flashTo *= exp(-dt * 4f)
        swellTo = 1f + (swellTo - 1f) * exp(-dt * 3f)
        glimmer *= exp(-dt * 0.8f)
    }

    /** Eases [v] toward [to]: up over about an eighth of a second, down over about a quarter. */
    private fun follow(v: Float, to: Float, dt: Float) = v + (to - v) * min(1f, dt * (if (to > v) 8f else 4f))

    // ---- the designs -----------------------------------------------------------

    /** How strongly the singing lifts a design's light, 0–1 (night: barely). */
    private fun lift() = when {
        mood == "night" -> 0.5f * glimmer
        design == AfterglowDesigns.AURORA -> auroraLift
        else -> beatLevel
    }

    /**
     * The soft part of the design (beams, curtains, haze), into the small background bitmap, which is
     * scaled up afterwards anyway: at the screen's own size it would be too much for the car's
     * software canvas. The fine part (dust, lines, stars) is [draw]'s, at full size.
     */
    fun drawSoft(cv: Canvas, bw: Int, bh: Int, now: Long) {
        if (w == 0 || h == 0) return
        softPaint.xfermode = add
        cv.save()
        cv.scale(bw / w.toFloat(), bh / h.toFloat()) // drawn in the screen's own measures
        when (design) {
            AfterglowDesigns.GLOW -> drawBeams(cv, now / 1000f)
            AfterglowDesigns.AURORA -> drawAurora(cv, 2f * w / bw)
            AfterglowDesigns.WAVES -> drawWaves(cv, glow = true)
            AfterglowDesigns.GALAXY -> drawCore(cv)
        }
        cv.restore()
        softPaint.shader = null
    }

    private fun a255(a: Float) = (255 * a * designIn).roundToInt().coerceIn(0, 255)

    private fun beamX(i: Int) = w * (0.1f + i * 0.2f)
    private fun beamAngle(i: Int) = PI.toFloat() / 2f + sin(clock * (0.8f + i * 0.17f) + i * 1.9f) * 0.55f
    private fun beamSpread(i: Int) = 0.12f + 0.03f * sin(clock * 0.9f + i)

    /** Glow: five soft beams from above sweep and cross, and a halo breathes behind the lyrics. */
    private fun drawBeams(cv: Canvas, t: Float) {
        val up = lift()
        val len = h * 1.3f
        val sy = -h * 0.03f
        softPaint.style = Paint.Style.FILL
        for (i in 0 until 5) {
            val sx = beamX(i)
            val ang = beamAngle(i)
            val spread = beamSpread(i)
            val col = colors[i % 4]
            val a = (if (mood == "night") 0.09f else 0.13f) + 0.12f * up
            for (k in 0 until 3) { // three cones, one in another: soft edges, a brighter core
                val sp = spread * (1f - k * 0.3f)
                softPaint.shader = LinearGradient(
                    sx, sy, sx + cos(ang) * len, sy + sin(ang) * len,
                    withAlpha(col, a255(a * (0.8f + k * 0.4f))), withAlpha(col, 0), Shader.TileMode.CLAMP,
                )
                path.rewind()
                path.moveTo(sx, sy)
                path.lineTo(sx + cos(ang - sp) * len, sy + sin(ang - sp) * len)
                path.lineTo(sx + cos(ang + sp) * len, sy + sin(ang + sp) * len)
                path.close()
                cv.drawPath(path, softPaint)
            }
        }
        val hy = h * 0.46f
        softPaint.shader = RadialGradient(
            w / 2f, hy, min(w, h) * (0.55f + 0.08f * up),
            withAlpha(colors[0], a255(0.1f + 0.06f * sin(t * 0.9f) + 0.1f * up)), withAlpha(colors[0], 0), Shader.TileMode.CLAMP,
        )
        cv.drawRect(0f, 0f, w.toFloat(), h.toFloat(), softPaint)
    }

    /** Glow: the lamps at the top edge, and dust in the air that sparkles where a beam passes. */
    private fun drawDust(c: Canvas, t: Float, dt: Float) {
        val up = lift()
        for (i in 0 until 5) drawSprite(c, colors[i % 4], beamX(i), 0f, 72f * dens, a255(min(1f, 0.45f + 0.35f * up)))
        if (dust.isEmpty()) repeat(70) {
            dust += Dust(rnd.nextFloat(), rnd.nextFloat(), rand(0.6f, 1.8f), rand(-7f, 7f), rand(-5f, 5f), rand(0f, TAU))
        }
        for (d in dust) { // placed as shares of the screen, so turning the phone keeps them
            d.x = (d.x + d.vx * dens * dt / w + 1f) % 1f
            d.y = (d.y + d.vy * dens * dt / h + 1f) % 1f
            val x = d.x * w
            val y = d.y * h
            var lit = 0f
            var col = colors[0]
            for (i in 0 until 5) {
                val off = abs(atan2(y + h * 0.03f, x - beamX(i)) - beamAngle(i)) / beamSpread(i)
                if (1f - off > lit) {
                    lit = 1f - off
                    col = colors[i % 4]
                }
            }
            if (lit > 0.02f) drawSprite(c, col, x, y, d.r * 5f * dens, a255(min(1f, lit * (0.55f + 0.45f * sin(t * 2f + d.ph)))))
        }
    }

    /**
     * Aurora: three curtains across the sky, of thin rays that fade upward and shimmer, brightest at
     * the foot. The rays stand [step] apart: whole pixels of the small bitmap, or they show as stripes.
     */
    private fun drawAurora(cv: Canvas, step: Float) {
        val up = lift()
        softPaint.shader = null
        for (i in 0 until 3) {
            val base = h * (0.24f + i * 0.1f)
            val amp = h * (0.05f + 0.02f * i)
            val tall = h * (0.26f + 0.06f * sin(clock * 0.7f + i)) * (1f + 0.3f * up)
            val a = (if (mood == "night") 0.26f else 0.34f) + 0.4f * up
            val ray = ray(colors[i])
            var x = -step
            while (x <= w) {
                val u = x / w
                val y = base + sin(u * 5.2f + clock * (1f + i * 0.3f) + i * 1.7f) * amp +
                    sin(u * 11.3f - clock * 1.6f + i) * amp * 0.35f
                val len = tall * (0.65f + 0.35f * sin(u * 17f + clock * 2.1f + i * 2f))
                // brighter and dimmer streaks drift along it; each ray overlaps the next, so they blend
                val shine = 0.55f + 0.45f * abs(sin(u * 23f + clock * 2.4f + i * 5f) * sin(u * 9f - clock * 1.1f + i))
                softPaint.alpha = a255(min(1f, a * shine * 0.62f))
                dst.set(x - step * 1.5f, y - len, x + step * 1.5f, y + 6f * dens)
                cv.drawBitmap(ray, null, dst, softPaint)
                x += step
            }
        }
        softPaint.alpha = 255
    }

    /** One aurora ray: clear at the top, brightening down to a glowing foot, soft at its sides. Made once per colour. */
    private fun ray(col: Int): Bitmap = rays.getOrPut(col) {
        val rw = 16
        val rh = 128
        Bitmap.createBitmap(rw, rh, Bitmap.Config.ARGB_8888).also { b ->
            val r = Color.red(col)
            val g = Color.green(col)
            val bl = Color.blue(col)
            val px = IntArray(rw * rh)
            for (y in 0 until rh) {
                val v = y / (rh - 1f)
                val a = when {
                    v < 0.6f -> 0.35f * v / 0.6f
                    v < 0.93f -> 0.35f + 0.65f * (v - 0.6f) / 0.33f
                    else -> (1f - v) / 0.07f
                }
                val hot = (60 * ((v - 0.6f) / 0.33f).coerceIn(0f, 1f)).roundToInt()
                for (x in 0 until rw) {
                    val side = 1f - abs(2f * (x + 0.5f) / rw - 1f)
                    px[y * rw + x] = Color.argb((255 * a * side).roundToInt().coerceIn(0, 255), min(255, r + hot), min(255, g + hot), min(255, bl + hot))
                }
            }
            b.setPixels(px, 0, rw, 0, 0, rw, rh)
        }
    }

    /**
     * Waves: lines of sound flowing along the lower screen, quiet at the edges, taller when the
     * singing is busy. [glow]: their wide faint light and what they cast below; else the lines.
     */
    private fun drawWaves(c: Canvas, glow: Boolean) {
        val up = lift()
        val calm = mood == "night"
        val cy = h * 0.74f
        val step = max(3f * dens, w / 120f)
        val p = if (glow) softPaint else strokePaint
        p.shader = null
        p.style = Paint.Style.STROKE
        for (i in 0 until 5) {
            val amp = h * (0.035f + 0.05f * (if (calm) 0.3f else energy) + 0.05f * up) * (1f - i * 0.12f)
            val freq = PI.toFloat() * (2.2f + i * 0.7f)
            val ph = clock * (1f + i * 0.25f) + i * 1.3f
            path.rewind()
            var x = 0f
            while (x <= w + step) {
                val u = x / w
                val y = cy + sin(PI.toFloat() * min(1f, u)) * amp * (sin(u * freq + ph) + 0.35f * sin(u * freq * 2.3f - ph * 1.4f))
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += step
            }
            p.color = colors[i % 4]
            p.alpha = a255(if (glow) 0.12f + 0.1f * up else 0.5f + 0.3f * up)
            p.strokeWidth = (if (glow) 14f else 1.8f) * dens
            c.drawPath(path, p)
        }
        if (!glow) return
        p.style = Paint.Style.FILL
        p.alpha = 255
        val top = cy - h * 0.08f
        p.shader = LinearGradient(
            0f, top, 0f, h.toFloat(),
            intArrayOf(withAlpha(colors[0], 0), withAlpha(colors[0], a255(0.09f + 0.07f * up)), withAlpha(colors[0], 0)),
            null, Shader.TileMode.CLAMP,
        )
        c.drawRect(0f, top, w.toFloat(), h.toFloat(), p)
    }

    // The galaxy: three arms winding out from a soft core above the lyrics, seen at a tilt, the inner
    // stars turning faster; clouds of the song's colours lie along the arms. Slow in every mood.
    private val galaxyR get() = max(w * 0.42f, h * 0.5f)
    private fun starX(s: Star) = w / 2f + cos(s.a + clock * (1.4f - s.d * 0.9f)) * s.d * galaxyR
    private fun starY(s: Star) = h * 0.4f + sin(s.a + clock * (1.4f - s.d * 0.9f)) * s.d * galaxyR * 0.45f

    private fun stars(): List<Star> {
        val key = colors.joinToString()
        if (key == galaxyKey) return galaxy
        galaxyKey = key
        fun arm(i: Int, d: Float, spread: Float) = (i % 3) * (TAU / 3f) + d * 4.6f + rand(-spread, spread) * (1f - d * 0.4f)
        galaxy = List(300) { i ->
            val d = rnd.nextFloat().pow(1.25f)
            Star(arm(i, d, 0.24f), 0.03f + d * 0.97f, rand(0.8f, 2.4f) * (1.25f - d * 0.5f), rand(0.45f, 1f), rand(0f, TAU),
                if (rnd.nextFloat() < 0.4f) Color.WHITE else pick(colors), false)
        } + List(42) { i ->
            val d = 0.12f + rnd.nextFloat() * 0.8f
            Star(arm(i, d, 0.12f), d, rand(14f, 26f), rand(0.09f, 0.16f), rand(0f, TAU), colors[i % 3], true)
        }
        return galaxy
    }

    private fun drawCore(cv: Canvas) {
        val up = lift()
        val r = galaxyR * 0.42f
        cv.save()
        cv.translate(w / 2f, h * 0.4f)
        cv.scale(1f, 0.45f)
        softPaint.style = Paint.Style.FILL
        softPaint.alpha = 255
        softPaint.shader = RadialGradient(0f, 0f, r, withAlpha(colors[2], a255(0.36f + 0.1f * up)), withAlpha(colors[2], 0), Shader.TileMode.CLAMP)
        cv.drawRect(-r, -r, r, r, softPaint)
        cv.restore()
        for (s in stars()) if (s.cloud) {
            drawSprite(cv, s.c, starX(s), starY(s), s.r * galaxyR * 0.012f, a255(min(1f, s.al * (0.8f + 0.45f * up))))
        }
    }

    private fun drawStars(c: Canvas, t: Float) {
        val up = lift()
        for (s in stars()) if (!s.cloud) {
            val twinkle = 0.6f + 0.4f * sin(t * (0.5f + s.ph * 0.1f) + s.ph)
            drawSprite(c, s.c, starX(s), starY(s), s.r * 5f * dens, a255(min(1f, s.al * twinkle * (0.8f + 0.45f * up))))
        }
    }

    // ---- particles ------------------------------------------------------------

    private fun wanted(): Int {
        if (design != AfterglowDesigns.ALL) return 0
        val area = (w / dens) * (h / dens) / (400f * 800f)
        val base = when (mood) { "warm" -> 70; "cool" -> 46; "night" -> 120; "neon" -> 64; else -> 30 }
        val byPace = if (mood == "night") 1f else 0.45f + 0.85f * paceNow // slow songs: fewer
        return (base * area.coerceIn(0.6f, 1.8f) * 0.75f * byPace).roundToInt()
    }

    private fun spawn(fresh: Boolean): Part {
        val y = if (fresh) rand(0f, h.toFloat()) else h + 20f * dens
        val d = dens
        return when (mood) {
            "warm" -> Part(EMBER, rand(0f, w.toFloat()), y, rand(1.2f, 3.2f) * d, rand(-6f, 6f) * d, -rand(22f, 58f) * d,
                rand(0.5f, 0.95f), rand(0f, TAU), rand(8f, 22f) * d, pick(intArrayOf(colors[0], colors[2], 0xFFFFD59A.toInt(), 0xFFFFB36B.toInt())))
            "cool" -> if (rnd.nextFloat() < 0.6f)
                Part(BUBBLE, rand(0f, w.toFloat()), y, rand(3f, 11f) * d, 0f, -rand(10f, 26f) * d, rand(0.18f, 0.4f), rand(0f, TAU), rand(6f, 16f) * d, pick(colors))
            else
                Part(BOKEH, rand(0f, w.toFloat()), y, rand(10f, 30f) * d, rand(-3f, 3f) * d, -rand(5f, 12f) * d, rand(0.06f, 0.16f), rand(0f, TAU), rand(10f, 24f) * d, pick(colors))
            "night" -> Part(STAR, rand(0f, w.toFloat()), rand(0f, h.toFloat()), rand(0.5f, 1.7f) * d, rand(1.5f, 5f) * d, 0f,
                rand(0.35f, 0.9f), rand(0f, TAU), 0f, pick(intArrayOf(Color.WHITE, Color.WHITE, colors[2], colors[0])))
            "neon" -> Part(SPARK, rand(0f, w.toFloat()), y, rand(1f, 2.4f) * d, rand(-40f, 40f) * d, -rand(50f, 130f) * d,
                rand(0.55f, 1f), rand(0f, TAU), rand(4f, 12f) * d, pick(colors))
            else -> Part(BOKEH, rand(0f, w.toFloat()), y, rand(12f, 46f) * d, rand(-4f, 4f) * d, -rand(5f, 15f) * d,
                rand(0.06f, 0.17f), rand(0f, TAU), rand(12f, 30f) * d, pick(colors))
        }
    }

    /** A soft round light in one colour, made once and reused for every particle of it. */
    internal fun drawSprite(c: Canvas, col: Int, x: Float, y: Float, size: Float, alpha: Int) =
        drawSprite(c, col, x, y, size, size, alpha)

    /** The same light stretched to [sw] × [sh], centred on ([x], [y]). */
    internal fun drawSprite(c: Canvas, col: Int, x: Float, y: Float, sw: Float, sh: Float, alpha: Int) {
        if (alpha <= 0 || sw <= 0f || sh <= 0f) return
        val bmp = sprites.getOrPut(col) {
            Bitmap.createBitmap(SPRITE_PX, SPRITE_PX, Bitmap.Config.ARGB_8888).also { b ->
                val half = SPRITE_PX / 2f
                Canvas(b).drawRect(0f, 0f, SPRITE_PX.toFloat(), SPRITE_PX.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        half, half, half,
                        intArrayOf(withAlpha(col, 255), withAlpha(col, 140), withAlpha(col, 0)),
                        floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP,
                    )
                })
            }
        }
        dst.set(x - sw / 2f, y - sh / 2f, x + sw / 2f, y + sh / 2f)
        spritePaint.alpha = alpha.coerceIn(0, 255)
        c.drawBitmap(bmp, null, dst, spritePaint)
    }

    private fun rand(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    private fun pick(list: IntArray) = list[rnd.nextInt(list.size)]

    private class Mood(val tint: Int, val bg: Int, val mix: Float)

    companion object {
        private const val EMBER = 0
        private const val BUBBLE = 1
        private const val BOKEH = 2
        private const val STAR = 3
        private const val SPARK = 4
        private const val SPRITE_PX = 48
        private val TAU = (2 * PI).toFloat()

        /** Each mood's colour cast and backdrop: fire, ocean, space, haze, rave. */
        private val MOODS = mapOf(
            "warm" to Mood(0xFFFF6A1F.toInt(), 0xFF1A0903.toInt(), 0.42f),
            "cool" to Mood(0xFF1FC8FF.toInt(), 0xFF02111C.toInt(), 0.42f),
            "night" to Mood(0xFF6A5CFF.toInt(), 0xFF05040F.toInt(), 0.48f),
            "dream" to Mood(0xFFFF8AD8.toInt(), 0xFF150818.toInt(), 0.38f),
            "neon" to Mood(0xFFD84BFF.toInt(), 0xFF0D0220.toInt(), 0.34f),
        )

        /** The cover's mood, from its brightest colour, its average and how much of it is dark (0–1). */
        fun moodOf(accent: Int, avg: Int, dark: Float): String {
            val (hue, s, _) = hsl(accent)
            val lAvg = hsl(avg)[2]
            return when {
                dark > 0.45f || lAvg < 0.2f -> "night"
                s > 0.55f && ((hue >= 260f && hue < 330f) || (hue >= 75f && hue < 165f)) -> "neon"
                s > 0.25f && (hue < 50f || hue >= 330f) -> "warm"
                s > 0.2f && hue >= 165f && hue < 260f -> "cool"
                else -> "dream"
            }
        }

        /** Reads a cover: its most colourful pixel, its average, and how much of it is dark. */
        fun analyse(cover: Bitmap): Analysis? = try {
            val small = Bitmap.createScaledBitmap(cover, 24, 24, true)
            val px = IntArray(24 * 24)
            small.getPixels(px, 0, 24, 0, 0, 24, 24)
            if (small !== cover) small.recycle()
            var r = 0L; var g = 0L; var b = 0L; var n = 0; var darkPx = 0; var seen = 0
            var best = 0xFFE24B66.toInt()
            var bestSat = -1
            for (p in px) {
                if (Color.alpha(p) < 180) continue
                val rr = Color.red(p); val gg = Color.green(p); val bb = Color.blue(p)
                val lum = (rr + gg + bb) / 3
                seen++
                if (lum < 48) darkPx++
                if (lum < 28 || lum > 230) continue
                r += rr; g += gg; b += bb; n++
                val sat = max(rr, max(gg, bb)) - min(rr, min(gg, bb))
                if (sat > bestSat) { bestSat = sat; best = Color.rgb(rr, gg, bb) }
            }
            if (n == 0) null
            else Analysis(best, Color.rgb((r / n).toInt(), (g / n).toInt(), (b / n).toInt()), if (seen > 0) darkPx / seen.toFloat() else 0f)
        } catch (_: Exception) {
            null
        }

        /**
         * No cover: colours of the song's own, the same every time for the same song.
         */
        fun songPalette(title: String, artist: String): Analysis {
            var hash = 0x811C9DC5.toInt() // 2166136261
            "song:$title|$artist".codePoints().forEach { cp ->
                hash = hash xor cp
                hash *= 16777619
            }
            val u = hash.toLong() and 0xFFFFFFFFL
            val hue = (u % 360).toFloat()
            val sat = 0.55f + ((u ushr 9) % 30) / 100f
            val dark = (u ushr 17) % 3 == 0L
            val accent = hslColor(hue, sat, 0.6f)
            val avg = hslColor((hue + 24f) % 360f, 0.4f, if (dark) 0.12f else 0.3f)
            return Analysis(accent, avg, if (dark) 0.6f else 0.1f)
        }

        internal fun hsl(c: Int): FloatArray {
            val r = Color.red(c) / 255f
            val g = Color.green(c) / 255f
            val b = Color.blue(c) / 255f
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            val l = (mx + mn) / 2f
            if (mx == mn) return floatArrayOf(0f, 0f, l)
            val d = mx - mn
            val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
            val hue = when (mx) {
                r -> (g - b) / d + (if (g < b) 6f else 0f)
                g -> (b - r) / d + 2f
                else -> (r - g) / d + 4f
            }
            return floatArrayOf(hue * 60f, s, l)
        }

        internal fun hslColor(hue: Float, s: Float, l: Float): Int {
            fun k(n: Float) = (n + hue / 30f) % 12f
            val a = s * min(l, 1f - l)
            fun f(n: Float) = l - a * max(-1f, min(k(n) - 3f, min(9f - k(n), 1f)))
            return Color.rgb((f(0f) * 255).roundToInt(), (f(8f) * 255).roundToInt(), (f(4f) * 255).roundToInt())
        }

        private fun withAlpha(c: Int, a: Int) = Color.argb(a.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

        private fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(x: Int, y: Int) = (x + (y - x) * t).roundToInt().coerceIn(0, 255)
            return Color.rgb(ch(Color.red(a), Color.red(b)), ch(Color.green(a), Color.green(b)), ch(Color.blue(a), Color.blue(b)))
        }
    }
}
