package com.ambiance.hycross.cabin

import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.voice.Act
import com.ambiance.hycross.voice.LightHands
import com.ambiance.hycross.voice.Understanding
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the lights on the phone's own screens: version 1's (web/src/test), without a phone. */
class CabinCoreTest {

    private class Fake : CabinCore.Phone {
        val sent = ArrayList<String>()
        val store = HashMap<String, String>()
        var wanted = false
        var retried = 0
        var fresh = false
        var most = intArrayOf(9, 9)
        var dark = false
        var theme = DayTheme.DAY
        var musicOn = false
        private var time = 1_000L
        private class Due(val at: Long, val what: () -> Unit)
        private val due = ArrayList<Due>()

        override fun send(frame: ByteArray) { sent += String(frame, Charsets.US_ASCII) }
        override fun want(on: Boolean) { wanted = on }
        override fun retry() { retried++ }
        var greeter = true
        override fun newDrive() = fresh
        override fun claimWelcome() = fresh.also { fresh = false }
        override fun greets() = greeter
        var car = false
        override fun inCar() = car
        var promised: String? = null
        override fun keepPromise() { promised?.let { store[CabinCore.CHOSEN] = it } }
        /** Today's own light, put in the place of the chosen look (smart/Days). */
        var festive: String? = null
        override fun special() = festive?.let { store[CabinCore.CHOSEN] = it } != null
        override fun read(key: String) = store[key]
        override fun write(key: String, value: String) { store[key] = value }
        override fun clock() = time
        override fun later(ms: Long, what: () -> Unit): () -> Unit {
            val d = Due(time + ms, what)
            due += d
            return { due.remove(d) }
        }
        override fun ceiling() = most
        override fun isDark() = dark
        override fun dayTheme() = theme
        override fun musicIsOn() = musicOn
        override fun music(on: Boolean) { musicOn = on }
        override fun effect(family: String, index: Int, speed: Int) = listOf("<fx:$family:$index>".toByteArray(), "<speed$speed>".toByteArray())
        override fun speed(speed: Int) = listOf("<speed$speed>".toByteArray())

        fun pass(ms: Long) {
            val end = time + ms
            while (true) {
                val next = due.filter { it.at <= end }.minByOrNull { it.at } ?: break
                due.remove(next)
                time = next.at
                next.what()
            }
            time = end
        }

        fun chosen(): JSONObject? = store[CabinCore.CHOSEN]?.let { JSONObject(it) }
        fun took(): List<String> = sent.toList().also { sent.clear() }
    }

    private val phone = Fake()
    private val core = CabinCore(phone)
    private val now get() = core.state.value

    private fun link(n: Int = 1) = core.onLights(LightsLink.State.READY, null, n)
    private fun drop() = core.onLights(LightsLink.State.CONNECTING, null, 1)

    private fun open(chosen: String? = AMBER, linked: Boolean = true) {
        chosen?.let { phone.store[CabinCore.CHOSEN] = it }
        core.begin()
        core.inFront(true)
        if (linked) link()
        phone.took()
    }

    @Test fun opensWithTheLookChosenLastAndSendsNothing() {
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        assertEquals(Scene(true, Light("#ff8a3d", 7), Light("#c22f06", 4), null, "ember-drift", 4), now.scene)
        assertEquals(emptyList<String>(), phone.took())
        assertTrue(phone.wanted)
        assertEquals(Link.ON, now.link)
    }

    /** The hands a spoken wish has, as CabinHands has them, as far as colours and brightness go. */
    private inner class Hands : LightHands by (java.lang.reflect.Proxy.newProxyInstance(LightHands::class.java.classLoader, arrayOf(LightHands::class.java)) { _, m, _ -> error(m.name) } as LightHands) {
        override fun now() = now.scene
        override fun lit(part: Part) = core.lit().of(part)
        override val musicLeads get() = now.music
        override fun level(part: Part, level: Int) = core.level(part, level)
        override fun colour(part: Part, hex: String, level: Int?) = if (level == null) core.colour(part, hex) else Light(hex, level).let { core.look(it, it, part = part) }
    }

    @Test fun anIdeaSaidAfterDarkIsAsBrightAsItSaysAndNoWishForHowBrightNightsAre() {
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        open()
        fun say(words: String) = Act(Hands()).act(Understanding.understand(words).did, "")
        for ((words, bright) in mapOf("party" to Levels(9, 7), "something romantic" to Levels(4, 2), "bright red" to Levels(9, 9), "front blue at 50 percent" to Levels(5, 9))) {
            say(words)
            assertEquals(words, bright, now.lit)
            assertEquals(words, 5 to 3, now.settings.nightFront to now.settings.nightFeet)
        }
        say("brightness 2")
        assertEquals("that is one", 2 to 2, now.settings.nightFront to now.settings.nightFeet)
    }

    @Test fun moodsFromAnotherPhoneJoinTheOwnersAndNoneComesTwice() {
        open()
        core.saveLook("Blue")
        val sent = listOf(
            SavedLook("", "blue", Light("#0000ff", 5), Light("#00ffff", 3), null, 0), SavedLook("", "Blue", Light("#0000ff", 5), Light("#00ffff", 3), null, 0),
            SavedLook("", "The same as Blue", now.scene.front, now.scene.feet, null, 0), SavedLook("", "Blue", Light("#00ff00", 5), Light("#00ffff", 3), null, 0),
        )
        assertEquals(2, core.addLooks(sent))
        assertEquals(listOf("Blue", "blue 2", "Blue 3"), now.looks.map { it.name })
        assertEquals("each can be told apart", 3, now.looks.map { it.id }.toSet().size)
        assertEquals("sent once more", 0, core.addLooks(sent))
        assertEquals("the lights hear nothing of it", emptyList<String>(), phone.took())
    }

    /** Party by day, over after the drive; and the next drive is after dark. */
    @Test fun theMusicEndedAfterTheDriveLeavesTheNextOneToTheGreeting() {
        phone.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#ff1fb0", 9), Light("#2b3cff", 7)), 50)
        phone.musicOn = true
        core.begin()
        link()
        phone.pass(30 * 60_000L)
        drop()
        phone.pass(20 * 60_000L)
        core.music(false)
        phone.took()
        phone.pass(8 * 3_600_000L)
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        phone.fresh = true
        link(2)
        phone.pass(3_000)
        assertEquals("not a word: the greeting fades it up", emptyList<String>(), phone.took())
    }

