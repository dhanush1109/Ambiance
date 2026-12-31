package com.ambiance.hycross.cabin

import org.json.JSONException
import org.json.JSONObject

/** The lamps that can be told apart: the front cabin (dash, vents, door lines and pockets), and the handles and feet. */
enum class Part(val zone: Int) { ALL(3), FRONT(1), FEET(2) }

/** A colour as "#rrggbb", and how bright, 0 to 9. */
data class Light(val hex: String, val level: Int)

/** How bright the two parts are, 0 to 9. */
data class Levels(val front: Int, val feet: Int) {
    fun of(part: Part): Int = if (part == Part.FEET) feet else front
    fun with(part: Part, level: Int) = Levels(if (part == Part.FEET) front else level, if (part == Part.FRONT) feet else level)
    fun atMost(most: IntArray) = Levels(minOf(front, most[0]), minOf(feet, most[1]))
}

/** Light that moves by itself: one of the car's 199 effects, or its lamps listening to the cabin ([LISTEN]). */
data class Effect(val family: String, val index: Int, val name: String) {
    val id: String get() = "$family:$index"
    val listens: Boolean get() = family == MIC

    companion object {
        const val MIC = "mic"
        val LISTEN = Effect(MIC, 1, "Lights listen")
    }
}

/** What the cabin shows: all of it, as it was last told. The lights themselves never answer. */
data class Scene(
    val power: Boolean = false,
    val front: Light = Light(START, 5),
    val feet: Light = Light(START, 5),
    val effect: Effect? = null,
    val moodId: String? = null,
    val speed: Int = 3,
) {
    fun light(part: Part): Light = if (part == Part.FEET) feet else front

    val levels: Levels get() = Levels(front.level, feet.level)
    fun at(l: Levels): Scene = if (l == levels) this else copy(front = front.copy(level = l.front), feet = feet.copy(level = l.feet))

    fun with(part: Part, change: (Light) -> Light): Scene = copy(
        front = if (part == Part.FEET) front else change(front),
        feet = if (part == Part.FRONT) feet else change(feet),
    )

    companion object {
        const val START = "#ff8a3d"
    }
}

/** A look the owner keeps. */
data class SavedLook(val id: String, val name: String, val front: Light, val feet: Light, val effect: Effect?, val at: Long)

/**
 * The page's own formats (web/src/services/chosenLook.js, state/favoritesStore.js): the car's screen and version 1
 * read what is written here, and the other way round.
 */
object SceneJson {
    private val HEX = Regex("#[0-9a-fA-F]{6}")

    /** A chosen look with its time and who chose it ("greeting": Ambiance itself). */
    class Chosen(val scene: Scene, val at: Long, val by: String?)

    fun write(s: Scene, at: Long): String = JSONObject()
        .put("power", s.power)
        .put("zones", JSONObject().put("1", light(s.front)).put("2", light(s.feet)))
        .put("mode", s.effect?.let(::effect) ?: JSONObject.NULL)
        .put("moodId", if (s.effect != null || s.moodId == null) JSONObject.NULL else s.moodId)
        .put("speed", s.speed)
        .put("at", at)
        .toString()

    fun read(saved: String?): Chosen? = try {
        val o = JSONObject(saved ?: return null)
        val zones = o.getJSONObject("zones")
        Chosen(
            Scene(
                power = o.optBoolean("power", false),
                front = light(zones.getJSONObject("1")),
                feet = light(zones.getJSONObject("2")),
                effect = effect(o.optJSONObject("mode")),
                moodId = text(o, "moodId"),
                speed = o.optInt("speed", 3).coerceIn(1, 6),
            ),
            o.optLong("at"), text(o, "by"),
        )
    } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }

    fun light(l: Light): JSONObject = JSONObject().put("hex", l.hex).put("brightness", l.level)

    fun light(o: JSONObject): Light {
        val hex = o.getString("hex")
        require(HEX.matches(hex)) { "no colour" }
        val level = o.getDouble("brightness")
        require(!level.isNaN()) { "no brightness" }
        return Light(hex.lowercase(), Math.round(level).toInt().coerceIn(0, 9))
    }

    fun effect(e: Effect): JSONObject = JSONObject().put("family", e.family).put("index", e.index).put("name", e.name)

    fun effect(o: JSONObject?): Effect? {
        val family = o?.let { text(it, "family") } ?: return null
        return Effect(family, o.optInt("index"), text(o, "name").orEmpty())
    }

    /** org.json reads a JSON null as the word "null". */
    fun text(o: JSONObject, key: String): String? = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
}
