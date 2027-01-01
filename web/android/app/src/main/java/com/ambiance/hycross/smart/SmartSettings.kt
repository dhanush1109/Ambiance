package com.ambiance.hycross.smart

import android.content.Context
import android.content.SharedPreferences
import com.ambiance.hycross.PageStore
import org.json.JSONException
import org.json.JSONObject

/** The page's switches that native code goes by (web/src/state/settingsStore.js, key ambiance.settings). Any thread. */
object SmartSettings {
    private const val KEY = "ambiance.settings"

    class Values(
        /** Fade the cabin up when the car connects. */
        val start: Boolean = true,
        /** Keep automatic light low after dark. */
        val nightDim: Boolean = true,
        val nightFront: Int = 5,
        val nightRear: Int = 3,
        /** Notice what is chosen, and offer it. */
        val learn: Boolean = true,
        /** The brightest the music may make the lights. */
        val musicLevel: Int = 9,
        /** A light at the feet while Ambiance listens, and during a call in the car ([Signs]). */
        val signs: Boolean = true,
        /** Festive light on special days ([Days]). */
        val specialDays: Boolean = true,
    )

    @Volatile private var now: Values? = null
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == KEY) now = null }

    fun of(ctx: Context): Values = now ?: read(ctx).also { now = it }

    @Synchronized
    private fun read(ctx: Context): Values {
        val prefs = PageStore.of(ctx)
        prefs.registerOnSharedPreferenceChangeListener(changed) // the same one again is no second one
        return parse(prefs.getString(KEY, null))
    }

    fun parse(saved: String?): Values {
        val s = try { saved?.let { JSONObject(it).optJSONObject("state") } } catch (_: JSONException) { null } ?: return Values()
        val night = s.optJSONObject("nightLevel")
        return Values(
            s.optBoolean("startByItself", true),
            s.optBoolean("nightDim", true),
            (night?.optInt("1", 5) ?: 5).coerceIn(1, 9),
            (night?.optInt("2", 3) ?: 3).coerceIn(1, 9),
            s.optBoolean("learn", true),
            s.optInt("musicLevel", 9).coerceIn(2, 9),
            s.optBoolean("signs", true),
            s.optBoolean("specialDays", true),
        )
    }

    /** The most automatic light may be now: [front, handles and feet]. */
    fun ceiling(ctx: Context): IntArray {
        val v = of(ctx)
        return if (v.nightDim && Daylight.isDark()) intArrayOf(v.nightFront, v.nightRear) else intArrayOf(9, 9)
    }
}
