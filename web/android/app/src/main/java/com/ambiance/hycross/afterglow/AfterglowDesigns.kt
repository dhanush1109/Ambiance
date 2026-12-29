package com.ambiance.hycross.afterglow

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

/**
 * Afterglow's designs: what moves behind the lyrics. One choice for the phone and the car screen,
 * made on Afterglow itself, with the car's button, or on the Saved screen
 * (web/src/state/afterglowDesignStore.js: the same key, in the same shape). An Afterglow on screen
 * hears of a change through the preferences and follows it at once.
 */
object AfterglowDesigns {
    /** Everything: the mood's particles, little lights, beams. The one a song without lyrics always gets. */
    const val ALL = "all"
    /** Stage lights sweeping through the haze. */
    const val GLOW = "glow"
    /** The words alone, large, on a dark screen. */
    const val WORDS = "words"
    /** Curtains of light. */
    const val AURORA = "aurora"
    /** Lines of sound along the lower screen. */
    const val WAVES = "waves"
    /** A slow spiral of stars. */
    const val GALAXY = "galaxy"

    @JvmField val IDS = listOf(ALL, GLOW, WORDS, AURORA, WAVES, GALAXY)
    @JvmField val NAMES = listOf("Full mix", "Glow", "Words", "Aurora", "Waves", "Galaxy")
    const val KEY = "ambiance.afterglowDesign"

    /** Capacitor Preferences' store, where the page keeps its settings. */
    @JvmStatic
    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("CapacitorStorage", Context.MODE_PRIVATE)

    @JvmStatic
    fun chosen(ctx: Context): String {
        val raw = prefs(ctx).getString(KEY, null) ?: return ALL
        return try {
            JSONObject(raw).getJSONObject("state").optString("design", ALL).takeIf { it in IDS } ?: ALL
        } catch (_: JSONException) {
            ALL
        }
    }

    @JvmStatic
    fun choose(ctx: Context, id: String) {
        if (id !in IDS) return
        val o = JSONObject().put("state", JSONObject().put("design", id)).put("version", 1)
        prefs(ctx).edit().putString(KEY, o.toString()).apply()
    }

    /** The next one round, chosen; its name. */
    @JvmStatic
    fun next(ctx: Context): String {
        val i = (IDS.indexOf(chosen(ctx)) + 1) % IDS.size
        choose(ctx, IDS[i])
        return NAMES[i]
    }
}
