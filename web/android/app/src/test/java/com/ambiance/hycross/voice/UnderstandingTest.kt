package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.cabin.SceneJson
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The phone must take a wish as the car's screen does, which is still the page. What the page makes of some thousands of
 * them is in a file it wrote itself (web/scripts/voice-fixture.mjs); here is what this side makes of the same.
 */
class UnderstandingTest {
    private val page = JSONObject(javaClass.getResource("/voice/wishes-as-the-page-reads-them.json")!!.readText())

    private fun rows(name: String): List<JSONArray> = page.getJSONArray(name).let { a -> List(a.length()) { a.getJSONArray(it) } }
    private fun JSONArray.texts(): List<String> = List(length()) { getString(it) }

    /** What the page's own tables hold, as [Words] would. */
    private fun table(name: String): Map<String, Any> = page.getJSONObject("words").getJSONObject(name).let { t -> t.keys().asSequence().associateWith { t.get(it) } }

    private val contexts: List<WishContext> = page.getJSONArray("contexts").let { a -> List(a.length()) { context(a.getJSONObject(it)) } }

    private fun context(o: JSONObject): WishContext {
        val last = o.optJSONObject("last")
        val saved = o.optJSONArray("saved") ?: JSONArray()
        val taught = o.optJSONObject("taught") ?: JSONObject()
        fun light(o: JSONObject) = Light(o.getString("hex"), o.getInt("brightness"))
        return WishContext(
            SceneJson.read(o.optJSONObject("look")?.toString())?.scene,
            Last(last?.opt("colour") as? String, last?.optInt("by") ?: 0, last?.optInt("zone")?.let { z -> Part.entries.find { it.zone == z } }),
            List(saved.length()) { i -> saved.getJSONObject(i).let { SavedLook(it.getString("id"), it.getString("name"), light(it.getJSONObject("z1")), light(it.getJSONObject("z2")), null, 0) } },
            // through the same reading as the phone's own store
            Phrases({ JSONObject().put("state", JSONObject().put("taught", taught)).toString() }, {}).taught(),
        )
    }

    private fun List<Action>.line() = joinToString(" + ") { it.line() }
    private fun onOff(on: Boolean) = if (on) "on" else "off"

    /** An action in a line, as voice-fixture.mjs writes one. */
    private fun Action.line(): String = when (this) {
        is Action.Colour -> "colour ${part.zone} $hex ${level ?: "-"} ${of ?: "-"}"
        is Action.Bright -> "bright ${part.zone} ${if (to != null) "to $to" else "by $by"}"
        is Action.Power -> "power ${onOff(on)}"
        is Action.Music -> "music ${onOff(on)}"
        is Action.Drift -> "drift ${onOff(on)}"
        is Action.Mood -> "mood $id ${part.zone}"
        is Action.Cabin -> "cabin $id"
        is Action.Saved -> "saved $id"
        is Action.Design -> "design $id"
        is Action.Theme -> "theme $id"
        is Action.Take -> scene.run {
            val moving = effect?.run { "$family/$index/$name" }
            "look ${onOff(power)} ${front.hex} ${front.level} ${feet.hex} ${feet.level} ${moving ?: "-"} ${moodId ?: "-"} $speed"
        }
        is Action.Run -> effect.run { if (listens) "listen" else "effect $family $index $name" }
        is Action.Speed -> "speed $by"
        is Action.Still -> "still"
        is Action.Afterglow -> "afterglow"
        is Action.Undo -> "undo"
        is Action.Leave -> "leave $front $feet"
        is Action.None -> "nothing"
        is Action.Help -> "help"
        is Action.Surprise -> "surprise ${part.zone}"
    }

    private fun does(text: String, ctx: WishContext = contexts[1]) = Understanding.understand(text, ctx).let { if (it.sure >= Understanding.SURE) it.did.line() else "?" }

    // ------------------------------------------------------------- as the page

