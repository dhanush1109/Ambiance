package com.ambiance.hycross.sound.engine

import kotlin.math.log2

/** The ten bars on the screen, and how far each may go. */
object Bars {
    val HZ = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1_000f, 2_000f, 4_000f, 8_000f, 16_000f)
    val LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    const val MIN = -6f
    const val MAX = 6f

    /** A door speaker cannot play 31 and 62 Hz louder. It only moves further, until it knocks and buzzes. */
    const val DEEP_MAX = 2f

    fun highest(bar: Int): Float = if (HZ[bar] < 100f) DEEP_MAX else MAX
}

/** One sound: ten gains in dB, always within what the doors can take, whoever asked for them. */
class Curve private constructor(private val db: FloatArray) {
    operator fun get(bar: Int): Float = db[bar]

    fun toList(): List<Float> = db.toList()

    /** The biggest boost in it. */
    val top: Float get() = db.max()

    fun with(bar: Int, gain: Float): Curve = of(db.copyOf().also { it[bar] = gain })

    /** The gain at any pitch: a straight line from bar to bar, counted in octaves as the ear does. */
    fun at(hz: Float): Float {
        if (hz <= Bars.HZ.first()) return db.first()
        if (hz >= Bars.HZ.last()) return db.last()
        val i = Bars.HZ.indexOfFirst { it >= hz }
        val low = Bars.HZ[i - 1]
        val part = log2(hz / low) / log2(Bars.HZ[i] / low)
        return db[i - 1] + (db[i] - db[i - 1]) * part
    }

    override fun equals(other: Any?): Boolean = other is Curve && db.contentEquals(other.db)
    override fun hashCode(): Int = db.contentHashCode()
    override fun toString(): String = db.joinToString(" ", "[", "]")

    companion object {
        val FLAT: Curve = of(FloatArray(Bars.HZ.size))

        /** Anything out of range is brought back into it, and a gain that is no number counts as 0. */
        fun of(gains: FloatArray): Curve {
            require(gains.size == Bars.HZ.size) { "a curve has ${Bars.HZ.size} gains, not ${gains.size}" }
            return Curve(FloatArray(gains.size) { i ->
                if (gains[i].isFinite()) gains[i].coerceIn(Bars.MIN, Bars.highest(i)) else 0f
            })
        }

        fun of(gains: List<Float>): Curve = of(gains.toFloatArray())
    }
}
