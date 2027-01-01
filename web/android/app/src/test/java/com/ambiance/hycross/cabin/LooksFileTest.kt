package com.ambiance.hycross.cabin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The owner's moods on another phone. */
class LooksFileTest {
    private val rainbow = Effect("rgb", 1, "Rainbow")
    private val looks = listOf(
        SavedLook("fav-1", "Papa ka mood", Light("#ff8a3d", 7), Light("#c22f06", 4), null, 5),
        SavedLook("fav-2", "नीला", Light("#1c55ff", 6), Light("#1230a8", 2), null, 6),
        SavedLook("fav-3", "Party", Light("#ff1fb0", 9), Light("#2b3cff", 7), rainbow, 7),
    )
    private val known = { e: Effect -> if (e.listens) Effect.LISTEN else rainbow.takeIf { it.id == e.id } }
    private fun same(a: SavedLook) = listOf(a.name, a.front, a.feet, a.effect)

    @Test fun whatIsSentIsWhatArrives() = assertEquals(looks.map(::same), LooksFile.read(LooksFile.write(looks), known)!!.map(::same))

    @Test fun anotherFileIsNone() {
        for (s in listOf("", "{", "[]", "{}", """{"ambiance":"drive"}""", """{"ambiance":"moods"}""", """{"moods":[]}""", "PK\u0003\u0004")) assertNull(s, LooksFile.read(s, known))
        assertEquals(emptyList<SavedLook>(), LooksFile.read(LooksFile.write(emptyList()), known))
    }

    @Test fun nothingInItIsBelievedThatThisPhoneDoesNotKnow() {
        fun mood(more: String) = """{"ambiance":"moods","moods":[{$more}]}"""
        val light = """"front":{"hex":"#ff0000","brightness":5},"feet":{"hex":"#00ff00","brightness":99}"""
        assertEquals("no brighter than there is", 9, LooksFile.read(mood(light), known)!![0].feet.level)
        assertEquals("Mood", LooksFile.read(mood(light), known)!![0].name)
        assertEquals("one line, and not a long one", "a".repeat(40), LooksFile.read(mood("$light,\"name\":\"\\n\\u0007${"a".repeat(90)}\""), known)!![0].name)
        for (bad in listOf(
            """"front":{"hex":"<0700>","brightness":5},"feet":{"hex":"#00ff00","brightness":5}""", """"front":{"hex":"#ff0000","brightness":"x"},"feet":{"hex":"#00ff00","brightness":5}""",
            "\"name\":\"no light\"", "$light,\"effect\":{\"family\":\"factory\",\"index\":9,\"name\":\"Reset\"}",
        )) assertEquals(bad, emptyList<SavedLook>(), LooksFile.read(mood(bad), known))
        assertEquals("its own name for it", "Rainbow", LooksFile.read(mood("$light,\"effect\":{\"family\":\"rgb\",\"index\":1,\"name\":\"<b>\"}"), known)!![0].effect!!.name)
        assertEquals("moods without end", 200, LooksFile.read(LooksFile.write(List(5_000) { looks[0] }), known)!!.size)
    }
}
