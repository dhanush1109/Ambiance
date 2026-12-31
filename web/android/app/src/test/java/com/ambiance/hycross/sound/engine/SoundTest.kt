package com.ambiance.hycross.sound.engine

import com.ambiance.hycross.sound.brain.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundTest {
    private fun curve(vararg g: Number) = Curve.of(FloatArray(g.size) { g[it].toFloat() })
    private val steps = BuzzGuard.FIRST..BuzzGuard.LAST

    @Test
    fun `no curve goes beyond what the doors can take`() {
        val c = curve(99, 99, 99, -99, Float.NaN, Float.POSITIVE_INFINITY, 3, 0, 6.1, -6.1)
        assertEquals(listOf(2f, 2f, 6f, -6f, 0f, 0f, 3f, 0f, 6f, -6f), c.toList())
        assertEquals(2f, c.with(0, 5f)[0], 0f)
    }

    @Test
    fun `between two bars the gain goes in a straight line, by octaves`() {
        val c = curve(0, 0, 4, 0, 0, 0, 0, 0, 0, 6)
        assertEquals(4f, c.at(125f), 0.001f)
        assertEquals(2f, c.at(kotlin.math.sqrt(125f * 250f)), 0.01f)
        assertEquals(0f, c.at(5f), 0f)
        assertEquals(6f, c.at(20_000f), 0f)
    }

    @Test
    fun `the fine bands climb without a gap, end below half of 44100 and stay few`() {
        for (edges in listOf(Grid.PRE, Grid.POST)) {
            assertTrue(edges.toList().zipWithNext().all { (a, b) -> b > a })
            assertTrue(edges.last() < 44_100 / 2f && edges.last() > 20_000f)
            assertTrue("${edges.size} bands", edges.size in 20..50)
            for (b in edges.indices) assertTrue(Grid.middle(edges, b) <= edges[b] && Grid.middle(edges, b) > if (b == 0) 0f else edges[b - 1])
        }
    }

    @Test
    fun `every slot of the bass has a band of its own, at both usual sample rates`() {
        for (rate in listOf(44_100f, 48_000f)) {
            val slots = Grid.PRE.takeWhile { it < 200f }.map { (0.5f + it * 4096f / rate).toInt() } // as Android counts
            assertEquals(slots.distinct(), slots)
        }
        // what is held back ends at the same place at both
        assertEquals(129f, (0.5f + BuzzGuard.SPLIT_HZ * 4096f / 48_000f).toInt() * 48_000f / 4096f, 1f)
        assertEquals(129f, (0.5f + BuzzGuard.SPLIT_HZ * 4096f / 44_100f).toInt() * 44_100f / 4096f, 1f)
    }

    @Test
    fun `the filter is gentle and leaves the punch alone`() {
        for (step in steps) {
            val g = BuzzGuard.step(step)
            assertEquals(-3f, g.filterAt(g.filterHz), 0.05f)
            assertEquals(-12.3f, g.filterAt(g.filterHz / 2), 0.1f)
            assertTrue(g.filterAt(125f) > -1f)
            assertTrue(g.filterAt(0f) >= -40f)
        }
    }

    @Test
    fun `each step towards less buzz takes more away`() {
        steps.zipWithNext().forEach { (a, b) ->
            val x = BuzzGuard.step(a)
            val y = BuzzGuard.step(b)
            assertTrue(y.filterHz > x.filterHz && y.holdDb < x.holdDb && y.punchDb <= x.punchDb && y.fixedCutDb < x.fixedCutDb)
        }
        assertSame(BuzzGuard.step(1), BuzzGuard.step(-3))
        assertSame(BuzzGuard.step(5), BuzzGuard.step(9))
    }

    @Test
    fun `no style and no step boosts more than the headroom gives back`() {
        for (style in Style.entries) for (step in steps) {
            val c = Chain.of(style.curve, BuzzGuard.step(step))
            assertTrue("$style $step", c.pre.max() <= c.headroom - 1f)
        }
        val all6 = curve(2, 2, 6, 6, 6, 6, 6, 6, 6, 6)
        assertEquals(8f, Chain.of(all6, BuzzGuard.step(1), own = true).headroom, 0f)
        assertTrue(Chain.of(all6, BuzzGuard.step(1), own = true).pre.max() <= 6f)
    }

    @Test
    fun `no style jumps from one bar to the next`() {
        for (style in Style.entries) style.curve.toList().zipWithNext().forEach { (a, b) -> assertTrue("$style", abs(a - b) <= 3f) }
    }

    @Test
    fun `one's own bars are what is heard, without the punch on top`() {
        val g = BuzzGuard.step(3)
        assertEquals(0f, Chain.of(Curve.FLAT, g, own = true).pre.max(), 0f)
        assertEquals(3f, Chain.of(Curve.FLAT, g).pre.max(), 0.1f)
        // and going over to one's own begins with the same picture
        val shown = Chain.bars(Style.DANCE.curve, g)
        assertEquals(shown, Chain.bars(shown, g, own = true))
        assertEquals(4f, shown[2], 0.1f)
    }

    @Test
    fun `a change takes a second and never jumps`() {
        val a = Chain.of(Style.SPEECH.curve, BuzzGuard.step(5))
        val b = Chain.of(Style.EDM.curve, BuzzGuard.step(1))
        val g = Glide(a)
        g.aim(b, now = 1_000)
        assertSame(a, g.at(1_000))
        var last = a
        for (t in 1_100L..2_000L step Glide.STEP_MS) {
            val c = g.at(t)
            for (i in c.pre.indices) assertTrue(abs(c.pre[i] - last.pre[i]) <= 1.4f)
            last = c
        }
        assertSame(b, last)
        assertTrue(g.done(2_000) && !g.done(1_999))
    }

    @Test
    fun `a new aim halfway starts from the sound as it is then`() {
        val a = Chain.of(Curve.FLAT, BuzzGuard.step(3), own = true)
        val b = Chain.of(curve(0, 0, 6, 0, 0, 0, 0, 0, 0, 0), BuzzGuard.step(3), own = true)
        val g = Glide(a)
        g.aim(b, 0)
        val half = g.at(500).pre.copyOf()
        g.aim(a, 500)
        assertTrue(half.contentEquals(g.at(500).pre))
        assertTrue(a.pre.contentEquals(g.at(1_500).pre))
    }

    @Test
    fun `the simple engine never boosts deep bass, and cuts it more with each step`() {
        val at60 = steps.map { simpleGain(Chain.of(Style.EDM.curve, BuzzGuard.step(it)), 60f) }
        assertTrue(at60.all { it <= 0f })
        at60.zipWithNext().forEach { (a, b) -> assertTrue(b < a) }
        for (hz in listOf(230f, 910f, 3_600f, 14_000f)) assertTrue(simpleGain(Chain.of(curve(2, 2, 6, 6, 6, 6, 6, 6, 6, 6), BuzzGuard.step(1), true), hz) <= 3f)
    }

    @Test
    fun `what was measured on a phone stays as it was`() {
        assertEquals(84f, Grid.FRAME_MS, 0f)
        assertEquals(129f, BuzzGuard.SPLIT_HZ, 0f)
        assertEquals(listOf(3f, 8f, 20f, 200f), listOf(BuzzGuard.RATIO, BuzzGuard.KNEE_DB, BuzzGuard.ATTACK_MS, BuzzGuard.RELEASE_MS))
        assertEquals(44 to 21, Grid.PRE.size to Grid.POST.size)
        assertEquals(listOf(-16f, -18.5f, -21f, -23.5f, -26f), steps.map { BuzzGuard.step(it).holdDb })
    }

    @Test
    fun `curves with the same gains are the same`() {
        assertEquals(curve(1, 0, 0, 0, 0, 0, 0, 0, 0, 0), curve(1, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        assertNotEquals(Curve.FLAT, curve(1, 0, 0, 0, 0, 0, 0, 0, 0, 0))
        assertEquals(Bars.HZ.size, Bars.LABELS.size)
    }
}
