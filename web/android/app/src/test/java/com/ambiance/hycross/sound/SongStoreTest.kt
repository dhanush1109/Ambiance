package com.ambiance.hycross.sound

import com.ambiance.hycross.sound.brain.Decision
import com.ambiance.hycross.sound.brain.From
import com.ambiance.hycross.sound.brain.Style
import com.ambiance.hycross.sound.engine.Bars
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Curve
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What is written down: the songs' sounds, and what the owner has chosen. */
class SongStoreTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val file by lazy { folder.root.resolve("song_sounds.json") }
    private fun open(most: Int = SongStore.MOST) = SongStore(file, most)

    private val rock = Decision(Style.ROCK, From.GENRE)
    private val mine = Decision(Style.FILM, From.OWN, Curve.of(FloatArray(10) { it / 2f - 2f }))

    @Test
    fun comesBackTheSame() {
        open().run {
            save("a\nb", rock)
            save("tum hi ho\narijit \"singh\"", mine)
        }
        assertEquals(rock, open().find("a\nb"))
        assertEquals(mine, open().find("tum hi ho\narijit \"singh\""))
        assertNull(open().find("c"))
        assertEquals("only the file itself is left behind", listOf("song_sounds.json"), folder.root.list()!!.toList())
    }

    @Test
    fun aGuessNeverTakesThePlaceOfTheOwnersOwn() {
        val s = open()
        s.save("a", mine)
        s.save("a", rock)
        assertEquals(mine, s.find("a"))
        s.save("a", mine.copy(bars = Curve.FLAT))
        assertEquals("a new one of the owner's does", Curve.FLAT, open().find("a")!!.bars)
        s.forget("a")
        assertNull(open().find("a"))
        s.save("a", rock)
        assertEquals("forgotten, it is open to guesses again", rock, open().find("a"))
    }

    @Test
    fun dropsTheGuessesNotHeardForLongestAndNeverTheOwnersOwn() {
        val s = open(most = 4)
        s.save("own", mine)
        for (k in listOf("1", "2", "3")) s.save(k, rock)
        s.find("1") // heard again
        s.save("4", rock)
        assertEquals(listOf("own", "1", "3", "4"), listOf("own", "1", "2", "3", "4").filter { open().find(it) != null })
        for (k in 5..9) s.save("$k", rock)
        assertEquals(mine, open().find("own"))
        assertNull(open().find("6"))
        for (k in 20..30) s.save("$k", mine)
        assertTrue("however many they are", (20..30).all { open(4).find("$it") == mine })
        s.save("new", rock)
        assertNull("and then there is no room for guesses", open().find("new"))
    }

    @Test
    fun theOrderOutlivesTheProcess() {
        open(3).run { for (k in listOf("1", "2", "3")) save(k, rock); find("1"); save("x", mine) } // 2 goes
        open(3).run { save("4", rock) } // and now 3, for 1 was heard after it
        assertEquals(listOf("1", "4", "x"), listOf("1", "2", "3", "4", "x").filter { open().find(it) != null })
    }

    @Test
    fun forgetsWhatWasFoundOutAndKeepsWhatTheOwnerMade() {
        val s = open()
        s.save("a", rock)
        s.save("b", mine)
        s.forgetGuesses()
        assertNull(open().find("a"))
        assertEquals(mine, open().find("b"))
        assertFalse("not a word of it is left in the file", "ROCK" in file.readText())
    }

    @Test
    fun whatCannotBeUnderstoodIsLeftOut() {
        file.writeText("""{"songs":[["polka","POLKA","GENRE"],["ai","POP","AI"],["half","POP","OWN","1,2"],["more","POP","GENRE","0,0,0,0,0,0,0,0,0,0"],7,[],["good","pop","TITLE"]]}""")
        val s = open()
        assertEquals(Decision(Style.POP, From.TITLE), s.find("good"))
        for (k in listOf("polka", "ai", "half", "more")) assertNull(k, s.find(k))
        for (broken in listOf("", "{", "[]", "null", """{"songs":{}}""")) {
            file.writeText(broken)
            assertNull(open().find("good"))
            open().save("good", rock)
            assertEquals("and it goes on from there", rock, open().find("good"))
        }
    }

    @Test
    fun aKilledProcessLeavesTheOldFile() {
        open().save("a", rock)
        folder.root.resolve("song_sounds.json.new").writeText("""{"songs":[["a","PO""") // it was here that it was killed
        assertEquals(rock, open().find("a"))
        open().save("b", rock)
        assertEquals(listOf(rock, rock), listOf("a", "b").map { open().find(it) })
    }

    @Test
    fun aFullPhoneDoesNoHarm() {
        val s = SongStore(folder.root.resolve("no/such/folder/songs.json"))
        s.save("a", rock)
        assertEquals("this process still knows", rock, s.find("a"))
    }

    @Test
    fun theOwnersChoicesComeBack() {
        val all = SoundSettings(
            on = true, everywhere = true, car = "MOCO", guard = 4, simple = true, own = true, ownBars = Curve.of(FloatArray(10) { 1.5f - it / 4f }),
        )
        assertEquals(all, SoundSettings.read(all.write()))
        assertEquals("none of them is the car", "", SoundSettings.read(SoundSettings(car = "").write()).car)
        val none = SoundSettings()
        assertEquals(none, SoundSettings.read(none.write()))
        assertEquals("nothing is kept that was taken away", setOf("car", "own_bars"), none.write().filterValues { it == null }.keys)
    }

    @Test
    fun isOffUntilTheOwnerTurnsItOn() {
        val new = SoundSettings.read(emptyMap<String, Any>())
        assertFalse(new.on || new.everywhere || new.simple || new.own)
        assertEquals(BuzzGuard.START, new.guard)
    }

    @Test
    fun nonsenseInTheSettingsDoesNoHarm() {
        val s = SoundSettings.read(mapOf("on" to "yes", "guard" to 99, "own_bars" to "1,2,x", "car" to 7, "more" to 1L))
        assertEquals(SoundSettings(guard = BuzzGuard.LAST), s)
        assertEquals("too much is brought back", Bars.DEEP_MAX, SoundSettings.read(mapOf("own_bars" to List(10) { 40 }.joinToString(","))).ownBars!![0])
    }
}