    @Test
    fun theWordsAreThePages() {
        fun <K, V> Map<K, V>.by(name: (K) -> String, value: (V) -> Any) = entries.associate { name(it.key) to value(it.value) }
        fun same(name: String, here: Map<String, Any>) = assertEquals(name, table(name).mapValues { "${it.value}" }, here.mapValues { "${it.value}" })
        val verb = { it: Enum<*> -> it.name.lowercase() }
        val asIs = { it: String -> it }

        same("COLOURS", Words.COLOURS.by(asIs) { JSONArray(listOf(it.hex, it.words)) })
        same("IDEAS", Words.IDEAS.by(asIs) { JSONArray(listOf(it.front, it.feet, it.frontLevel, it.feetLevel, it.words)) })
        same("EFFECTS", Words.EFFECTS.by(asIs) { JSONArray(listOf(it.family, it.index, it.words)) })
        same("ZONES", Words.ZONES.by({ "${it.zone}" }, { it }))
        same("ACTS", Words.ACTS.by(verb) { it })
        same("AMOUNTS", Words.AMOUNTS.by({ "$it" }, { it }))
        same("THINGS", Words.THINGS.by(verb) { it })
        same("DESIGNS", Words.DESIGNS)
        same("THEMES", Words.THEMES)
        same("LOOKS", Words.LOOKS)
        same("CABIN", Words.CABIN.by(asIs) { JSONArray(listOf(it.first, it.second)) })
        same("SAYINGS", Words.SAYINGS.by({ if (it == Saying.MUSIC_ON) "musicOn" else it.name.lowercase() }, { it }))
        val words = page.getJSONObject("words")
        assertEquals(words.getString("NOT"), Words.NOT)
        assertEquals(words.getString("AND"), Words.AND)
        assertEquals(words.getString("FILLER"), Words.FILLER)
        assertEquals(words.getString("FLASHING"), Words.FLASHING)
        assertEquals(words.getString("OTHER"), Words.OTHER)
        val moods = page.getJSONObject("moods")
        assertEquals(moods.keys().asSequence().associateWith { id -> moods.getJSONArray(id).let { Words.Mood(it.getString(0), it.getString(1), it.getString(2)) } }, Words.MOODS)
    }

    @Test
    fun writesAndCountsLettersAsThePageDoes() {
        for (r in rows("normalised")) assertEquals("\"${r.getString(0)}\"", r.getString(1), Understanding.normalise(r.getString(0)))
        for (r in rows("distances")) {
            val most = r.getInt(2)
            // over that the page goes on counting, and nobody asks
            assertEquals("$r", minOf(r.getInt(3), most + 1), Understanding.distance(r.getString(0), r.getString(1), most))
        }
    }

    @Test
    fun takesEveryWishAsThePageDoes() {
        val other = ArrayList<String>()
        val cases = rows("cases")
        for (c in cases) {
            val said = c.get(1).let { if (it is JSONArray) it.texts() else listOf(it as String) }
            val r = Understanding.understand(said, contexts[c.getInt(0)])
            val choices = c.optJSONArray(5) ?: JSONArray()
            val theirs = listOf(c.getDouble(2), c.getString(3), c.getString(4), List(choices.length()) { choices.getJSONArray(it).texts() })
            val ours = listOf(r.sure, r.say, r.did.line(), r.choices.map { listOf(it.say, it.did.line()) })
            if (ours != theirs) other += "$said in ${c.getInt(0)}\n  page: $theirs\n  here: $ours"
        }
        println("${cases.size} wishes, ${other.size} differ")
        assertTrue("${cases.size} wishes", cases.size > 9_000)
        assertEquals("${other.size} of ${cases.size} differ:\n${other.take(20).joinToString("\n")}\n", 0, other.size)
    }

    // ------------------------------------- what the page's test/voice.test.js says of it, too

    @Test
    fun neverStartsWhatItIsToldNotTo() {
        for (p in listOf("no music", "don't follow the music", "do not dance to the music", "bina music ke", "music nahi", "गाने के साथ मत चलाओ", "म्यूजिक नहीं", "mat chalao music")) {
            assertEquals(p, "music off", does(p))
        }
        assertEquals("still", does("don't listen"))
        assertEquals("drift off", does("no drift please"))
        for (p in listOf("no afterglow", "afterglow off", "afterglow band karo", "stop afterglow", "आफ्टरग्लो बंद करो")) assertEquals("$p: not lights off", "nothing", does(p))
        assertEquals("the colour is wanted", "colour 3 #1c55ff - blue + music off", does("blue and no music"))
        assertEquals("the music is wanted, the blue is not", "music on", does("follow the music, not blue"))
        assertEquals("nothing", does("dont stop the music"))
    }

