package com.ambiance.hycross.sound

import com.ambiance.hycross.afterglow.PlayerSounds.Stream
import com.ambiance.hycross.sound.brain.GenreLookup
import com.ambiance.hycross.sound.brain.SongName
import com.ambiance.hycross.sound.brain.Style
import com.ambiance.hycross.sound.engine.BuzzGuard
import com.ambiance.hycross.sound.engine.Chain
import com.ambiance.hycross.sound.engine.Curve
import com.ambiance.hycross.sound.engine.Desk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Whole drives, with a made-up phone and effects that make no sound. */
@OptIn(ExperimentalCoroutinesApi::class)
class SoundCoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private class FakePhone(private val clock: () -> Long) : Around {
        override val song = MutableStateFlow<Song?>(null)
        override val streams = MutableStateFlow(emptyMap<String, Stream>())
        val auto = MutableStateFlow(false)
        /** What becomes of listening for the car: it goes on, or it stumbles. */
        val stumbles = MutableStateFlow(false)
        override val androidAuto = combine(auto, stumbles) { a, s -> if (s) error("the car's link broke") else a }
        override val bluetooth = MutableStateFlow(emptyList<BluetoothOutput>())
        val autoEq = MutableStateFlow<Boolean?>(false) // null: it has not answered yet
        override val otherApp = autoEq.filterNotNull()

        /** How many listen to the phone, and how often it was asked for something. */
        val listeners get() = listOf(song, streams, auto, bluetooth, autoEq).sumOf { it.subscriptionCount.value }
        var calls = 0

        var allowed = true
        var listening = true
        var askedAgain = 0
        val asked = ArrayList<String>()
        val kinds = HashMap<String, GenreLookup.Answer>()
        val hidden = HashMap<String, Int>() // streams of players that never announce them

