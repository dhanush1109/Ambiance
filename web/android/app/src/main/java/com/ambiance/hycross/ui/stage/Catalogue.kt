package com.ambiance.hycross.ui.stage

import android.content.Context
import com.ambiance.hycross.cabin.Auto
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.ui.home.Colours
import com.ambiance.hycross.ui.light.Movement
import org.json.JSONArray
import org.json.JSONObject

/** A ready-made look. */
class Mood(val id: String, val name: String, val about: String, val front: Light, val feet: Light)

/** One of the car's own effects, by the name a person would give it. */
class Moving(val effect: Effect, val label: String, val motion: String, val colours: List<String>, val has: List<String>)

class EffectGroup(val key: String, val title: String, val about: String, val effects: List<Moving>)

class Shade(val key: String, val name: String, val hex: String?, val has: List<String>)

/** Everything there is to choose from (assets/ambiance.json, written by web/scripts/native-data.mjs from the page's own lists). */
class Catalogue private constructor(root: JSONObject) {
    val moods: List<Mood> = root.getJSONArray("moods").map { o ->
        fun light(k: String) = o.getJSONObject(k).let { Light(it.getString("hex"), it.getInt("brightness")) }
        Mood(o.getString("id"), o.getString("name"), o.getString("about"), light("front"), light("feet"))
    }
    val shades: List<Shade> = root.getJSONArray("shades").map { o ->
        Shade(o.getString("key"), o.getString("name"), if (o.isNull("hex")) null else o.getString("hex"), o.getJSONArray("has").words())
    }
    /** How many of a group are shown before "show all". */
    val first: Int = root.getInt("first")
    val groups: List<EffectGroup> = root.getJSONArray("groups").map { g ->
        EffectGroup(
            g.getString("key"), g.getString("title"), g.getString("about"),
            g.getJSONArray("effects").map { e ->
                Moving(
                    Effect(e.getString("family"), e.getInt("index"), e.getString("name")), e.getString("label"), e.getString("motion"),
                    e.getJSONArray("colours").words(), e.getJSONArray("has").words(),
                )
            },
        )
    }
    private val byId = groups.flatMap { it.effects }.associateBy { it.effect.id }
    private val movements = HashMap<String, Movement>()

    fun moving(e: Effect): Moving? = byId[e.id]

    /** What an effect is called on the screen, whoever started it. */
    fun label(e: Effect): String = if (e.listens) "Moves with the sound in the car" else moving(e)?.label ?: e.name

    /** The colours an effect goes through, as far as its name tells. */
    fun colours(e: Effect): List<String> = if (e.listens) LISTENING else moving(e)?.colours ?: listOf("#ffffff")

    fun movement(e: Effect): Movement = movements.getOrPut(e.id) { Movement(Movement.kind(if (e.listens) "flash" else moving(e)?.motion ?: "flow"), colours(e)) }

    fun mood(id: String?): Mood? = moods.firstOrNull { it.id == id }

    /** The light of the moment, in a few words. */
    fun caption(s: CabinState): String {
        val c = s.scene
        return when {
            s.music -> "The lights follow the music"
            !c.power -> "The lights are off"
            c.effect != null -> label(c.effect)
            s.auto == Auto.DRIFT -> "Wandering through the colours"
            c.moodId != null -> mood(c.moodId)?.name ?: ""
            else -> {
                val a = Colours.name(c.front.hex)
                val b = Colours.name(c.feet.hex)
                if (a == b) a else "$a, with ${b.lowercase()} at the feet"
            }
        }
    }

    companion object {
        private val LISTENING = listOf("#ff2d2d", "#ffd426", "#26e06b", "#2e6bff", "#a855f7")
        @Volatile private var made: Catalogue? = null

        fun of(ctx: Context): Catalogue = made ?: synchronized(this) {
            made ?: Catalogue(JSONObject(ctx.applicationContext.assets.open("ambiance.json").use { String(it.readBytes(), Charsets.UTF_8) })).also { made = it }
        }

        /** For tests. */
        fun parse(json: String) = Catalogue(JSONObject(json))

        private fun <T> JSONArray.map(f: (JSONObject) -> T): List<T> = List(length()) { f(getJSONObject(it)) }
        private fun JSONArray.words(): List<String> = List(length()) { getString(it) }
    }
}