    @Test
    fun surprises() {
        for (p in listOf("surprise me", "Surprise me!", "please surprise me bro", "suprise me", "सरप्राइज मी", "सरप्राइज करो", "kuch naya karo", "kuch naya dikhao", "कुछ नया दिखाओ", "something new", "something different please")) {
            assertEquals(p, listOf(Action.Surprise(Part.ALL)), Understanding.understand(p).let { if (it.sure >= Understanding.SURE) it.did else emptyList() })
        }
        assertEquals(listOf(Action.Surprise(Part.FRONT)), Understanding.understand("surprise me in front").did)
        assertEquals("a wish is no surprise", "colour 3 #1c55ff - blue", does("surprise me with something blue"))
        assertEquals("nothing", does("don't surprise me"))
        assertEquals("?", does("my brother has a surprise party tomorrow evening"))
        for (p in listOf("change the colour", "colour change karo", "rang badlo", "रंग बदल दो")) assertEquals(p, "surprise 3", does(p))
        assertEquals("nothing", does("dont change the colour"))
    }

    private fun all(does: String, vararg said: String) {
        for (p in said) assertEquals(p, does, does(p))
    }

    @Test
    fun knowsTheWordsOfEverydayWishes() {
        all("colour 3 #1230a8 - navy", "navy blue", "navy blue kar do", "dark blue", "गहरा नीला")
        all("colour 3 #ff1a2e 3 red", "gehra laal", "गहरा लाल", "gehri laal light")
        assertEquals("colour 3 #ff1a2e 3 red", does("deep red", contexts[0])) // elsewhere the owner has a look called "Red"
        all("colour 2 #1c55ff - blue", "door handles blue", "darwaze ke handle neele karo", "दरवाजे के हैंडल नीले")
        all("power off", "लाइटें बंद करो", "dono band karo", "bilkul band kar do")
        all("colour 1 #b5501a 2 sleep + colour 2 #3a1530 1 sleep", "नींद आ रही है", "neend aa rahi hai")
        all("colour 3 #ff4fa5 - pink", "hot pink", "baby pink")
        all("colour 3 #ffa07a - peach", "rose gold")
        all("colour 1 #ff1a2e - red + colour 2 #1c55ff - blue", "both red and blue")
        all("music on", "gaane ke hisaab se chalao", "गाना बजाओ")
        all("colour 1 #ff9a4a 5 warm + colour 2 #b5471a 3 warm", "thand lag rahi hai", "i am cold")
    }

    @Test
    fun findsTheBrightWhiteLookByItsNameAndByTheOneItHad() {
        all("mood clear-cabin 3", "bright white", "make it bright white", "put on bright white", "bright white light please", "clear cabin", "clear cabin please")
        all("colour 1 #ffffff 9 white + colour 2 #1c55ff 9 blue", "bright white and blue")
        all("colour 1 #ffffff 9 white", "bright white in front")
        all("colour 3 #ffffff 9 white", "super bright white", "tez safed")
    }

    @Test
    fun saysItInTheWordsOfTheScreens() {
        val after = WishContext(now = contexts[1].now, last = Last(colour = "#ff1a2e"))
        for ((said, reply) in listOf(
            "red and blue" to "Front red · feet blue", "Aage laal, neeche neela" to "Red, front · Blue, feet", "handles off" to "Off, feet", "the back too" to "Feet too",
            "drift" to "Wandering", "stop the drift" to "Still again", "follow the music" to "The lights follow the music", "no music" to "The lights are yours again",
            "clear cabin" to "Bright White",
        )) assertEquals(said, reply, Understanding.understand(said, after).say)
    }

    @Test
    fun tenIsAllOfIt() {
        all("bright 3 to 9", "brightness 10", "brightness ten", "level 10", "10 kar do", "दस कर दो", "set it to 10", "100 kar do")
        all("bright 3 to 1", "brightness 10 percent", "10%", "brightness level 10 percent", "brightness 12", "dim it to 10")
        all("bright 3 to 5", "5 kar do", "make it 5", "brightness 50")
        all("bright 1 to 5 + bright 2 to 3", "aage 5 peeche 3 karo")
        all("?", "make it two colours", "set the mood for two", "speed 5 karo", "ek do teen")
    }