        override fun access() = allowed.also { calls++ }
        override fun sees() = listening.also { calls++ }
        override fun askAgain() { askedAgain++ }
        override fun nameOf(pkg: String) = pkg.substringAfterLast('.').also { calls++ }
        override suspend fun kindOf(song: SongName): GenreLookup.Answer? { asked += song.title; return kinds[song.title] }
        override val canSearch get() = hidden.isNotEmpty().also { calls++ }
        override suspend fun search(pkg: String, known: Int?) = hidden[pkg]
        override fun found(pkg: String, session: Int) { streams.value += pkg to Stream(session, true) }
        override fun now() = clock().also { calls++ }
        override fun log(text: String) {}
    }

    private class FakeDesk : Desk {
        var seats = emptySet<Int>()
        val everSeated = HashSet<Int>()
        var aim: Chain? = null
        var quick = false
        var taken = false
        var checks = 0
        var calls = 0
        override var holds = true
        override fun seat(sessions: Set<Int>, simple: Boolean) { calls++; seats = sessions; everSeated += sessions; holds = !simple }
        override fun aim(chain: Chain, quick: Boolean) { calls++; aim = chain; this.quick = quick }
        override fun works(session: Int): Boolean? { calls++; return if (session in seats) !taken else null }
        override fun check() { checks++ }
        override fun mend() { calls++ }
    }

    /** The whole of it, for one test. */
    private inner class Drive(test: TestScope, settings: SoundSettings = SoundSettings(on = true)) {
        val phone = FakePhone { test.currentTime }
        val desk = FakeDesk()
        val saved = ArrayList<SoundSettings>()
        private val shown = MutableStateFlow(SoundState.resting(settings))
        val core = SoundCore(
            test.backgroundScope, phone, desk, SongStore(folder.root.resolve("songs.json")), StandardTestDispatcher(test.testScheduler),
            settings, { saved += it }, shown,
        )
        val now get() = shown.value
        val sounds get() = desk.aim!!.pre.toList()

        fun plays(title: String, artist: String = "Someone", player: String = SPOTIFY, playing: Boolean = true) {
            phone.song.value = Song(player, title, artist, "", playing)
        }

        fun opens(session: Int, player: String = SPOTIFY, sure: Boolean = true) {
            phone.streams.value = phone.streams.value - player + (player to Stream(session, sure))
        }
    }

    private fun sound(style: Style, guard: Int = BuzzGuard.START) = Chain.of(style.curve, BuzzGuard.step(guard)).pre.toList()
    private fun own(bars: Curve, guard: Int = BuzzGuard.START) = Chain.of(bars, BuzzGuard.step(guard), own = true).pre.toList()

    private fun TestScope.wait(ms: Long) {
        advanceTimeBy(ms)
        runCurrent()
    }

    /** In the car, with a song on. */
    private fun TestScope.driving(settings: SoundSettings = SoundSettings(on = true)) = Drive(this, settings).apply {
        phone.kinds["Rock song"] = GenreLookup.Answer(Style.ROCK, true)
        phone.kinds["Pop song"] = GenreLookup.Answer(Style.POP, true)
        phone.auto.value = true
        opens(7)
        plays("Rock song")
        core.look()
        wait(2_000)
    }

    /** Whatever breaks, the effect must not stay on once nobody tells of the car any more. */
    @Test
    fun whenListeningForTheCarBreaksTheSoundLetsGoAndListensAgain() = runTest {
        val d = driving()
        assertEquals(setOf(7), d.desk.seats)
        d.phone.stumbles.value = true
        wait(100)
        assertEquals(emptySet<Int>(), d.desk.seats)
        d.phone.stumbles.value = false
        wait(SoundCore.WATCH_AGAIN_MS + 100)
        assertEquals("back by itself", setOf(7), d.desk.seats)
        d.phone.auto.value = false
        wait(100)
        assertEquals("and it hears again when the car is left", emptySet<Int>(), d.desk.seats)
    }

    @Test
    fun switchedOffItCostsNothing() = runTest {
        val d = Drive(this, SoundSettings())
        d.phone.auto.value = true
        d.plays("Rock song")
        d.opens(7)
        d.core.look()
        wait(HOUR)
        assertEquals("nobody listens to the phone, and nothing is asked", 0 to 0, d.phone.listeners to d.phone.calls)
        assertEquals("no effect is touched", 0, d.desk.calls)

        d.core.turn(true)
        wait(2_000)
        assertTrue(d.phone.listeners > 0 && d.now.on && d.now.works)

        d.core.turn(false)
        runCurrent()
        assertEquals(emptySet<Int>() to 0, d.desk.seats to d.phone.listeners)
        assertEquals(Reach.OFF to "Switched off", d.now.reach to d.now.status)
        wait(5_000) // whatever was still under way
        val calls = d.phone.calls + d.desk.calls
        d.plays("Pop song")
        d.opens(8)
        wait(HOUR)
        assertEquals("no timer is left behind", calls, d.phone.calls + d.desk.calls)
        assertEquals(listOf("Rock song"), d.phone.asked)
        assertEquals(listOf(true, false), d.saved.map { it.on })
    }

    @Test
    fun awayFromTheCarItOnlyWaitsForIt() = runTest {
        val d = Drive(this)
        d.plays("Rock song")
        d.opens(7)
        d.core.look()
        wait(5_000)
        assertEquals(Reach.AWAY to "Waiting for the car", d.now.reach to d.now.status)
        assertEquals("the song is nobody's business there", 0, d.phone.song.subscriptionCount.value)
        assertNull(d.now.song)
        val calls = d.phone.calls + d.desk.calls
        wait(HOUR)
        assertEquals(calls, d.phone.calls + d.desk.calls)
        assertTrue(d.desk.everSeated.isEmpty() && d.phone.asked.isEmpty())
    }

    @Test
    fun aDrive() = runTest {
        val d = driving()
        assertEquals(setOf(7), d.desk.seats)
        assertEquals("Working on spotify", d.now.status)
        assertEquals("Rock" to "Rock: clear guitars. Looked up", d.now.sound to d.now.why)
        assertEquals(sound(Style.ROCK), d.sounds)
        assertEquals("the bars show what is heard, the punch as well", Chain.bars(Style.ROCK.curve, BuzzGuard.step(2)), d.now.bars)
        assertNull("nothing is to be done", d.now.help)
        assertTrue(d.now.audible)
        assertFalse(d.now.kept || d.now.own)

        d.plays("Pop song")
        wait(100)
        assertEquals("not decided yet", "" to "", d.now.sound to d.now.why)
        assertEquals("the sound stays until the next is decided", sound(Style.ROCK), d.sounds)
        wait(2_000)
        assertEquals("Pop" to sound(Style.POP), d.now.sound to d.sounds)

        d.plays("Pop song", playing = false)
        wait(100)
        assertTrue("a pause changes nothing", d.now.works && d.now.sound == "Pop")
        assertFalse("but there is nothing to try it with", d.now.audible)

        d.phone.auto.value = false
        runCurrent()
        assertEquals(emptySet<Int>() to Reach.AWAY, d.desk.seats to d.now.reach)
        assertEquals(null to Curve.FLAT, d.now.song to d.now.bars)

        // the way back: known already, and nobody is asked
        d.phone.auto.value = true
        wait(2_000)
        assertEquals("Pop", d.now.sound)
        assertEquals(listOf("Rock song", "Pop song"), d.phone.asked)
    }

    @Test
    fun standsBackForTheAutoEqApp() = runTest {
        val d = Drive(this)
        d.phone.autoEq.value = null
        d.phone.auto.value = true
        d.opens(7)
        d.plays("Rock song")
        d.core.look()
        wait(1_000)
        assertEquals("until it answers nobody knows", Reach.STARTING, d.now.reach)
        d.phone.autoEq.value = true
        wait(HOUR)
        assertTrue(d.now.on && d.now.otherApp && !d.now.works)
        assertEquals("The AutoEQ app takes care of it", d.now.status)
        assertEquals("Switch the AutoEQ app off, and Ambiance takes over.", d.now.help)
        assertTrue("two effects never met on one stream", d.desk.everSeated.isEmpty())
        assertTrue("and the song is left to it", d.phone.asked.isEmpty())

        d.phone.autoEq.value = false // switched off, or taken off the phone
        wait(2_000)
        assertEquals(Reach.WORKS to setOf(7), d.now.reach to d.desk.seats)
        d.phone.autoEq.value = true
        runCurrent()
        assertEquals(Reach.OTHER_APP to emptySet<Int>(), d.now.reach to d.desk.seats)

        val asked = d.phone.askedAgain
        d.phone.auto.value = false
        runCurrent()
        d.phone.auto.value = true
        runCurrent()
        assertEquals("it may be gone by the next drive", asked + 1, d.phone.askedAgain)
    }

    @Test
    fun saysWhenAnotherEqualiserTakesOver() = runTest {
        val d = driving()
        val asked = d.phone.askedAgain
        d.desk.taken = true
        wait(SoundCore.BEAT_MS)
        assertEquals("Another equaliser has taken over spotify", d.now.status)
        wait(60_000)
        assertEquals("it may be AutoEQ, installed since: that is asked once", asked + 1, d.phone.askedAgain)
        d.desk.taken = false
        wait(SoundCore.BEAT_MS)
        assertTrue(d.now.works)
    }

    @Test
    fun givesAPlayerAMomentToSayWhereItPlays() = runTest {
        val d = Drive(this)
        d.phone.auto.value = true
        d.plays("Rock song")
        d.core.look()
        wait(2_900)
        assertEquals("Finding spotify", d.now.status)
        wait(200)
        assertEquals("Can't reach spotify", d.now.status)
        d.opens(7)
        runCurrent()
        assertEquals("Working on spotify", d.now.status)
        d.opens(7, sure = false) // written down before Ambiance was started again
        runCurrent()
        assertEquals("Probably working on spotify" to "To make sure, open More and tap “Check that it works”.", d.now.status to d.now.help)
    }

    @Test
    fun looksForAPlayerThatNeverSays() = runTest {
        val d = Drive(this)
        d.phone.hidden["com.google.youtube"] = 33
        d.phone.auto.value = true
        d.plays("Rock song", player = "com.google.youtube")
        d.core.look()
        wait(2_000)
        assertEquals("Working on youtube" to setOf(33), d.now.status to d.desk.seats)
        d.phone.hidden["com.google.youtube"] = 34 // another one, without a word
        wait(40_000)
        assertEquals(setOf(34), d.desk.seats)
    }

    @Test
    fun anEffectWaitsOnEveryPlayer() = runTest {
        val d = driving()
        for (i in 1..9) d.opens(100 + i, "player$i")
        d.opens(200, "com.ambiance.voicekey")
        runCurrent()
        assertEquals("the newest, and the one that plays, however old", (104..109).toSet() + 7, d.desk.seats)
        d.phone.streams.value = emptyMap()
        runCurrent()
        assertTrue(d.desk.seats.isEmpty())
    }

    @Test
    fun whoSkipsThroughSongsAsksAboutNone() = runTest {
        val d = driving()
        for (i in 1..10) {
            d.plays("Skipped $i")
            wait(1_000)
        }
        assertEquals(listOf("Rock song"), d.phone.asked)
        wait(1_000)
        assertEquals(listOf("Rock song", "Skipped 10"), d.phone.asked)
    }

    @Test
    fun theOwnersBars() = runTest {
        val d = driving()
        val heard = d.now.bars
        d.core.own(true)
        runCurrent()
        assertEquals("they begin with what is heard", heard to own(heard), d.now.bars to d.sounds)
        assertEquals("Your own", d.now.sound)

        val saves = d.saved.size
        var bars = heard
        for (gain in listOf(1f, 2f, 3f)) {
            bars = d.now.bars.with(4, gain)
            d.core.draw(bars)
            wait(100)
            assertEquals("heard at once", own(bars) to true, d.sounds to d.desk.quick)
        }
        assertEquals("not written down at every step", saves, d.saved.size)
        wait(1_000)
        assertEquals(listOf(bars), d.saved.drop(saves).map { it.ownBars })

        d.plays("Pop song")
        wait(2_000)
        assertEquals("the same for every song", own(bars) to bars, d.sounds to d.now.bars)
        d.core.own(false)
        runCurrent()
        assertEquals(sound(Style.POP) to "Pop", d.sounds to d.now.sound)
        d.core.own(true)
        runCurrent()
        assertEquals("they are still there", bars, d.now.bars)
        d.phone.auto.value = false
        runCurrent()
        assertEquals("and can be drawn outside the car", bars, d.now.bars)
    }

    @Test
    fun aBarThatIsDraggedIsTheOwners() = runTest {
        val d = driving()
        val bars = d.now.bars.with(9, -3f)
        d.core.draw(bars)
        wait(1_000)
        assertTrue(d.now.own && d.saved.last().own)
        assertEquals(bars, d.now.bars)
    }

    @Test
    fun aMoodHasItsOwnSoundForNowAndNothingOfItIsKept() = runTest {
        val d = driving()
        val rock = d.sounds
        d.core.forNow(Style.LOFI, "Relax")
        runCurrent()
        assertEquals(sound(Style.LOFI), d.sounds)
        assertFalse("it glides there", d.desk.quick)
        assertEquals("Relax", d.now.sound)
        assertTrue(d.now.why, d.now.why.startsWith("Lo-fi: soft. For “Relax”"))
        d.plays("Pop song")
        wait(2_000)
        assertEquals("whatever the song", sound(Style.LOFI), d.sounds)
        d.plays("Rock song")
        wait(2_000)
        d.core.forNow(null, "")
        runCurrent()
        assertEquals("and the song has its own again", rock to "Rock", d.sounds to d.now.sound)
        assertEquals("nothing was written down", emptyList<SoundSettings>(), d.saved)
    }

    @Test
    fun whatAMoodHasLentIsNeverTakenForTheOwnersOwn() = runTest {
        val d = driving()
        d.core.forNow(Style.EDM, "Party")
        runCurrent()
        d.core.keep()
        wait(1_000)
        assertEquals("kept as the song sounds, not as the party does", sound(Style.ROCK), d.sounds.let { sound(Style.ROCK) })
        d.plays("Pop song")
        wait(2_000)
        d.plays("Rock song")
        wait(2_000)
        assertTrue(d.now.kept)
        assertEquals(Chain.bars(Style.ROCK.curve, BuzzGuard.step(BuzzGuard.START), false), d.now.bars)

        val e = driving()
        e.core.forNow(Style.EDM, "Party")
        runCurrent()
        val before = Chain.bars(Style.ROCK.curve, BuzzGuard.step(BuzzGuard.START), false)
        e.plays("A song nobody knows")
        e.plays("Rock song")
        wait(2_000)
        e.core.own(true)
        runCurrent()
        assertTrue(e.now.own)
        assertTrue("the owner's own bars do not begin with the party's", e.now.bars == before || e.now.kept)
    }

    /** With "my own sound" on, the bars on the screen stay theirs under a mood: one that is pulled then changes only itself. */
    @Test
    fun theOwnersBarsStayInSightUnderAMood() = runTest {
        val mine = Curve.FLAT.with(5, 4f).with(8, -3f)
        val d = driving(SoundSettings(on = true, own = true, ownBars = mine))
        d.core.forNow(Style.EDM, "Party")
        runCurrent()
        assertEquals("heard is the party", sound(Style.EDM), d.sounds)
        assertEquals("seen are their own", mine, d.now.bars)
        d.core.draw(d.now.bars.with(2, 1f))
        wait(1_000)
        assertEquals(mine.with(2, 1f), d.saved.last().ownBars)
    }

    @Test
    fun switchedOffOrDrawnOnTheMoodsSoundIsOver() = runTest {
        val d = driving()
        d.core.forNow(Style.EDM, "Party")
        runCurrent()
        val bars = Curve.FLAT.with(5, 4f)
        d.core.draw(bars)
        wait(1_000)
        assertEquals(own(bars), d.sounds)
        d.core.forNow(Style.EDM, "Party")
        d.core.turn(false)
        runCurrent()
        d.core.turn(true)
        wait(2_000)
        assertEquals("Your own", d.now.sound)
    }

    @Test
    fun keepsTheBarsForOneSong() = runTest {
        val d = driving()
        d.core.own(true)
        val bars = Curve.FLAT.with(5, 4f)
        d.core.draw(bars)
        d.core.keep()
        wait(1_000)
        assertFalse("every other song has its own sound again", d.now.own)
        assertTrue(d.now.kept)
        assertEquals("Your own" to "Your own sound for this song", d.now.sound to d.now.why)
        assertEquals(own(bars), d.sounds)

        d.plays("Pop song")
        wait(2_000)
        assertEquals("Pop", d.now.sound)
        d.plays("Rock song")
        wait(2_000)
        assertEquals("and it is there when the song comes back", bars to true, d.now.bars to d.now.kept)

        d.core.forget()
        wait(100)
        assertEquals("Rock" to false, d.now.sound to d.now.kept)
        assertEquals(sound(Style.ROCK), d.sounds)
    }

    @Test
    fun comparesWithoutTheSongsSound() = runTest {
        val d = driving(SoundSettings(on = true, guard = 4))
        d.core.compare(true)
        runCurrent()
        assertEquals("the guard stays", sound(Style.NEUTRAL, 4).size, d.sounds.size)
        assertEquals(Chain.of(Curve.FLAT, BuzzGuard.step(4)).pre.toList(), d.sounds)
        assertTrue(d.desk.quick)
        d.core.compare(false)
        runCurrent()
        assertEquals(sound(Style.ROCK, 4), d.sounds)
        d.core.compare(true)
        wait(SoundCore.COMPARE_MS)
        assertEquals("a screen that went away while it was held", sound(Style.ROCK, 4), d.sounds)
    }

    @Test
    fun theGuardGoesFromOneToFive() = runTest {
        val d = driving()
        d.core.guard(5)
        assertEquals(5 to sound(Style.ROCK, 5), d.now.guard to d.sounds)
        d.core.guard(9)
        d.core.guard(-1)
        assertEquals(listOf(5, 1), d.saved.map { it.guard })
        d.core.check()
        assertEquals(1, d.desk.checks)
    }

    @Test
    fun earbudsSoundAsTheyAlwaysDid() = runTest {
        val d = Drive(this)
        d.opens(7)
        d.phone.bluetooth.value = listOf(BluetoothOutput("Buds", saysCar = false))
        d.core.look()
        wait(2_000)
        assertEquals(Reach.AWAY to listOf("Buds"), d.now.reach to d.now.bluetooth)
        d.phone.bluetooth.value = listOf(BluetoothOutput("MOCO", saysCar = true))
        runCurrent()
        assertEquals("a car that says so is found by itself", setOf(7) to "MOCO", d.desk.seats to d.now.car)
        d.core.car(null)
        assertEquals("unless the owner says that it is none", emptySet<Int>() to null, d.desk.seats to d.now.car)
        d.core.car("MOCO")
        assertEquals(setOf(7) to "MOCO", d.desk.seats to d.now.car)
        d.core.car("Hycross")
        assertEquals("once the owner has said which it is, only that one", emptySet<Int>(), d.desk.seats)
        d.phone.bluetooth.value = listOf(BluetoothOutput("Hycross", saysCar = false))
        runCurrent()
        assertEquals(setOf(7) to "Hycross", d.desk.seats to d.now.car)
        d.phone.bluetooth.value = emptyList()
        d.core.everywhere(true)
        assertEquals("to try it at home", setOf(7), d.desk.seats)
    }

    @Test
    fun saysWhatIsMissing() = runTest {
        val d = driving()
        d.phone.allowed = false
        d.core.look()
        wait(2_000)
        assertTrue(d.now.needsAccess && d.desk.seats.isEmpty())
        assertEquals("Needs access to see the song", d.now.status)
        d.phone.allowed = true
        d.phone.listening = false
        d.core.look()
        runCurrent()
        assertEquals("Starting" to null, d.now.status to d.now.help)
        wait(SoundCore.PATIENCE_MS)
        assertTrue("only once it takes long", d.now.help!!.contains("notification access"))
        d.phone.listening = true
        d.core.look()
        wait(2_000)
        assertEquals(Reach.WORKS, d.now.reach)
    }

    @Test
    fun saysWhenBassCannotBeHeldBack() = runTest {
        val d = driving()
        assertTrue(d.now.holds)
        d.core.simple(true)
        assertFalse(d.now.holds)
        assertTrue(d.now.simple)
    }

    private companion object {
        const val SPOTIFY = "com.spotify"
        const val HOUR = 3_600_000L
    }
}
