package com.ambiance.hycross.cabin

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The owner's moods as a file for another phone with Ambiance on it, and what such a file brings. It comes from outside, by
 * way of other apps: nothing in it is believed that this phone does not know itself. Pure.
 */
object LooksFile {
    const val NAME = "Ambiance-moods.json"
    /** More than anyone has made, and no more than is read at once. */
    const val MOST_BYTES = 256 * 1024
    private const val MOST = 200
    private const val KIND = "moods"

    fun write(looks: List<SavedLook>): String = JSONObject().put("ambiance", KIND).put("version", 1).put(
        "moods", JSONArray().apply {
            for (l in looks) put(
                JSONObject().put("name", l.name).put("front", SceneJson.light(l.front)).put("feet", SceneJson.light(l.feet))
                    .put("effect", l.effect?.let(SceneJson::effect) ?: JSONObject.NULL),
            )
        },
    ).toString(1)

    /**
     * Null when it is no such file. [known]: the car has that effect, under the name this phone gives it; a mood with another
     * is left out.
     */
    fun read(text: String, known: (Effect) -> Effect?): List<SavedLook>? {
        val all = try {
            JSONObject(text).takeIf { it.optString("ambiance") == KIND }?.getJSONArray("moods") ?: return null
        } catch (_: JSONException) { return null }
        return (0 until minOf(all.length(), MOST)).mapNotNull { i ->
            try {
                val o = all.getJSONObject(i)
                val moving = SceneJson.effect(o.optJSONObject("effect"))
                val effect = if (moving == null) null else known(moving) ?: return@mapNotNull null
                val name = o.optString("name").filterNot { it.isISOControl() }.trim().take(40).ifEmpty { "Mood" }
                SavedLook("", name, SceneJson.light(o.getJSONObject("front")), SceneJson.light(o.getJSONObject("feet")), effect, 0L)
            } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
        }
    }
}
