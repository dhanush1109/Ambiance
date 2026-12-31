package com.ambiance.hycross.voice

import android.content.Context
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.cabin.Scene
import com.ambiance.hycross.cabin.SceneJson
import org.json.JSONException
import org.json.JSONObject

/**
 * Words of the owner's own, and the look each stands for ("Nani's house"). Kept on the phone, in the page's own place and
 * format (web/src/state/phrasesStore.js, key "ambiance.phrases"): what is taught here is known on the car's screen too,
 * and the other way round. So it is read afresh each time, and what is in there that this does not know stays in there.
 */
class Phrases(private val load: () -> String?, private val save: (String) -> Unit) {

    /** By phrase, as [Understanding.normalise] leaves it. */
    fun taught(): Map<String, Taught> {
        val taught = all().optJSONObject("state")?.optJSONObject("taught") ?: return emptyMap()
        return taught.names.mapNotNull { key ->
            val one = taught.optJSONObject(key) ?: return@mapNotNull null
            val look = SceneJson.read(one.optJSONObject("look")?.toString()) ?: return@mapNotNull null
            key to Taught(look.scene, SceneJson.text(one, "say"))
        }.toMap()
    }

    fun teach(text: String, scene: Scene) {
        val key = Understanding.normalise(text)
        if (key.isEmpty()) return
        change { taught ->
            taught.remove(key) // it goes last, with the newest
            for (old in tooMany(taught.names)) taught.remove(old)
            taught.put(key, JSONObject().put("look", JSONObject(SceneJson.write(scene, 0))).put("say", text.trim()))
        }
    }

    fun forget() = change { taught -> for (key in taught.names) taught.remove(key) }

    private fun change(how: (taught: JSONObject) -> Unit) {
        val all = all()
        val state = all.optJSONObject("state") ?: JSONObject().also { all.put("state", it) }
        how(state.optJSONObject("taught") ?: JSONObject().also { state.put("taught", it) })
        save(all.toString())
    }

    private fun all(): JSONObject =
        try { load()?.let { JSONObject(it) } } catch (_: JSONException) { null } ?: JSONObject().put("version", 1)

    companion object {
        const val KEY = "ambiance.phrases"
        private const val KEEP = 60

        fun of(ctx: Context): Phrases {
            val store = PageStore.of(ctx)
            return Phrases({ store.getString(KEY, null) }, { store.edit().putString(KEY, it).apply() })
        }

        private val JSONObject.names get() = keys().asSequence().toList()

        /** Which of [keys], oldest first as Android's JSONObject keeps them, make way for one more. */
        internal fun tooMany(keys: List<String>): List<String> = keys.dropLast(KEEP - 1)
    }
}
