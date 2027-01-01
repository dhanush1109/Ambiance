package com.ambiance.hycross.cabin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A light from a photo, by pictures made of a few colours. */
class PhotoLightTest {
    private fun photo(vararg parts: Pair<Int, Int>) = parts.flatMap { (rgb, n) -> List(n) { rgb or (255 shl 24) } }.toIntArray()
    private fun hue(hex: String): Float = Hues.rgb(hex).let { (r, g, b) ->
        val max = maxOf(r, g, b); val c = (max - minOf(r, g, b)).toFloat()
        (when (max) { r -> ((g - b) / c).mod(6f); g -> (b - r) / c + 2; else -> (r - g) / c + 4 }) * 60
    }
    private fun near(a: Float, b: Float) = kotlin.math.abs((a - b + 540f) % 360f - 180f) < 14

    @Test fun aSunsetOverTheSea() {
        val (front, feet) = PhotoLight.of(photo(0xE8824A to 500, 0xF2A05C to 200, 0x1F4E79 to 300, 0x222222 to 200))
        assertTrue(front, near(hue(front), 23f))
        assertTrue(feet, near(hue(feet), 209f))
    }

    @Test fun aForestHasOneColourAndTheFeetAreItsShadow() {
        val (front, feet) = PhotoLight.of(photo(0x2F6B3A to 600, 0x3F8048 to 300, 0x1A3A20 to 100))
        assertTrue(front, near(hue(front), 130f) && near(hue(feet), 130f))
        val sum = { h: String -> Hues.rgb(h).sum() }
        assertTrue("$front $feet", sum(feet) < sum(front))
    }

    @Test fun aSmallRedBalloonInABlueSkyIsSeenAndATinyOneIsNot() {
        assertTrue(near(hue(PhotoLight.of(photo(0x4A90D9 to 900, 0xE0202A to 130)).second), 357f))
        val (front, feet) = PhotoLight.of(photo(0x4A90D9 to 990, 0xE0202A to 10))
        assertTrue("$front $feet", near(hue(front), 211f) && near(hue(feet), 211f))
    }

    @Test fun aHueOnTheLineBetweenTwoBinsIsStillOneColour() {
        // either side of 30°, and a green that is more than each of them but not than both
        val (front, _) = PhotoLight.of(photo(0xE07A1A to 260, 0xE0761A to 0, 0xE0801F to 260, 0x30C060 to 300))
        assertTrue(front, near(hue(front), 29f))
    }

    @Test fun snowAndBlackAndWhite() {
        assertEquals("#e6f1ff" to "#5f86c2", PhotoLight.of(photo(0xE8EEF5 to 800, 0x9AA3AD to 200)))
        assertEquals("#fff4e6" to "#ffb64a", PhotoLight.of(photo(0xD8D0C8 to 500, 0x202020 to 500)))
        assertEquals("no picture at all", "#fff4e6" to "#ffb64a", PhotoLight.of(IntArray(0)))
    }

    @Test fun whateverThePictureItIsAColourTheLampsKnow() {
        val r = java.util.Random(4)
        repeat(300) {
            val (a, b) = PhotoLight.of(IntArray(200) { r.nextInt() })
            for (h in listOf(a, b)) assertTrue(h, Regex("#[0-9a-f]{6}").matches(h))
        }
    }
}
