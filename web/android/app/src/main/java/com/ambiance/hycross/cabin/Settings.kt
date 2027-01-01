package com.ambiance.hycross.cabin

import org.json.JSONException
import org.json.JSONObject

/** The owner's switches, in the page's own place and format (web/src/state/settingsStore.js, key "ambiance.settings"). */
data class Settings(
    val startByItself: Boolean = true,
    val nightDim: Boolean = true,
    /** The most automatic light may be after dark. */
    val nightFront: Int = 5,
    val nightFeet: Int = 3,
    val learn: Boolean = true,
    /** The brightest the music may make the lights, 2 to 9. */
    val musicLevel: Int = 9,
    /** "both", "en-IN" or "hi-IN". */
    val voiceLanguage: String = "both",
    val carListens: Boolean = false,
    val autoReconnect: Boolean = true,
    val restoreLastState: Boolean = true,
    val welcomeAnimation: Boolean = true,
    val timeOfDayTheme: Boolean = false,
    /** A light at the feet while Ambiance listens, and during a call in the car (smart/Signs). */
    val signs: Boolean = true,
    /** Festive light on special days (smart/Days). */
    val specialDays: Boolean = true,
    val keepAwake: Boolean = false,
    val haptics: Boolean = true,
    val reduceGlass: Boolean = false,
    val reduceMotion: Boolean = false,
    val musicSync: Boolean = false,
) {
    companion object {
        private fun state(saved: String?): JSONObject? =
            try { saved?.let { JSONObject(it).optJSONObject("state") } } catch (_: JSONException) { null }

        fun read(saved: String?): Settings {
            val d = Settings()
            val s = state(saved) ?: return d
            val night = s.optJSONObject("nightLevel")
            return Settings(
                startByItself = s.optBoolean("startByItself", d.startByItself),
                nightDim = s.optBoolean("nightDim", d.nightDim),
                nightFront = (night?.optInt("1", d.nightFront) ?: d.nightFront).coerceIn(1, 9),
                nightFeet = (night?.optInt("2", d.nightFeet) ?: d.nightFeet).coerceIn(1, 9),
                learn = s.optBoolean("learn", d.learn),
                musicLevel = s.optInt("musicLevel", d.musicLevel).coerceIn(2, 9),
                voiceLanguage = SceneJson.text(s, "voiceLanguage") ?: d.voiceLanguage,
                carListens = s.optBoolean("carListens", d.carListens),
                autoReconnect = s.optBoolean("autoReconnect", d.autoReconnect),
                restoreLastState = s.optBoolean("restoreLastState", d.restoreLastState),
                welcomeAnimation = s.optBoolean("welcomeAnimation", d.welcomeAnimation),
                timeOfDayTheme = s.optBoolean("timeOfDayTheme", d.timeOfDayTheme),
                signs = s.optBoolean("signs", d.signs),
                specialDays = s.optBoolean("specialDays", d.specialDays),
                keepAwake = s.optBoolean("keepAwake", d.keepAwake),
                haptics = s.optBoolean("haptics", d.haptics),
                reduceGlass = s.optBoolean("reduceGlass", d.reduceGlass),
                reduceMotion = s.optBoolean("reduceMotion", d.reduceMotion),
                musicSync = s.optBoolean("musicSync", d.musicSync),
            )
        }

        /** [saved] with only what differs between [from] and [to] changed: the car's screen may have changed the rest. */
        fun write(saved: String?, from: Settings, to: Settings): String {
            val all = try { saved?.let { JSONObject(it) } } catch (_: JSONException) { null } ?: JSONObject().put("version", 1)
            val s = all.optJSONObject("state") ?: JSONObject().also { all.put("state", it) }
            fun put(key: String, a: Any, b: Any) { if (a != b) s.put(key, b) }
            put("startByItself", from.startByItself, to.startByItself)
            put("nightDim", from.nightDim, to.nightDim)
            if (from.nightFront != to.nightFront || from.nightFeet != to.nightFeet) {
                s.put("nightLevel", JSONObject().put("1", to.nightFront).put("2", to.nightFeet))
            }
            put("learn", from.learn, to.learn)
            put("musicLevel", from.musicLevel, to.musicLevel)
            put("voiceLanguage", from.voiceLanguage, to.voiceLanguage)
            put("carListens", from.carListens, to.carListens)
            put("autoReconnect", from.autoReconnect, to.autoReconnect)
            put("restoreLastState", from.restoreLastState, to.restoreLastState)
            put("welcomeAnimation", from.welcomeAnimation, to.welcomeAnimation)
            put("timeOfDayTheme", from.timeOfDayTheme, to.timeOfDayTheme)
            put("signs", from.signs, to.signs)
            put("specialDays", from.specialDays, to.specialDays)
            put("keepAwake", from.keepAwake, to.keepAwake)
            put("haptics", from.haptics, to.haptics)
            put("reduceGlass", from.reduceGlass, to.reduceGlass)
            put("reduceMotion", from.reduceMotion, to.reduceMotion)
            put("musicSync", from.musicSync, to.musicSync)
            return all.toString()
        }
    }
}

/** The owner's looks, in the page's own place and format (web/src/state/favoritesStore.js, key "ambiance.favorites"). */
object LooksJson {
    fun read(saved: String?): List<SavedLook> {
        val items = try { saved?.let { JSONObject(it).optJSONObject("state")?.optJSONArray("items") } } catch (_: JSONException) { null }
            ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            try {
                val o = items.getJSONObject(i)
                SavedLook(
                    o.getString("id"), o.optString("name"),
                    SceneJson.light(o.getJSONObject("z1")), SceneJson.light(o.getJSONObject("z2")),
                    SceneJson.effect(o.optJSONObject("mode")), o.optLong("createdAt"),
                )
            } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
        }
    }

    fun write(saved: String?, looks: List<SavedLook>): String {
        val all = try { saved?.let { JSONObject(it) } } catch (_: JSONException) { null } ?: JSONObject().put("version", 1)
        val s = all.optJSONObject("state") ?: JSONObject().also { all.put("state", it) }
        s.put("items", org.json.JSONArray().apply {
            for (l in looks) put(
                JSONObject().put("id", l.id).put("name", l.name).put("z1", SceneJson.light(l.front)).put("z2", SceneJson.light(l.feet))
                    .put("mode", l.effect?.let(SceneJson::effect) ?: JSONObject.NULL).put("createdAt", l.at),
            )
        })
        return all.toString()
    }
}
