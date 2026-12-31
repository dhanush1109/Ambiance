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
        val any = Light("#000000", 0)
        return WishContext(
            SceneJson.read(o.optJSONObject("look")?.toString())?.scene,
            Last(last?.opt("colour") as? String, last?.optInt("by") ?: 0, last?.optInt("zone")?.let { z -> Part.entries.find { it.zone == z } }),
            List(saved.length()) { i -> saved.getJSONObject(i).let { SavedLook(it.getString("id"), it.getString("name"), any, any, null, 0) } },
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
        is Action.None -> "nothing"
        is Action.Help -> "help"
        is Action.Surprise -> "surprise"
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
        same("SAYINGS", Words.SAYINGS.by({ if (it == Saying.MUSIC_ON) "musicOn" else it.name.lowercase() }, { it }))
        val words = page.getJSONObject("words")
        assertEquals(words.getString("NOT"), Words.NOT)
        assertEquals(words.getString("AND"), Words.AND)
        assertEquals(words.getString("FILLER"), Words.FILLER)
        assertEquals(words.getString("FLASHING"), Words.FLASHING)
        val moods = page.getJSONObject("moods")
        assertEquals(moods.keys().asSequence().associateWith { moods.getString(it) }, Words.MOODS)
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

    private fun List<String>.say(words: String) = any { s -> words.split('|').any { " ${Understanding.normalise(it)} " in " ${Understanding.normalise(s)} " } }

    /**
     * Where the page has it wrong: a "not" near something that is switched ("no music" starts it, "red and no music" takes the
     * red away), and "afterglow off" puts the lights out. [neverStartsWhatItIsToldNotTo] has what is right.
     */
    private fun pageMayBeWrong(said: List<String>, page: String): Boolean {
        fun things(vararg t: Thing) = t.joinToString("|") { Words.THINGS.getValue(it) }
        val switched = things(Thing.MUSIC, Thing.LISTEN, Thing.DRIFT, Thing.AFTERGLOW) + "|" + Words.SAYINGS.getValue(Saying.MUSIC_ON)
        val ends = Words.ACTS.getValue(Verb.OFF) + "|" + Words.ACTS.getValue(Verb.STOP)
        return said.say(Words.NOT) && (said.say(switched) || listOf("music on", "listen", "drift on", "afterglow").any { it in page }) ||
            said.say(ends) && said.say(things(Thing.AFTERGLOW))
    }

    @Test
    fun takesEveryWishAsThePageDoes() {
        val other = ArrayList<String>()
        var wrong = 0
        val cases = rows("cases")
        for (c in cases) {
            val said = c.get(1).let { if (it is JSONArray) it.texts() else listOf(it as String) }
            val r = Understanding.understand(said, contexts[c.getInt(0)])
            val choices = c.optJSONArray(5) ?: JSONArray()
            val theirs = listOf(c.getDouble(2), c.getString(3), c.getString(4), List(choices.length()) { choices.getJSONArray(it).texts() })
            val ours = listOf(r.sure, r.say, r.did.line(), r.choices.map { listOf(it.say, it.did.line()) })
            if (ours == theirs) continue
            if (pageMayBeWrong(said, "$theirs")) wrong++ else other += "$said in ${c.getInt(0)}\n  page: $theirs\n  here: $ours"
        }
        println("${cases.size} wishes, ${other.size} differ, and $wrong where the page is wrong")
        assertEquals("${other.size} of ${cases.size} differ:\n${other.take(20).joinToString("\n")}\n", 0, other.size)
        assertTrue("those are few: $wrong", wrong in 1..cases.size / 50)
    }

    // ------------------------------------------------------------- only here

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
