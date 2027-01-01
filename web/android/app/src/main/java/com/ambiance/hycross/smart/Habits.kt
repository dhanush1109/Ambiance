package com.ambiance.hycross.smart

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.sound.CarSound
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.TimeZone

/** One look, chosen by hand and kept a while. */
class Pick(val at: Long, val part: String, val key: String)

/** What can be told from past picks. Counting, no more. Pure. */
object HabitRules {
    private const val DAY = 86_400_000L
    private const val WINDOW = 45 * DAY
    /** Chosen on this many different days ... */
    private const val DAYS = 3
    /** ... and this much of what is chosen at that time of day. */
    private const val SHARE = 0.6

    private fun day(at: Long, zone: TimeZone) = (at + zone.getOffset(at)) / DAY

    /** The look usually chosen in [part] of the day, or null when there is none yet. */
    fun usual(picks: List<Pick>, part: String, now: Long, zone: TimeZone = TimeZone.getDefault()): String? {
        val here = picks.filter { it.part == part && now - it.at < WINDOW }.takeLast(12)
        val (key, those) = here.groupBy { it.key }.maxByOrNull { it.value.size } ?: return null
        val days = those.map { day(it.at, zone) }.distinct().size
        return key.takeIf { days >= DAYS && those.size >= SHARE * here.size }
    }

    /** Mood ids, most chosen first: lately counts for more. */
    fun favourites(picks: List<Pick>, now: Long): List<String> =
        picks.filter { it.key.startsWith("mood:") }
            .groupBy { it.key.removePrefix("mood:") }
            .mapValues { (_, p) -> p.sumOf { 1.0 / (1 + (now - it.at).coerceAtLeast(0) / (14.0 * DAY)) } }
            .entries.sortedByDescending { it.value }.map { it.key }
}

/**
 * What is chosen, and when, so Quick moods can hold the looks really used and the greeting can be the
 * right one. Only looks chosen by hand or voice and kept for [KEPT_MS]; only on this phone (the file
 * is left out of backups); gone at a tap ("Forget what you learned").
 *
 * It offers, once, and does as told: a no keeps it quiet about that look for a month.
 */
object Habits {
    private const val KEPT_MS = 90_000L
    private const val MONTH = 30 * 86_400_000L
    private const val MOST = 400

    private val main = Handler(Looper.getMainLooper())
    private var watching = false
    private var waiting: Runnable? = null
    private var lastKey: String? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ambiance_habits", Context.MODE_PRIVATE)

    // kept here: SharedPreferences holds its listeners weakly
    private var onChosen: SharedPreferences.OnSharedPreferenceChangeListener? = null

    /** Notice what is chosen on either screen. Main thread; safe to call often. */
    @JvmStatic
    fun watch(ctx: Context) {
        if (watching) return
        watching = true
        val app = ctx.applicationContext
        lastKey = Look.chosen(app)?.key
        val l = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == Look.CHOSEN) main.post { chosen(app) }
        }
        onChosen = l
        PageStore.of(app).registerOnSharedPreferenceChangeListener(l)
    }

    private fun chosen(app: Context) {
        val look = Look.chosen(app) ?: return
        if (look.json.optString("by") == "greeting") return // Ambiance's own doing
        if (!look.json.optBoolean("power", true) || look.key == lastKey) return
        lastKey = look.key
        waiting?.let { main.removeCallbacks(it) }
        waiting = Runnable { waiting = null; note(app, look) }.also { main.postDelayed(it, KEPT_MS) }
    }

    private fun note(ctx: Context, look: Look) {
        if (!SmartSettings.of(ctx).learn) return
        val now = System.currentTimeMillis()
        val p = prefs(ctx)
        val all = array(p.getString("picks", null))
        all.put(JSONObject().put("at", now).put("part", Daylight.part(now)).put("key", look.key))
        while (all.length() > MOST) all.remove(0)
        val looks = JSONObject(p.getString("looks", null) ?: "{}").put(look.key, look.json)
        p.edit().putString("picks", all.toString()).putString("looks", looks.toString()).apply()
    }

    private fun array(s: String?) = try { JSONArray(s ?: "[]") } catch (_: JSONException) { JSONArray() }

    private fun picks(ctx: Context): List<Pick> = array(prefs(ctx).getString("picks", null)).let { a ->
        List(a.length()) { a.getJSONObject(it) }.map { Pick(it.optLong("at"), it.optString("part"), it.optString("key")) }
    }

    /** The look to begin a drive with now, if the owner has said yes to one for this time of day. */
    fun greeting(ctx: Context): Look? {
        if (!SmartSettings.of(ctx).learn) return null
        return Look.parse(prefs(ctx).getString("usual.${Daylight.part()}", null))
    }

    /** The part of the day whose promised look this drive was greeted with, for as long as nobody has chosen another; or null. */
    fun greeted(ctx: Context): String? {
        val now = Look.chosen(ctx)?.takeIf { it.json.optString("by") == "greeting" } ?: return null
        val p = prefs(ctx)
        return PARTS.firstOrNull { Look.parse(p.getString("usual.$it", null))?.key == now.key }
    }

    /** The owner no longer wants that, nor to be asked about it for a while. */
    fun stop(ctx: Context, part: String) {
        val p = prefs(ctx)
        val key = Look.parse(p.getString("usual.$part", null))?.key ?: return
        p.edit().remove("usual.$part").putLong("no.$part.$key", System.currentTimeMillis()).apply()
    }

    private val PARTS = listOf("morning", "day", "evening", "night") // Sun.part

    /** {favourites: [mood id], offer: {part, look} or none, dark, dawn, dusk}: for the page. */
    @JvmStatic
    fun state(ctx: Context): JSONObject {
        val now = System.currentTimeMillis()
        val sun = Sun.day(now)
        val out = JSONObject().put("dark", Daylight.isDark(now)).put("dawn", sun.dawn).put("dusk", sun.dusk)
        if (!SmartSettings.of(ctx).learn) return out.put("favourites", JSONArray())
        val picks = picks(ctx)
        out.put("favourites", JSONArray(HabitRules.favourites(picks, now)))
        val part = Daylight.part(now)
        val key = HabitRules.usual(picks, part, now) ?: return out
        val p = prefs(ctx)
        if (Look.parse(p.getString("usual.$part", null))?.key == key) return out // it is that already
        if (now - p.getLong("no.$part.$key", 0L) < MONTH) return out
        val look = JSONObject(p.getString("looks", null) ?: "{}").optJSONObject(key) ?: return out
        return out.put("offer", JSONObject().put("part", part).put("key", key).put("look", look))
    }

    /** The owner answered an offer. */
    @JvmStatic
    fun answer(ctx: Context, part: String, key: String, yes: Boolean) {
        val p = prefs(ctx)
        val look = JSONObject(p.getString("looks", null) ?: "{}").optJSONObject(key)
        if (yes && look != null) p.edit().putString("usual.$part", look.toString()).apply()
        else p.edit().putLong("no.$part.$key", System.currentTimeMillis()).apply()
    }

    @JvmStatic
    fun forget(ctx: Context) {
        prefs(ctx).edit().clear().apply()
        SongMemory.forget(ctx)
        CarSound.start(ctx)
        CarSound.forgetSongs()
    }
}
