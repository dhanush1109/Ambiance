package com.ambiance.hycross.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.sin

/** When someone has spoken, and when they have finished, in a quiet car and a loud one. */
class TalkMeterTest {
    private val z = Random(7)

    /** [ms] of noise as loud as [noise], with a voice as loud as [voice] on top. */
    private fun TalkMeter.play(ms: Int, noise: Double, voice: Double = 0.0) {
        repeat(ms / 40) {
            val b = ByteArray(Ears.CHUNK)
            for (i in 0 until Ears.CHUNK / 2) {
                val s = (z.nextGaussian() * noise + voice * 1.41 * sin(2 * PI * 180 * i / 16000)).toInt().coerceIn(-32768, 32767)
                b[2 * i] = s.toByte()
                b[2 * i + 1] = (s shr 8).toByte()
            }
            hear(b, b.size)
        }
    }

    @Test
    fun hearsSpeechInAParkedCarAndOnAHighway() {
        for ((noise, voice) in listOf(30.0 to 900.0, 700.0 to 4_000.0)) {
            val m = TalkMeter()
            m.play(600, noise)
            assertFalse("noise is not speech", m.spoke)
            m.play(1_000, noise, voice)
            assertTrue(m.spoke)
            assertTrue("still speaking", m.quietMs < 100)
            m.play(1_000, noise)
            assertTrue("finished", m.quietMs >= 900)
        }
    }

    @Test
    fun aKnockIsNotAWish() {
        val m = TalkMeter()
        m.play(500, 40.0)
        m.play(80, 40.0, 9_000.0)
        m.play(1_500, 40.0)
        assertFalse(m.spoke)
    }
}