    @Test
    fun tellsHowItIsFromHowItShouldBe() {
        all("bright 3 by 2", "light kam hai", "roshni kam lag rahi hai", "लाइट कम है", "it is dark in here", "the light is dim", "अंधेरा हो रहा है")
        all("bright 3 by -2", "light zyada hai", "roshni zyada hai kam karo", "लाइट ज्यादा है", "its so bright", "light kam karni hai", "make it darker")
        all("bright 3 by -3", "not so bright", "itna tez nahi")
        all("colour 1 #ff1fb0 9 party + colour 2 #2b3cff 7 party + bright 3 by -3", "party but not too bright")
        assertTrue("less of the blue", does("its too blue").startsWith("colour 2 #") && does("bahut neela hai") == does("its too blue"))
    }

    @Test
    fun endsWhatIsNamedAndDoesNotStartIt() {
        all("leave #ff1fb0 #2b3cff", "party mode off", "party mode band karo")
        all("leave ${Words.MOODS.getValue("velvet-hour").run { "$front $feet" }}", "velvet hour off")
        all("leave #0a0b20 #0c0d20", "goa trip off")
        all("power off", "turn off the blue light", "neeli light band karo", "party lights off")
        all("still", "effect band karo", "turn off the animation")
        all("speed -1", "speed kam karo", "स्पीड कम करो")
        all("speed 1", "speed badhao", "increase the speed")
        all("bright 2 to 0", "turn off the blue at the back")
    }

    @Test
    fun bringsBackThePartThatWasTurnedOff() {
        val now = contexts[1].now!!
        val dark = WishContext(now.copy(feet = now.feet.copy(level = 0)))
        assertEquals("power on + bright 2 to 5", does("turn on the back lights", dark))
        assertEquals("the back is off because someone wanted that", "power on", does("lights on", dark))
        assertEquals("power on", does("turn on the back lights"))
    }

    @Test
    fun knowsTheAppsOwnWords() {
        all("drift off", "stop wandering", "wandering off")
        all("drift on", "wandering", "start wandering")
        all("still", "stop listening", "stand still")
        all("listen", "listening", "let the lights listen")
    }

    @Test
    fun warmsWhoSaysThatItIsCold() {
        all("colour 1 #ff9a4a 5 warm + colour 2 #b5471a 3 warm", "it is cold", "its cold in here", "its a bit cold", "bahut thand hai", "ठंड है", "light thandi hai")
        all("colour 1 #dff1ff 7 snow + colour 2 #6fb4ff 4 snow", "its hot in here", "bahut garam hai", "गर्मी है", "something cold")
        all("colour 3 #ff4fa5 - pink", "the light is hot pink")
    }

    @Test
    fun leavesOtherTalkAlone() {
        all("?", "i was wondering", "turn right", "bhook lag rahi hai", "pyaas lag rahi hai", "प्यास लग रही है", "kaise ho", "chalo", "खाना लगा दो")
    }

    // ------------------------------------------------- one wish after another

    @Test
    fun knowsWhatABitMoreIsAbout() {
        fun after(first: String, then: String) = does(then, WishContext(now = contexts[1].now, last = Understanding.remember(Understanding.understand(first, contexts[1]).did)))
        assertEquals("bright 3 by -1", after("dim the lights", "a bit more"))
        assertEquals("bright 3 by -1", after("dim the lights", "thoda aur"))
        assertEquals("bright 3 by 1", after("brighter", "थोड़ा और"))
        assertEquals("bright 1 by -2", after("dim the front", "more"))
        assertEquals("colour 2 #ff1a2e - -", after("aage laal", "peeche bhi"))
        assertEquals("colour 2 #ff1a2e - -", after("आगे लाल", "पीछे भी"))
        assertEquals("?", after("lights on", "a bit more"))
        assertEquals(Last("#ff1a2e", -2, Part.FEET), Understanding.remember(Understanding.understand("red and dim the back").did))
    }
}
