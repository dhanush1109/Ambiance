package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Scene
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The owner's own phrases, in the place and the words the page keeps them in. */
class PhrasesTest {
    private var kept: String? = null
    private val phrases = Phrases({ kept }, { kept = it })
    private val scene = Scene(power = true, front = Light("#010203", 4), feet = Light("#040506", 2), effect = Effect("rgb", 25, "Breathing"), speed = 5)

    /** As maps and lists, in which the order of the keys is no matter. */
    private fun plain(v: Any?): Any? = when (v) {
        is JSONObject -> v.keys().asSequence().associateWith { plain(v.get(it)) }
        is JSONArray -> List(v.length()) { plain(v.get(it)) }
        else -> v
    }

    private fun plain(json: String?) = plain(JSONObject(json!!))

    @Test
    fun writesAsThePageDoes() {
        phrases.teach(" Nani’s house! ", scene)
        // what the page wrote for the same phrase and the same lights (usePhrasesStore.teach, with lookNow())
        val page = """{"state":{"taught":{"nanis house":{"look":{"power":true,"zones":{"1":{"hex":"#010203","brightness":4},"2":{"hex":"#040506","brightness":2}},
            "mode":{"family":"rgb","index":25,"name":"Breathing"},"moodId":null,"speed":5,"at":0},"say":"Nani’s house!"}}},"version":1}"""
        assertEquals(plain(page), plain(kept))
        assertEquals(mapOf("nanis house" to Taught(scene, "Nani’s house!")), phrases.taught())
    }

    @Test
    fun leavesAloneWhatItDoesNotKnow() {
        kept = """{"state":{"taught":{"goa":{"look":{"power":true,"zones":{"1":{"hex":"#010203","brightness":4},"2":{"hex":"#040506","brightness":2},"9":7},"mode":null,"moodId":"ash-rose","speed":2,"at":0},
            "say":"Goa","since":3},"broken":{"look":{"power":true}},"odd":"?"},"other":[1]},"version":4,"more":{"a":1}}"""
        val before = plain(kept)
        assertEquals(setOf("goa"), phrases.taught().keys)
        phrases.teach("home", scene)
        assertEquals(setOf("goa", "home"), phrases.taught().keys)
        val after = JSONObject(kept!!)
        after.getJSONObject("state").getJSONObject("taught").remove("home")
        assertEquals(before, plain(after))
        phrases.forget()
        assertEquals(plain("""{"state":{"taught":{},"other":[1]},"version":4,"more":{"a":1}}"""), plain(kept))
        assertEquals(emptyMap<String, Taught>(), phrases.taught())
    }

    @Test
    fun startsAfreshWhereThereIsNothingToRead() {
        assertEquals(emptyMap<String, Taught>(), phrases.taught())
        for (nothing in listOf("", "{", "[]", "null", "{}", """{"state":null}""")) {
            kept = nothing
            assertEquals(nothing, emptyMap<String, Taught>(), phrases.taught())
            phrases.teach("home", scene)
            assertEquals(nothing, setOf("home"), phrases.taught().keys)
        }
        kept = null
        phrases.teach(" ... ", scene)
        assertNull("no words, no phrase", kept)
    }

    @Test
    fun keepsTheNewestSixty() {
        val keys = List(60) { "p$it" }
        assertEquals(listOf("p0"), Phrases.tooMany(keys))
        assertEquals(emptyList<String>(), Phrases.tooMany(keys.drop(1)))
        for (i in 1..70) phrases.teach("phrase number $i", scene)
        assertEquals(60, phrases.taught().size)
        assertTrue("phrase number 70" in phrases.taught())
    }

    @Test
    fun oneTaughtAgainIsTheNewer() {
        phrases.teach("home", scene)
        phrases.teach("Home!", scene.copy(power = false))
        assertEquals(mapOf("home" to Taught(scene.copy(power = false), "Home!")), phrases.taught())
    }
}
