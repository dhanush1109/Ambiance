package com.ambiance.hycross.afterglow

import android.content.Context
import com.ambiance.hycross.PageStore
import org.json.JSONException
import org.json.JSONObject

/**
 * What Afterglow puts on the car's screen, over the song's light (drawn by AfterglowPainter, chosen for the car in car/CarWebHost).
 * The same key and shape as the page's own list (web/src/state/afterglowThemeStore.js); an Afterglow in the car follows at once.
 */
object AfterglowThemes {
    val IDS = listOf("music", "speed", "trip", "mix")
    val NAMES = listOf("Music", "Speed", "Trip", "Lyrics & speed")
    const val KEY = "ambiance.afterglowTheme"

    fun chosen(ctx: Context): String = try {
        PageStore.of(ctx).getString(KEY, null)?.let { JSONObject(it).getJSONObject("state").optString("theme") }?.takeIf { it in IDS } ?: IDS[0]
    } catch (_: JSONException) { IDS[0] }

    fun choose(ctx: Context, id: String) {
        if (id !in IDS) return
        PageStore.of(ctx).edit().putString(KEY, JSONObject().put("state", JSONObject().put("theme", id)).put("version", 1).toString()).apply()
    }
}