    @Test fun onDiwaliTheLightAfterTheMusicIsDiwalisAndNotTheHours() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.festive = SceneJson.write(Scene(true, Light("#ffb01f", 8), Light("#c2185b", 6)), 60)
        phone.musicOn = true
        phone.car = true
        core.begin()
        phone.fresh = true
        link()
        phone.took()
        core.music(false)
        phone.pass(40 * 60_000L)
        assertEquals("#ffb01f" to "#c2185b", now.scene.front.hex to now.scene.feet.hex)
        assertEquals("<10ffb01f>", phone.took().last { it.startsWith("<10") })
    }

    @Test fun onDiwaliTheDriveBeginsWithItsLightAndNeitherThePromiseNorTheHourPutsItOut() {
        val diwali = SceneJson.write(Scene(true, Light("#ffb01f", 8), Light("#c2185b", 6)), 60)
        for (settings in listOf("""{"state":{},"version":1}""", """{"state":{"timeOfDayTheme":true},"version":1}""")) {
            val p = Fake()
            val c = CabinCore(p)
            p.store[CabinCore.SETTINGS] = settings
            p.store[CabinCore.CHOSEN] = AMBER
            p.promised = SceneJson.write(Scene(true, Light("#2e6bff", 6), Light("#0b2b8a", 3), null, "cobalt-cruise"), 50)
            p.festive = diwali
            p.greeter = false
            p.car = true
            c.begin()
            p.fresh = true
            c.onLights(LightsLink.State.READY, null, 1)
            p.pass(3_000)
            assertEquals(settings, "#ffb01f" to "#c2185b", c.state.value.scene.run { front.hex to feet.hex })
            val sent = p.took()
            assertEquals("<10ffb01f>", sent.last { it.startsWith("<10") })
            assertEquals("<010108>", sent.last { it.startsWith("<0101") })
            p.pass(60 * 60_000L)
            assertEquals("an hour later still", emptyList<String>(), p.took())
        }
    }

    @Test fun fromTheLightOfTheHourBackToTheOwnersOwnAndItStays() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true,"welcomeAnimation":false},"version":1}"""
        phone.fresh = true
        open()
        assertTrue("the hour has the cabin", core.hour() != null)
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        core.mine()
        assertEquals("#ff8a3d" to "#c22f06", now.scene.front.hex to now.scene.feet.hex)
        assertEquals("chosen as bright as ever, but nobody has just asked for that", Levels(7, 4) to Levels(5, 3), now.scene.levels to now.lit)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010105>", "<09c22f06>", "<010203>"), phone.took())
        phone.pass(40 * 60_000L)
        assertEquals("the hour has nothing to say any more", "#ff8a3d", now.scene.front.hex)
        assertEquals(null, core.hour())
    }

    @Test fun letsGoOfTheLightsWhenOutOfSight() {
        open()
        core.inFront(false)
        assertFalse(phone.wanted)
        core.inFront(true)
        assertTrue(phone.wanted)
    }

    @Test fun aColourGoesToItsPartAndIsKept() {
        open()
        core.colour(Part.FEET, "#0000FF")
        assertEquals(listOf("<090000ff>"), phone.took())
        assertNull(now.scene.moodId)
        assertEquals("#ff8a3d", now.scene.front.hex)
        assertEquals("nothing is written while the finger may still move", "ember-drift", phone.chosen()!!.getString("moodId"))
        phone.pass(250)
        val c = phone.chosen()!!
        assertEquals("#0000ff", c.getJSONObject("zones").getJSONObject("2").getString("hex"))
        assertTrue(c.isNull("moodId"))
        assertTrue(c.isNull("mode"))
        assertFalse("a choice by hand is not the greeting's", c.has("by"))
        core.colour(Part.ALL, "#00ff00")
        assertEquals(listOf("<0600ff00>"), phone.took())
    }

    @Test fun aColourWithTheLightsOffTurnsThemOn() {
        open(OFF)
        assertFalse(now.scene.power)
        core.colour(Part.FRONT, "#ff0000")
        assertTrue(now.scene.power)
        assertEquals("<0701>", phone.took().first())
    }

    @Test fun brightnessAloneDoesNotTurnThemOn() {
        open(OFF)
        core.level(Part.ALL, 6)
        assertFalse(now.scene.power)
        assertEquals(listOf("<020006>"), phone.took())
    }

    @Test fun onSendsTheWholeLookAndOffOnlyOff() {
        open()
        core.power(false)
        assertEquals(listOf("<0700>"), phone.took())
        core.power(true)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>"), phone.took())
    }

    @Test fun onAgainAfterDimmingToNothingGivesLight() {
        open()
        core.levels(0, 0)
        core.power(false)
        phone.took()
        core.power(true)
        assertEquals(5 to 5, now.scene.front.level to now.scene.feet.level)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010105>", "<09c22f06>", "<010205>"), phone.took())
    }

    @Test fun aMoodIsBothPartsWithTheirBrightness() {
        open()
        core.look(Light("#2e6bff", 6), Light("#0b2b8a", 3), "cobalt-cruise")
        assertEquals(listOf("<102e6bff>", "<010106>", "<090b2b8a>", "<010203>"), phone.took())
        assertEquals("cobalt-cruise", now.scene.moodId)
        core.look(Light("#ffffff", 9), Light("#000001", 1), "x", part = Part.FEET)
        assertEquals(listOf("<09000001>", "<010201>"), phone.took())
        assertEquals("#2e6bff", now.scene.front.hex)
    }

    @Test fun anEffectGoesWithItsSpeedAndAColourEndsItEverywhere() {
        open()
        core.effect(Effect("dazzle", 4, "Red Blue Flow"))
        assertEquals(listOf("<fx:dazzle:4>", "<speed4>"), phone.took())
        assertNull(now.scene.moodId)
        core.speed(9)
        assertEquals(6, now.scene.speed)
        assertEquals(listOf("<speed6>"), phone.took())
        core.colour(Part.FRONT, "#ffffff")
        assertEquals(listOf("<10ffffff>", "<09c22f06>", "<10ffffff>"), phone.took())
        assertNull(now.scene.effect)
        core.effect(Effect.LISTEN)
        assertEquals(listOf("<040501>"), phone.took())
        core.still()
        assertEquals(listOf("<10ffffff>", "<09c22f06>"), phone.took())
    }

    @Test fun whatIsChosenWithoutALinkGoesOutWholeWhenThereIsOne() {
        open(linked = false)
        core.colour(Part.FRONT, "#112233")
        assertTrue("the link keeps it until the lights answer", phone.took().contains("<10112233>"))
        phone.fresh = true // even at the start of a drive: no fade over a look just chosen
        link()
        assertEquals(listOf("<0701>", "<10112233>", "<010107>", "<09c22f06>", "<010204>"), phone.took())
        assertEquals(Auto.NONE, now.auto)
        link()
        assertEquals("the same link told about again is no new one", emptyList<String>(), phone.took())
    }

    @Test fun aNewDriveIsFadedUpOnce() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        assertEquals(Auto.WELCOME, now.auto)
        assertEquals(listOf("<0701>", "<010101>", "<010201>"), phone.took())
        assertEquals("the screen shows the look it fades to", 7, now.scene.front.level)
        phone.pass(300)
        assertEquals("<010102>", phone.took()[1])
        phone.pass(7 * 300L)
        assertEquals(listOf("<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>"), phone.took().takeLast(4))
        assertEquals(Auto.NONE, now.auto)
        phone.pass(5_000)
        assertEquals("nothing goes on by itself", emptyList<String>(), phone.took())
        drop()
        link(2)
        assertEquals("the same drive", emptyList<String>(), phone.took())
    }

    @Test fun theFadeStopsAtTheNightLimit() {
        phone.fresh = true
        phone.most = intArrayOf(3, 2)
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(2_400)
        assertEquals(listOf("<010103>", "<010202>"), phone.took().takeLast(4).filter { it.startsWith("<010") })
        assertEquals("what the owner chose is not lowered", 7, now.scene.front.level)
    }

    @Test fun aHandOnTheLightsEndsTheFadeWithTheRestOfTheLook() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(600)
        phone.took()
        core.colour(Part.FEET, "#0000ff")
        assertEquals(Auto.NONE, now.auto)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>", "<090000ff>"), phone.took())
        phone.pass(200)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun aLinkLostInTheFadeBringsTheLookBackWithTheNext() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(600)
        phone.took()
        drop()
        phone.pass(2_000)
        assertEquals(emptyList<String>(), phone.took())
        link(2)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>"), phone.took())
    }

    @Test fun lightsSwitchedOffStayOffAtANewDrive() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = OFF
        core.begin()
        core.inFront(true)
        link()
        assertEquals(listOf("<0700>"), phone.took())
        assertEquals(Auto.NONE, now.auto)
    }

    @Test fun anEffectComesBackAsItself() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#111111", 5), Light("#222222", 5), Effect("rgb", 1, "Rainbow Gradient"), null, 2), 5)
        core.begin()
        core.inFront(true)
        link()
        assertEquals(listOf("<fx:rgb:1>", "<speed2>"), phone.took().takeLast(2))
    }

    @Test fun reachingForAControlTakesTheLightsBackFromTheMusic() {
        open()
        core.music(true)
        assertTrue(phone.musicOn)
        assertFalse("the music holds them now", phone.wanted)
        assertTrue(JSONObject(phone.store[CabinCore.SETTINGS]!!).getJSONObject("state").getBoolean("musicSync"))
        assertEquals("only the music paints", emptyList<String>(), phone.took())
        core.colour(Part.ALL, "#00ff00")
        assertFalse(phone.musicOn)
        assertFalse(now.music)
        assertTrue(phone.wanted)
        assertEquals(listOf("<0701>", "<1000ff00>", "<010107>", "<0900ff00>", "<010204>"), phone.took())
        phone.pass(200)
        assertEquals("said again, over a last beat on its way", "<1000ff00>", phone.took()[1])
    }

    @Test fun theMusicSwitchedOffGivesTheOwnersLookBack() {
        open()
        core.music(true)
        core.music(false)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>"), phone.took())
        // and when they were out of reach meanwhile, once they are back
        core.music(true)
        core.onLights(LightsLink.State.FAILED, LightsLink.AWAY, 1)
        core.music(false)
        assertEquals(emptyList<String>(), phone.took())
        link(2)
        assertEquals("<10ff8a3d>", phone.took()[1])
    }

    @Test fun theCarTurnsTheMusicOnAndOff() {
        open()
        phone.musicOn = true
        core.musicIs(true)
        assertTrue(now.music)
        assertFalse(phone.wanted)
        link(3)
        assertEquals("a link opened for the music is not painted", emptyList<String>(), phone.took())
        phone.musicOn = false
        core.musicIs(false)
        assertTrue(phone.wanted)
        assertEquals("the car's screen paints", emptyList<String>(), phone.took())
    }

    @Test fun aLookChosenInTheCarShowsHereAndIsNotPaintedOver() {
        open()
        core.drift(true)
        assertEquals(Auto.DRIFT, now.auto)
        phone.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#00ffff", 3), Light("#0000ff", 2)), 9_999)
        core.savedElsewhere(CabinCore.CHOSEN)
        assertEquals("#00ffff", now.scene.front.hex)
        assertEquals("the drift stands down", Auto.NONE, now.auto)
        phone.took()
        phone.pass(20_000)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun somethingChosenHereAMomentAgoIsNewerThanWhatIsSaved() {
        open()
        core.colour(Part.ALL, "#ffffff")
        core.savedElsewhere(CabinCore.CHOSEN)
        assertEquals("#ffffff", now.scene.front.hex)
    }

    @Test fun driftWandersWithoutBeingKeptAndStopsAtATouch() {
        open()
        core.drift(true)
        phone.pass(8_000)
        assertEquals(4, phone.took().size)
        assertEquals(Hues.rotate(Hues.rotate("#ff8a3d", 7), 7), now.scene.front.hex)
        assertEquals("ember-drift", phone.chosen()!!.getString("moodId"))
        core.level(Part.ALL, 2)
        phone.took()
        phone.pass(20_000)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun driftGoesOnWithThePhonePutAway() {
        open()
        core.drift(true)
        core.inFront(false)
        assertTrue("it holds the lights for as long as it wanders", phone.wanted)
        phone.took()
        phone.pass(8_000)
        assertEquals(4, phone.took().size)
        core.drift(false)
        assertFalse(phone.wanted)
        phone.pass(20_000)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun driftSurvivesTheEngineStartButNotTheNight() {
        open()
        core.drift(true)
        core.inFront(false)
        phone.pass(4_000)
        drop()
        assertEquals(Auto.NONE, now.auto)
        assertTrue("looked for a while longer", phone.wanted)
        phone.pass(10_000)
        phone.took()
        link(2)
        assertEquals(Auto.DRIFT, now.auto)
        phone.pass(4_000)
        assertEquals(2, phone.took().size)
        drop()
        phone.pass(3 * 60_000L)
        assertFalse("then the search ends", phone.wanted)
        link(3)
        assertEquals(Auto.NONE, now.auto)
        // and a choice in the car meanwhile ends it too
        core.inFront(true)
        core.drift(true)
        drop()
        phone.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#00ffff", 3), Light("#0000ff", 2)), 9_999)
        core.savedElsewhere(CabinCore.CHOSEN)
        link(4)
        assertEquals(Auto.NONE, now.auto)
    }

    @Test fun driftAskedForWithoutALinkBeginsWithIt() {
        open(linked = false)
        core.drift(true)
        assertEquals(Auto.NONE, now.auto)
        link()
        assertEquals(Auto.DRIFT, now.auto)
    }

    @Test fun brightnessByHandAfterDarkIsTheNightLimitFromThenOn() {
        open()
        phone.dark = true
        core.level(Part.ALL, 2)
        assertEquals(2 to 2, now.settings.nightFront to now.settings.nightFeet)
        core.level(Part.ALL, 7)
        assertEquals(7 to 2, now.settings.nightFront to now.settings.nightFeet)
        core.level(Part.FEET, 4)
        assertEquals(7 to 4, now.settings.nightFront to now.settings.nightFeet)
        core.level(Part.ALL, 0)
        assertEquals("off for a moment is no wish for the night", 7 to 4, now.settings.nightFront to now.settings.nightFeet)
        val night = JSONObject(phone.store[CabinCore.SETTINGS]!!).getJSONObject("state").getJSONObject("nightLevel")
        assertEquals(7 to 4, night.getInt("1") to night.getInt("2"))
    }

    @Test fun matchesTheTimeOfDayUntilSomeoneChooses() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true,"somethingNew":[1]},"version":1}"""
        phone.fresh = true
        open(linked = false)
        link()
        assertEquals(Auto.WELCOME, now.auto)
        phone.pass(2_400)
        assertEquals("#cfe4ff", now.scene.front.hex)
        assertEquals("ember-drift", phone.chosen()!!.getString("moodId"))
        phone.took()
        phone.theme = DayTheme.NIGHT
        phone.pass(30 * 60_000L)
        assertEquals("#c2571f", now.scene.front.hex)
        core.colour(Part.ALL, "#00ff00")
        phone.theme = DayTheme.DAY
        phone.took()
        phone.pass(60 * 60_000L)
        assertEquals(emptyList<String>(), phone.took())
        core.settings(now.settings.copy(haptics = false))
        val saved = JSONObject(phone.store[CabinCore.SETTINGS]!!).getJSONObject("state")
        assertTrue("what is not known here is left alone", saved.has("somethingNew"))
        assertFalse(saved.getBoolean("haptics"))
    }

    @Test fun goesBackThroughTheLooksBefore() {
        open()
        assertFalse(now.canGoBack)
        assertFalse(core.goBack())
        core.colour(Part.ALL, "#0000ff")
        phone.pass(250)
        core.colour(Part.ALL, "#00ff00")
        assertTrue(now.canGoBack)
        assertTrue(core.goBack())
        assertEquals("#0000ff", now.scene.front.hex)
        assertTrue(core.goBack())
        assertEquals("ember-drift", now.scene.moodId)
        assertFalse(core.goBack())
        assertEquals("ember-drift", phone.chosen()!!.getString("moodId"))
    }

    @Test fun keepsLooksInThePagesFormat() {
        phone.store[CabinCore.LOOKS] = """{"state":{"items":[{"id":"fav-1","name":"Look 1","z1":{"hex":"#ff2436","brightness":8},"z2":{"hex":"#ff5a0a","brightness":5},"mode":null,"createdAt":12}]},"version":1}"""
        open()
        assertEquals("Look 1", now.looks.single().name)
        core.applyLook(now.looks.single())
        assertEquals("#ff2436", now.scene.front.hex)
        core.effect(Effect("shadow", 48, "Orange Light Shadow"))
        val kept = core.saveLook("  ")
        assertEquals("Look 2", kept.name)
        val item = JSONObject(phone.store[CabinCore.LOOKS]!!).getJSONObject("state").getJSONArray("items").getJSONObject(1)
        assertEquals("shadow", item.getJSONObject("mode").getString("family"))
        assertEquals(1, JSONObject(phone.store[CabinCore.LOOKS]!!).getInt("version"))
        assertEquals("two of one name could not be told apart", "Look 2 2", core.saveLook("Look 2").name)
        core.renameLook(kept.id, " Evening ")
        assertEquals("Evening", now.looks[1].name)
        val gone = core.removeLook("fav-1")!!
        assertEquals(2, now.looks.size)
        core.restoreLook(gone.first, gone.second)
        assertEquals(listOf("fav-1", kept.id), now.looks.map { it.id }.take(2))
    }

    @Test fun saysHowTheLightsStandWithoutFlickering() {
        open(linked = false)
        core.onLights(LightsLink.State.CONNECTING, null, 0)
        assertEquals(Link.CONNECTING, now.link)
        core.onLights(LightsLink.State.FAILED, LightsLink.AWAY, 0)
        assertEquals(Link.AWAY, now.link)
        core.onLights(LightsLink.State.CONNECTING, null, 0)
        assertEquals("still not there, though it is trying", Link.AWAY, now.link)
        core.tryAgain()
        assertEquals(Link.CONNECTING, now.link)
        assertEquals(1, phone.retried)
        core.onLights(LightsLink.State.FAILED, LightsLink.NOT_ALLOWED, 0)
        assertEquals(Link.NOT_ALLOWED, now.link)
    }

    @Test fun withoutConnectingByItselfItWaitsForATouch() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"autoReconnect":false},"version":1}"""
        open(linked = false)
        assertFalse(phone.wanted)
        core.colour(Part.ALL, "#ff0000")
        assertTrue(phone.wanted)
    }

    @Test fun aBrokenSavedLookIsNoLook() {
        phone.store[CabinCore.CHOSEN] = """{"power":true,"zones":{"1":{"hex":"red","brightness":5}}}"""
        core.begin()
        assertEquals(Scene(), now.scene)
        phone.store[CabinCore.CHOSEN] = "not json"
        core.savedElsewhere(CabinCore.CHOSEN)
        assertEquals(Scene(), now.scene)
    }

    @Test fun readsWhatTheMusicTellsTheLights() {
        val m = MusicLight("#000000", "#000000", 0, 0)
        assertEquals(MusicLight("#ff0000", "#000000", 0, 0), m.after("<10FF0000>".toByteArray()))
        assertEquals(MusicLight("#000000", "#0a0b0c", 0, 0), m.after("<090a0b0c>".toByteArray()))
        assertEquals(MusicLight("#000000", "#000000", 7, 0), m.after("<010107>".toByteArray()))
        assertEquals(MusicLight("#000000", "#000000", 5, 5), m.after("<020005>".toByteArray()))
        assertEquals(m, m.after("<0701>".toByteArray()))
        assertEquals(m, m.after("<040500>".toByteArray()))
    }

    // ---- what a second pair of eyes found (1 January 2027)

    private fun levels(from: List<String> = phone.took()) = from.filter { it.startsWith("<01") || it.startsWith("<02") }

    /** The start of a drive after dark, with the look chosen brighter than the night may be. */
    private fun atNight() {
        phone.dark = true
        phone.most = intArrayOf(3, 2)
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(2_400)
        phone.took()
    }

    @Test fun outOfSightANewDriveIsTheGreetings() {
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        phone.fresh = true
        link()
        assertEquals(emptyList<String>(), phone.took())
        assertTrue("left for the greeting to claim", phone.fresh)
    }

    @Test fun butTheLightOfTheHourIsOnlyKnownHere() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        phone.fresh = true
        link()
        assertFalse(phone.fresh)
        phone.pass(2_400)
        assertEquals("#cfe4ff", now.scene.front.hex)
    }

    @Test fun aDriveBeginsWithTheLookPromisedForTheHour() {
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.promised = SceneJson.write(Scene(true, Light("#2e6bff", 6), Light("#0b2b8a", 3), null, "cobalt-cruise"), 50)
        phone.fresh = true
        core.begin()
        core.inFront(true)
        link()
        assertEquals("cobalt-cruise", now.scene.moodId)
        phone.pass(2_400)
        assertEquals(listOf("<102e6bff>", "<010106>", "<090b2b8a>", "<010203>"), phone.took().takeLast(4))
    }

    @Test fun aLookJustChosenIsNotTakenOverByThePromisedOne() {
        open(linked = false)
        core.colour(Part.ALL, "#00ff00")
        phone.pass(250)
        phone.promised = AMBER
        phone.fresh = true
        phone.took()
        link()
        assertEquals("#00ff00", now.scene.front.hex)
        assertFalse("nobody else is to welcome over it", phone.fresh)
    }

    @Test fun afterDarkOffAndOnAgainIsNoBrighter() {
        atNight()
        assertEquals("what was chosen", 7 to 4, now.scene.front.level to now.scene.feet.level)
        assertEquals("what is there", Levels(3, 2), now.lit)
        core.power(false)
        core.power(true)
        assertEquals(listOf("<010103>", "<010202>"), levels())
        core.colour(Part.ALL, "#00ff00")
        assertEquals("a colour is no brightness", emptyList<String>(), levels())
        assertEquals(Levels(3, 2), now.lit)
    }

    @Test fun aBrightnessChosenByHandIsThatBright() {
        atNight()
        core.level(Part.FRONT, 6)
        assertEquals(Levels(6, 2), now.lit)
        core.levels(8, 5)
        assertEquals(Levels(8, 5), now.lit)
        core.look(Light("#ffffff", 9), Light("#ffffff", 8), "clear-cabin")
        assertEquals("a mood has its own", Levels(9, 8), now.lit)
        core.look(Light("#ffffff", 4), Light("#ffffff", 4), part = Part.FEET)
        assertEquals(Levels(9, 4), now.lit)
    }

    @Test fun goingBackIsAsBrightAsItWas() {
        atNight()
        core.look(Light("#ffffff", 9), Light("#ffffff", 8), "clear-cabin")
        phone.pass(250)
        phone.took()
        core.goBack()
        assertEquals("ember-drift", now.scene.moodId)
        assertEquals(listOf("<010103>", "<010202>"), levels())
    }

    @Test fun theMusicGivesBackTheLightAsBrightAsItWas() {
        atNight()
        core.music(true)
        core.music(false)
        assertEquals(listOf("<010103>", "<010202>"), levels())
    }

    @Test fun whatTheCarOrTheGreetingToldIsKnownHere() {
        open()
        core.told("<010105>".toByteArray(), greeting = false)
        core.told("<020003>".toByteArray(), greeting = false)
        assertEquals(Levels(3, 3), now.lit)
        core.told("<1000ff00>".toByteArray(), greeting = false)
        assertEquals(Levels(3, 3), now.lit)
        core.power(false)
        core.power(true)
        assertEquals(listOf("<010103>", "<010203>"), levels())
    }

    @Test fun aHandInTheGreetingsFadeBringsTheRestOfTheLight() {
        phone.most = intArrayOf(5, 3)
        open()
        core.told("<010102>".toByteArray(), greeting = true)
        core.told("<010202>".toByteArray(), greeting = true)
        phone.pass(100)
        core.colour(Part.ALL, "#0000ff")
        assertEquals(listOf("<010105>", "<010203>"), levels())
        // long after it, a colour is only a colour
        core.told("<010105>".toByteArray(), greeting = true)
        phone.pass(2_000)
        phone.took()
        core.colour(Part.ALL, "#00ff00")
        assertEquals(listOf("<0600ff00>"), phone.took())
    }

    @Test fun whatWasTriedAtHomeDoesNotJumpOutAtTheNextDrive() {
        phone.dark = true
        phone.most = intArrayOf(3, 2)
        open(linked = false)
        core.look(Light("#ffffff", 9), Light("#ffffff", 8), "clear-cabin")
        core.inFront(false)
        phone.took()
        phone.fresh = true
        core.inFront(true)
        link()
        assertEquals("gently", Auto.WELCOME, now.auto)
        phone.pass(2_400)
        assertEquals(listOf("<010103>", "<010202>"), levels().takeLast(2))
        assertEquals("clear-cabin", now.scene.moodId)
    }

    @Test fun brightnessTakenFromTheMusicLeavesTheLightsOn() {
        open(OFF)
        core.music(true)
        core.levels(8, 5)
        assertFalse(now.music)
        assertTrue("the music had them on", now.scene.power)
        assertEquals("<0701>", phone.took().first())
        core.music(true)
        core.power(false)
        assertEquals("off is off", listOf("<0700>"), phone.took())
    }

    @Test fun theMusicSwitchedOffDoesNotLeaveANewPhoneInTheDark() {
        open(chosen = null)
        core.music(true)
        core.music(false)
        assertTrue(now.scene.power)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010105>", "<09ff8a3d>", "<010205>"), phone.took())
    }

    @Test fun butLightsThatWereSwitchedOffAreOffAgainAfterTheMusic() {
        open(OFF)
        core.music(true)
        core.music(false)
        assertEquals(listOf("<0700>"), phone.took())
    }

    @Test fun aColourTappedInTheCarDuringTheFadeIsShownWhole() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(900)
        phone.took()
        phone.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#0000ff", 7), Light("#0000ff", 4)), 9_999)
        core.savedElsewhere(CabinCore.CHOSEN)
        assertEquals(listOf("<0701>", "<100000ff>", "<010107>", "<090000ff>", "<010204>"), phone.took())
        phone.pass(5_000)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun aFadeCutByTheEngineStartComesBackNoBrighterThanTheNightMayBe() {
        phone.most = intArrayOf(3, 2)
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(600)
        drop()
        phone.took()
        link(2)
        assertEquals(listOf("<010103>", "<010202>"), levels())
    }

    @Test fun theScreenGoesOnShowingTheLightOfTheHour() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.fresh = true
        open(linked = false)
        link()
        phone.pass(2_400)
        core.inFront(false)
        core.inFront(true)
        assertEquals("nothing new was chosen", "#cfe4ff", now.scene.front.hex)
        drop()
        link(2)
        assertEquals("#cfe4ff", now.scene.front.hex)
    }

    @Test fun aNewDriveBeginsWithTheOwnersLookAndNotWhereTheColoursHadWandered() {
        open()
        core.drift(true)
        phone.pass(12_000)
        core.drift(false)
        core.inFront(false)
        core.inFront(true)
        assertEquals(Hues.rotate(Hues.rotate(Hues.rotate("#ff8a3d", 7), 7), 7), now.scene.front.hex)
        drop()
        phone.fresh = true
        link(2)
        assertEquals("#ff8a3d", now.scene.front.hex)
    }

    @Test fun onAPhoneNewToItTheLightsAreLeftAsTheyAre() {
        phone.fresh = true
        core.begin()
        core.inFront(true)
        link()
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun aChoiceStandsForTheWholeDriveAgainstTheLightOfTheHour() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.fresh = true
        open(linked = false)
        link()
        phone.pass(2_400)
        core.colour(Part.ALL, "#0000ff")
        phone.pass(1_000)
        drop()
        link(2)
        phone.took()
        phone.pass(61 * 60_000L)
        assertEquals(emptyList<String>(), phone.took())
        assertEquals("#0000ff", now.scene.front.hex)
        drop()
        phone.fresh = true
        link(3)
        phone.pass(2_400)
        assertEquals("the next drive begins again", "#cfe4ff", now.scene.front.hex)
    }

    @Test fun theTestIsNotPaintedOverByTheFade() {
        open(linked = false)
        core.beginDemonstration()
        phone.fresh = true
        link()
        phone.pass(400)
        phone.took()
        core.demonstrate(Light("#ff0000", 9), Light("#ff0000", 9))
        assertEquals(listOf("<0701>", "<10ff0000>", "<010109>", "<09ff0000>", "<010209>"), phone.took().takeLast(5))
        phone.pass(3_000)
        assertEquals(emptyList<String>(), phone.took())
        assertEquals("the test's brightness is not the cabin's", Levels(7, 4), now.lit)
        core.endDemonstration()
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09c22f06>", "<010204>"), phone.took())
    }

    // ---- what whole drives in a copy of the system have shown (1 January 2027)

    private fun told(vararg frames: String, greeting: Boolean = false) { for (f in frames) core.told(f.toByteArray(), greeting) }
    private fun inTheCar(s: Scene, at: Long) {
        phone.store[CabinCore.CHOSEN] = SceneJson.write(s, at)
        core.savedElsewhere(CabinCore.CHOSEN)
    }
    private val cobalt = Scene(true, Light("#2e6bff", 6), Light("#0b2b8a", 3), null, "cobalt-cruise", 4)

    @Test fun whereNobodyGreetsANewDriveIsWelcomedOutOfSight() {
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        phone.greeter = false
        phone.fresh = true
        link()
        assertEquals("opened and put away before the lights answered: they still come on", Auto.WELCOME, now.auto)
        phone.pass(2_400)
        assertEquals(listOf("<010107>", "<010204>"), levels().takeLast(2))
    }

    @Test fun aDriveThatIsGreetedShowsTheGreetingsLightHere() {
        open()
        core.drift(true)
        phone.pass(12_000)
        core.drift(false)
        core.inFront(false)
        drop()
        phone.fresh = true
        phone.took()
        link(2)
        assertEquals("not where the colours had wandered to", "#ff8a3d", now.scene.front.hex)
        assertEquals(emptyList<String>(), phone.took())
        assertTrue(phone.fresh)
    }

    @Test fun welcomedOutOfSightItIsTheLookPromisedForTheHourToo() {
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.promised = SceneJson.write(cobalt, 50)
        core.begin()
        phone.greeter = false
        phone.fresh = true
        link()
        assertEquals("cobalt-cruise", now.scene.moodId)
    }

    @Test fun theMusicThatPlayedFromDayIntoNightGivesBackTheNightsLight() {
        open()
        core.music(true)
        phone.dark = true
        phone.most = intArrayOf(3, 2)
        core.music(false)
        assertEquals(listOf("<010103>", "<010202>"), levels())
        // and so does a colour over it
        phone.dark = false
        core.levels(7, 4)
        core.music(true)
        phone.dark = true
        phone.took()
        core.colour(Part.ALL, "#0000ff")
        assertEquals(listOf("<010103>", "<010202>"), levels())
    }

    @Test fun openedLongAfterTheDriveItShowsTheOwnersLookAndNotWhereItHadWandered() {
        open()
        core.drift(true)
        phone.pass(12_000)
        core.inFront(false)
        drop()
        phone.pass(5 * 60_000L)
        core.inFront(true)
        assertEquals("#ff8a3d", now.scene.front.hex)
    }

    @Test fun openedLongAfterTheDriveTheHourIsOverToo() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        core.inFront(false)
        drop()
        phone.pass(3 * 3_600_000L)
        core.inFront(true)
        assertEquals("#ff8a3d", now.scene.front.hex)
        // but in the car the lights may be lit still, though nobody holds the link
        phone.car = true
        phone.fresh = true
        link(2)
        phone.pass(3_000)
        core.inFront(false)
        drop()
        phone.pass(3_600_000L)
        core.inFront(true)
        assertEquals("#cfe4ff", now.scene.front.hex)
    }

    @Test fun inTheGreetingsFadeWhatCountsIsWhereItGoes() {
        phone.most = intArrayOf(5, 3)
        open()
        told("<010102>", "<010201>", greeting = true)
        assertEquals(Levels(5, 3), core.lit())
        phone.pass(2_000)
        assertEquals(Levels(2, 1), core.lit())
    }

    @Test fun lightsSwitchedOffLastAreTheGreetingsToLightThoughTheHourIsFollowed() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.store[CabinCore.CHOSEN] = OFF
        core.begin()
        phone.fresh = true
        link()
        assertTrue(phone.fresh)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun aColourTappedAfterDarkIsNotAsBrightAsTheLastOneByDay() {
        open()
        drop()
        core.inFront(false)
        phone.pass(5 * 3_600_000L)
        phone.dark = true
        phone.most = intArrayOf(3, 2)
        core.inFront(true)
        core.colour(Part.ALL, "#00ff00")
        phone.took()
        phone.fresh = true
        link(2)
        assertEquals(listOf("<010103>", "<010202>"), levels())
        // but a brightness chosen out of reach is one
        drop()
        phone.pass(5 * 3_600_000L)
        core.levels(6, 5)
        core.colour(Part.ALL, "#0000ff")
        phone.took()
        phone.fresh = true
        link(3)
        assertEquals(listOf("<010106>", "<010205>"), levels())
    }

    @Test fun whatWasTappedHoursBeforeTheDriveComesGently() {
        phone.most = intArrayOf(3, 2)
        open(linked = false)
        core.take(cobalt)
        phone.pass(3 * 3_600_000L)
        phone.took()
        phone.fresh = true
        link()
        assertEquals(Auto.WELCOME, now.auto)
        phone.pass(2_400)
        assertEquals("cobalt-cruise", now.scene.moodId)
        assertEquals(listOf("<010103>", "<010202>"), levels().takeLast(2))
    }

    @Test fun theCarsColoursEndTheWanderingHere() {
        open()
        core.drift(true)
        told("<010105>")
        assertEquals("a brightness does not", Auto.DRIFT, now.auto)
        told("<1000ff00>")
        assertEquals(Auto.NONE, now.auto)
        assertEquals("the car's screen starts from what was chosen", "#ff8a3d", now.scene.front.hex)
        phone.took()
        phone.pass(20_000)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun stopHereEndsWhatTheCarsScreenLetsWander() {
        open()
        core.still()
        assertEquals("nothing moves: nothing is sent or kept", emptyList<String>(), phone.took())
        core.take(cobalt)
        phone.pass(250)
        phone.took()
        told("<103d6bff>", "<091b2b8a>")
        core.still()
        assertEquals(listOf("<0701>", "<102e6bff>", "<010106>", "<090b2b8a>", "<010203>"), phone.took())
        val at = phone.chosen()!!.getLong("at")
        phone.pass(250)
        assertTrue("and the car's screen hears of it as of a choice", phone.chosen()!!.getLong("at") > at)
    }

    @Test fun aFadeCutOnOneDriveDoesNotJumpOutOnTheNext() {
        phone.fresh = true
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        phone.pass(600)
        drop()
        core.inFront(false)
        phone.most = intArrayOf(3, 2)
        phone.fresh = true
        phone.took()
        link(2)
        assertEquals("the greeting begins it, gently", emptyList<String>(), phone.took())
    }

    private fun theHourWaitsForTheFade() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.fresh = true
        open(linked = false)
        link()
        phone.pass(600)
    }

    @Test fun theLightOfTheHourComesThoughTheEngineCutTheFade() {
        theHourWaitsForTheFade()
        drop()
        link(2)
        assertEquals("#cfe4ff", now.scene.front.hex)
        assertEquals("<10cfe4ff>", phone.took().last { it.startsWith("<10") })
    }

    @Test fun theLightOfTheHourComesThoughThePhoneWasPutAway() {
        theHourWaitsForTheFade()
        core.inFront(false)
        assertEquals("#cfe4ff", now.scene.front.hex)
        assertEquals("<10cfe4ff>", phone.took().last { it.startsWith("<10") })
    }

    @Test fun theDayGoesOnInTheCarWithThePhonePutAway() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        phone.car = true
        core.inFront(false)
        core.onLights(LightsLink.State.IDLE, null, 1) // nobody holds them any more
        phone.took()
        phone.pass(31 * 60_000L)
        assertEquals("the same light still: nothing to open the link for", emptyList<String>(), phone.took())
        phone.theme = DayTheme.DUSK
        phone.most = intArrayOf(5, 3)
        phone.pass(30 * 60_000L)
        assertEquals(listOf("<10ff8a3d>", "<010105>", "<09a34fa8>", "<010203>"), phone.took())
        // until the owner chooses, on whichever screen
        inTheCar(Scene(true, Light("#00ff00", 7), Light("#00ff00", 4), null, null, 4), 9_000_000)
        phone.theme = DayTheme.NIGHT
        phone.took()
        phone.pass(61 * 60_000L)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun openedJustAfterALongRideThePhoneShowsWhatTheCabinHas() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        phone.car = true
        core.inFront(false)
        core.onLights(LightsLink.State.IDLE, null, 1)
        phone.pass(6 * 3_600_000L)
        phone.car = false
        core.riding(false)
        phone.pass(60_000)
        core.inFront(true)
        assertEquals("#cfe4ff", now.scene.front.hex)
        // hours later it is only the last thing chosen that counts
        core.inFront(false)
        phone.pass(2 * 3_600_000L)
        core.inFront(true)
        assertEquals("#ff8a3d", now.scene.front.hex)
    }

    @Test fun outOfTheCarTheDayEndsWithTheLink() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        core.inFront(false)
        core.onLights(LightsLink.State.IDLE, null, 1)
        phone.theme = DayTheme.DUSK
        phone.took()
        phone.pass(61 * 60_000L)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun theCarsScreenHearsOfTheLightOfTheHour() {
        var told = 0
        core.onHour = { told++ }
        theHourWaitsForTheFade()
        assertNull("the fade first", core.hour())
        phone.pass(3_000)
        assertEquals(1, told)
        assertEquals("#cfe4ff", core.hour()!!.front.hex)
        core.colour(Part.ALL, "#00ff00")
        assertNull("that is a choice, and every screen knows it", core.hour())
    }

    @Test fun theHourSwitchesTheLightsOnWithNeitherTheFadeNorTheLastLight() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true,"welcomeAnimation":false,"restoreLastState":false},"version":1}"""
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        phone.fresh = true
        link()
        assertEquals(listOf("<0701>", "<10cfe4ff>", "<010107>", "<096f9ecb>", "<010204>"), phone.took())
    }

    private val promise get() = SceneJson.write(Scene(true, Light("#2e6bff", 6), Light("#0b2b8a", 3), null, "cobalt-cruise"), 50)

    /** What the steering wheel's wish does: it is kept, and on its way to the lights. */
    private fun wish(s: Scene, at: Long) {
        inTheCar(s, at)
        told("<0701>", "<01010${s.front.level}>", "<01020${s.feet.level}>")
    }

    @Test fun switchedOffFromTheQuickPanelJustBeforeTheLightsAnswerTheyStayOff() {
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.promised = promise
        phone.greeter = false
        core.begin()
        core.power(false)
        phone.took()
        phone.fresh = true
        link()
        phone.pass(3_000)
        assertFalse(now.scene.power)
        assertEquals(listOf("<0700>"), phone.took())
    }

    @Test fun whatWasJustChosenInTheCarIsTheWelcomeAndNeitherThePromiseNorTheHour() {
        for (settings in listOf("""{"state":{},"version":1}""", """{"state":{"timeOfDayTheme":true},"version":1}""")) {
            val p = Fake()
            val c = CabinCore(p)
            p.store[CabinCore.SETTINGS] = settings
            p.store[CabinCore.CHOSEN] = AMBER
            p.promised = promise
            p.greeter = false
            c.begin()
            p.store[CabinCore.CHOSEN] = SceneJson.write(Scene(true, Light("#0000ff", 7), Light("#0000ff", 4)), 9_000_000)
            c.savedElsewhere(CabinCore.CHOSEN)
            p.took()
            p.fresh = true
            c.onLights(LightsLink.State.READY, null, 1)
            p.pass(6 * 60_000L)
            assertEquals("#0000ff", c.state.value.scene.front.hex)
            assertEquals("<100000ff>", p.took().last { it.startsWith("<10") })
        }
    }

    @Test fun aWishForMoreLightAtNightIsNotLoweredWhenTheLightsAnswer() {
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.greeter = false
        core.begin()
        wish(Scene(true, Light("#ff8a3d", 9), Light("#c22f06", 9)), 9_000_000)
        phone.took()
        phone.fresh = true
        link()
        assertEquals(listOf("<010109>", "<010209>"), levels())
    }

    @Test fun theMusicLeftOnSinceLastNightStillEndsNoBrighterThanTheNight() {
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        open()
        core.music(true)
        // the next day: the greeting by daylight, and then it gets dark on the way
        phone.dark = false
        phone.most = intArrayOf(9, 9)
        told("<010109>", "<010209>", greeting = true)
        phone.pass(3_600_000L)
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        phone.took()
        core.music(false)
        assertEquals(listOf("<010105>", "<010203>"), levels())
    }

    @Test fun switchedOnAfterDarkTheyDoNotBeginWithTheDaysBrightness() {
        open()
        told("<010109>", "<010209>")
        core.power(false)
        core.inFront(false)
        core.onLights(LightsLink.State.IDLE, null, 1)
        phone.pass(5 * 3_600_000L)
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        phone.took()
        core.power(true) // the quick switch, before the lights answer
        assertEquals(listOf("<010105>", "<010203>"), levels())
    }

    @Test fun aBrightnessTriedInTheMorningDoesNotCountInTheEvening() {
        open(linked = false)
        core.levels(9, 9)
        core.inFront(false)
        phone.pass(8 * 3_600_000L)
        phone.dark = true
        phone.most = intArrayOf(5, 3)
        core.inFront(true)
        core.colour(Part.ALL, "#00ff00")
        phone.took()
        phone.fresh = true
        link()
        assertEquals(listOf("<010105>", "<010203>"), levels())
    }

    @Test fun afterAStopTheColoursThatWanderedAreTheOwnersAgain() {
        open()
        core.drift(true)
        phone.pass(30_000)
        drop()
        phone.pass(8 * 60_000L)
        assertEquals("#ff8a3d", now.scene.front.hex)
        phone.took()
        link(2)
        assertEquals("<10ff8a3d>", phone.took().last { it.startsWith("<10") })
    }

    @Test fun aGlanceOnTheWayDoesNotPutTheNextHourOff() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        phone.car = true
        core.riding(true)
        core.inFront(false)
        core.onLights(LightsLink.State.IDLE, null, 1)
        phone.theme = DayTheme.DUSK
        phone.pass(3 * 60_000L)
        link(2) // Ambiance was opened on the car's screen for a moment
        core.onLights(LightsLink.State.IDLE, null, 2)
        phone.took()
        phone.pass(2 * 60_000L)
        assertEquals("<10ff8a3d>", phone.took().first())
    }

    @Test fun aDriveBegunWithTheMusicGoesOnWithTheHourWhenItEnds() {
        for (onThePhone in listOf(true, false)) {
            val p = Fake()
            val c = CabinCore(p)
            p.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
            p.store[CabinCore.CHOSEN] = AMBER
            p.theme = DayTheme.NIGHT
            c.begin()
            c.inFront(true)
            p.fresh = true
            c.onLights(LightsLink.State.READY, null, 1)
            p.pass(3_000)
            assertEquals("#c2571f", c.state.value.scene.front.hex)
            c.music(true)
            c.onLights(LightsLink.State.CONNECTING, null, 1)
            // the next morning a song plays as the car connects
            p.pass(12 * 3_600_000L)
            p.theme = DayTheme.DAY
            p.fresh = true
            c.onLights(LightsLink.State.READY, null, 2)
            p.took()
            if (onThePhone) c.music(false) else { p.musicOn = false; c.musicIs(false) }
            assertEquals("#cfe4ff", c.state.value.scene.front.hex)
            assertEquals("<10cfe4ff>", p.took().last { it.startsWith("<10") })
            p.theme = DayTheme.DUSK
            p.pass(6 * 60_000L)
            assertEquals("<10ff8a3d>", p.took().last { it.startsWith("<10") })
        }
    }

    @Test fun aChoiceStandsThoughAndroidHasRestartedAmbianceOnTheWay() {
        phone.store[CabinCore.SETTINGS] = """{"state":{"timeOfDayTheme":true},"version":1}"""
        phone.store[CabinCore.CHOSEN] = AMBER
        phone.car = true
        core.begin() // a new process, the same drive
        core.riding(true)
        link()
        phone.took()
        phone.pass(61 * 60_000L)
        assertEquals(emptyList<String>(), phone.took())
    }

    @Test fun coloursThatWanderOnTheCarsScreenAreNotTheHoursToEnd() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        phone.car = true
        phone.theme = DayTheme.DUSK
        phone.took()
        repeat(8) {
            told("<10112233>", "<09332211>")
            phone.pass(60_000L)
        }
        assertEquals(emptyList<String>(), phone.took())
    }

    /** The car's screen knows the owner's look, not the light of the hour: one part touched there, and both are as the screens show. */
    @Test fun onePartTouchedInTheCarBringsTheOtherOutOfTheLightOfTheHour() {
        theHourWaitsForTheFade()
        phone.pass(3_000)
        phone.took()
        told("<09ffff00>")
        inTheCar(Scene(true, Light("#ff8a3d", 7), Light("#ffff00", 4), null, null, 4), 9_000_000)
        assertEquals(listOf("<0701>", "<10ff8a3d>", "<010107>", "<09ffff00>", "<010204>"), phone.took())
        told("<09ff0000>")
        inTheCar(Scene(true, Light("#ff8a3d", 7), Light("#ff0000", 4), null, null, 4), 9_100_000)
        assertEquals("once is enough", emptyList<String>(), phone.took())
    }

    @Test fun theFadeHasTheLastWordOnTheBrightness() {
        phone.fresh = true
        phone.most = intArrayOf(5, 3)
        phone.store[CabinCore.CHOSEN] = AMBER
        core.begin()
        core.inFront(true)
        link()
        told("<010107>", "<010204>")
        phone.pass(2_400)
        assertEquals(Levels(5, 3), now.lit)
    }

    @Test fun aMoodTappedInTheCarIsKeptThoughAFingerIsAtTheBrightnessHere() {
        open()
        core.levels(6, 3)
        phone.pass(100)
        told("<102e6bff>", "<010106>", "<090b2b8a>", "<010203>")
        inTheCar(cobalt, 9_000)
        core.levels(5, 2)
        phone.pass(250)
        assertEquals("the car's light, as bright as the finger left it", cobalt.at(Levels(5, 2)), now.scene)
        assertEquals("cobalt-cruise", phone.chosen()!!.getString("moodId"))
        assertEquals(5, phone.chosen()!!.getJSONObject("zones").getJSONObject("1").getInt("brightness"))
    }

    @Test fun butAColourChosenHereAfterItStands() {
        open()
        core.levels(6, 3)
        phone.pass(100)
        inTheCar(cobalt, 9_000)
        core.colour(Part.ALL, "#00ff00")
        phone.pass(250)
        assertEquals("#00ff00", now.scene.front.hex)
        assertEquals("#00ff00", phone.chosen()!!.getJSONObject("zones").getJSONObject("1").getString("hex"))
    }

    @Test fun aLightFromTheCarIsOneToGoBackTo() {
        open()
        core.take(cobalt)
        phone.pass(250)
        inTheCar(Scene(true, Light("#ff2436", 8), Light("#ff5a0a", 5), null, "kinetic-red", 4), 9_000)
        assertTrue(now.canGoBack)
        core.goBack()
        assertEquals("one back, not two", "cobalt-cruise", now.scene.moodId)
    }

    @Test fun goingBackIsAsBrightAsTheSliderLeftIt() {
        atNight()
        core.levels(7, 4)
        phone.pass(250)
        core.take(cobalt)
        phone.pass(250)
        phone.took()
        core.goBack()
        assertEquals(listOf("<010107>", "<010204>"), levels())
    }

    @Test fun whatIsKeptIsAsBrightAsItIsThere() {
        atNight()
        val kept = core.saveLook("Evening")
        assertEquals(3 to 2, kept.front.level to kept.feet.level)
        assertEquals("and is known as kept", kept, now.kept())
    }

    private companion object {
        const val AMBER = """{"power":true,"zones":{"1":{"hex":"#ff8a3d","brightness":7},"2":{"hex":"#c22f06","brightness":4}},"mode":null,"moodId":"ember-drift","speed":4,"at":77}"""
        const val OFF = """{"power":false,"zones":{"1":{"hex":"#ff8a3d","brightness":7},"2":{"hex":"#c22f06","brightness":4}},"mode":null,"moodId":null,"speed":3,"at":78}"""
    }
}
