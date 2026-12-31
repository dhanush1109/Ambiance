package com.ambiance.hycross.sound.engine

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi

/**
 * One sound effect on one player's stream (its audio session). Made, used and closed on one thread that
 * has a Looper. Any call may throw a RuntimeException: Android's sound service can restart at any time.
 */
interface SoundEngine {
    /** Holds loud bass back. The simple engine cannot. */
    val holds: Boolean

    /** Takes small steps without a sound of its own. The simple engine clicks with each, so it gets only the last. */
    val glides: Boolean

    /** The effect is on, and no other equaliser has taken it over. */
    fun works(): Boolean
    fun send(chain: Chain)

    /** Much quieter for a moment, so that one can hear that it works. Only ever down, never up. */
    fun dip(on: Boolean)
    fun close()

    companion object {
        /** Before most other equalisers, which use 0, and not above everything. */
        const val PRIORITY = 100
        const val DIP_DB = 18f

        /** The precise engine, unless [simple] is asked for or this device has no other. Throws when neither can be had. */
        fun open(session: Int, first: Chain, simple: Boolean): SoundEngine =
            if (simple || !hasPrecise) SimpleEngine(session, first) else PreciseEngine(session, first)

        /** It came with Android 9, and some head units leave it out. */
        @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.P)
        val hasPrecise: Boolean by lazy {
            try {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    AudioEffect.queryEffects().orEmpty().any { it.type == AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING }
            } catch (_: RuntimeException) {
                false
            }
        }
    }
}

/** Android's DynamicsProcessing, set up as [Grid] and [BuzzGuard] describe: headroom, curve, hold, filter, limiter. */
@RequiresApi(Build.VERSION_CODES.P)
internal class PreciseEngine(session: Int, first: Chain, frameMs: Float = Grid.FRAME_MS) : SoundEngine {
    private val fx = DynamicsProcessing(SoundEngine.PRIORITY, session, config(first, frameMs))
    private var sent = first
    private var dipped = false

    init {
        val answer = fx.setEnabled(true)
        if (answer != AudioEffect.SUCCESS) {
            fx.release()
            throw IllegalStateException("the effect would not start ($answer)")
        }
    }

    override val holds get() = true
    override val glides get() = true

    override fun works() = fx.enabled && fx.hasControl()

    override fun send(chain: Chain) {
        val was = sent
        sent = chain
        if (chain.headroom != was.headroom) level()
        for (b in chain.pre.indices) {
            if (chain.pre[b] != was.pre[b]) fx.setPreEqBandAllChannelsTo(b, band(Grid.PRE[b], chain.pre[b]))
        }
        if (chain.hold != was.hold) fx.setMbcBandAllChannelsTo(0, holdBand(chain.hold))
        for (b in chain.post.indices) {
            if (chain.post[b] != was.post[b]) fx.setPostEqBandAllChannelsTo(b, band(Grid.POST[b], chain.post[b]))
        }
    }

    override fun dip(on: Boolean) {
        dipped = on
        level()
    }

    private fun level() = fx.setInputGainAllChannelsTo(-sent.headroom - if (dipped) SoundEngine.DIP_DB else 0f)

    override fun close() {
        try {
            fx.enabled = false
        } catch (_: RuntimeException) {
            // it is going anyway
        }
        fx.release()
    }

    private companion object {
        const val CHANNELS = 2

        fun band(edge: Float, gain: Float) = DynamicsProcessing.EqBand(true, edge, gain)

        fun holdBand(threshold: Float) = DynamicsProcessing.MbcBand(
            true, BuzzGuard.SPLIT_HZ, BuzzGuard.ATTACK_MS, BuzzGuard.RELEASE_MS, BuzzGuard.RATIO,
            threshold, BuzzGuard.KNEE_DB, /* noise gate */ -90f, /* expander */ 1f, /* pre */ 0f, /* post */ 0f,
        )

        /** Everything above the bass passes as it is. Switched off, Android would mute it instead. */
        fun passBand() = DynamicsProcessing.MbcBand(
            true, Grid.POST.last(), BuzzGuard.ATTACK_MS, BuzzGuard.RELEASE_MS, 1f, 0f, 0f, -90f, 1f, 0f, 0f,
        )

        fun config(c: Chain, frameMs: Float): DynamicsProcessing.Config {
            val pre = DynamicsProcessing.Eq(true, true, Grid.PRE.size)
            for (b in Grid.PRE.indices) pre.setBand(b, band(Grid.PRE[b], c.pre[b]))
            val hold = DynamicsProcessing.Mbc(true, true, 2)
            hold.setBand(0, holdBand(c.hold))
            hold.setBand(1, passBand())
            val post = DynamicsProcessing.Eq(true, true, Grid.POST.size)
            for (b in Grid.POST.indices) post.setBand(b, band(Grid.POST[b], c.post[b]))
            // A last net. It follows the average level, so it is the headroom that prevents distortion, not this.
            val limiter = DynamicsProcessing.Limiter(true, true, /* both sides together */ 0, 1f, 60f, 10f, -1f, 0f)
            return DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, CHANNELS,
                true, Grid.PRE.size, true, 2, true, Grid.POST.size, true,
            )
                .setPreferredFrameDuration(frameMs)
                .setInputGainAllChannelsTo(-c.headroom)
                .setPreEqAllChannelsTo(pre)
                .setMbcAllChannelsTo(hold)
                .setPostEqAllChannelsTo(post)
                .setLimiterAllChannelsTo(limiter)
                .build()
        }
    }
}

/**
 * Android's plain equaliser, usually five wide bands: for devices without the other effect, or where that
 * one makes bass rough. It cannot hold a loud hit back, so the deep bass is cut for good instead. Each time a
 * band is set it starts afresh, which is heard as a click (measured, Android 15): all are set at once, and once.
 */
internal class SimpleEngine(session: Int, first: Chain) : SoundEngine {
    private val fx = Equalizer(SoundEngine.PRIORITY, session)
    private val bands = fx.numberOfBands.toInt()
    private val middles = FloatArray(bands) { fx.getCenterFreq(it.toShort()) / 1_000f }
    private val lowest = fx.bandLevelRange[0] / 100f
    private var sent = first
    private var dipped = false

    init {
        level()
        val answer = fx.setEnabled(true)
        if (answer != AudioEffect.SUCCESS) {
            fx.release()
            throw IllegalStateException("the equaliser would not start ($answer)")
        }
    }

    override val holds get() = false
    override val glides get() = false

    override fun works() = fx.enabled && fx.hasControl()

    override fun send(chain: Chain) {
        sent = chain
        level()
    }

    override fun dip(on: Boolean) {
        dipped = on
        level()
    }

    private fun level() {
        fx.properties = Equalizer.Settings().apply {
            curPreset = -1 // none of Android's own
            numBands = bands.toShort()
            bandLevels = ShortArray(bands) { b ->
                val db = if (dipped) lowest else simpleGain(sent, middles[b]).coerceAtLeast(lowest)
                (db * 100f).toInt().toShort()
            }
        }
    }

    override fun close() {
        try {
            fx.enabled = false
        } catch (_: RuntimeException) {
            // it is going anyway
        }
        fx.release()
    }
}

/** What the simple engine gives a band around [hz]: it has no headroom of its own, so its boosts stay small. */
internal fun simpleGain(chain: Chain, hz: Float): Float =
    (chain.broad(hz) + if (hz < DEEP_HZ) chain.fixedCut else 0f).coerceAtMost(if (hz < DEEP_HZ) 0f else SIMPLE_MAX)

private const val DEEP_HZ = 100f
private const val SIMPLE_MAX = 3f
