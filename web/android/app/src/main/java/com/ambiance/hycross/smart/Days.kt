package com.ambiance.hycross.smart

import android.content.Context
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.SceneJson
import com.ambiance.hycross.lights.Drive
import com.ambiance.hycross.lights.LightsLink
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate

/**
 * Festive light on special days, by [DayRules]: the days of the country that the owner keeps ([DayTable]), and their own.
 * All of it stays on this phone. Main thread.
 */
object Days {
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("ambiance_days", Context.MODE_PRIVATE)

    private fun kept(ctx: Context) = prefs(ctx).let { p ->
        DayRules.Kept(PageStore.of(ctx).getString(Look.CHOSEN, null), p.getString("aside", null), p.getString("shown", null), p.getString("lit", null))
    }

    private fun keep(ctx: Context, was: DayRules.Kept, k: DayRules.Kept) {
        if (k == was) return
        // what was laid aside first: should Ambiance end in between, it is not lost
        prefs(ctx).edit().putString("aside", k.aside).putString("shown", k.shown).putString("lit", k.lit).commit()
        if (k.chosen != was.chosen) PageStore.of(ctx).edit().putString(Look.CHOSEN, k.chosen).apply()
    }

    /** The light today has, if the owner wants such light at all. Their own days come before the country's. */
    fun today(ctx: Context, today: LocalDate = LocalDate.now()): TodaysLight? {
        if (!SmartSettings.of(ctx).specialDays) return null
        own(ctx).firstOrNull { it.on(today.year) == today }?.let { return TodaysLight(it.id, it.name, it.front, it.feet) }
        return DayTable.ALL.firstOrNull { today in it.dates(today.year) && keeps(ctx, it) }?.let { TodaysLight(it.id, it.name, it.front, it.feet) }
    }

    /** Midnight, a fuel stop or a dropped link on the way is no new drive: the cabin keeps what it has, and the screens with it. */
    private fun newDrive(ctx: Context) = Drive.isNew(LightsLink.lastReached(ctx), System.currentTimeMillis())

    /** As the process begins, before anything reads the chosen look. */
    fun begin(ctx: Context) { if (newDrive(ctx)) kept(ctx).let { keep(ctx, it, DayRules.begin(it, LocalDate.now())) } }

    /** As the car connects, before anyone greets; [new]: it is known to be a new drive. True if it is the day's light that greets. */
    fun drive(ctx: Context, new: Boolean = newDrive(ctx)): Boolean {
        val was = kept(ctx)
        if (!new) return DayRules.isOn(was)
        val k = DayRules.drive(was, LocalDate.now(), today(ctx), System.currentTimeMillis())
        keep(ctx, was, k)
        return DayRules.isOn(k)
    }

    /** The name of the day whose light the cabin has, or null. */
    fun lit(ctx: Context): String? {
        val k = kept(ctx)
        if (!DayRules.isOn(k)) return null
        val id = k.shown?.substringAfter(' ') ?: return null
        return DayTable.ALL.firstOrNull { it.id == id }?.name ?: own(ctx).firstOrNull { it.id == id }?.name
    }

    /** The owner's own light again, at once, and no more of the day's today. */
    fun notToday(ctx: Context) {
        val was = kept(ctx)
        val k = DayRules.notToday(was)
        keep(ctx, was, k)
        // and lit, though they may have been switched off the day before
        SceneJson.read(k.chosen)?.scene?.copy(power = true)?.let { Cabin.core.take(it, it.levels.atMost(SmartSettings.ceiling(ctx))) }
    }

    // ------------------------------------------------------------- which days --

    /** The next of all that are kept, today's too. */
    fun next(ctx: Context, today: LocalDate): Pair<String, LocalDate>? =
        (own(ctx).map { it.name to it.next(today) } + DayTable.ALL.filter { keeps(ctx, it) }.mapNotNull { d -> d.next(today)?.let { d.name to it } }).minByOrNull { it.second }

    fun keeps(ctx: Context, d: SpecialDay): Boolean = prefs(ctx).getBoolean("on.${d.id}", d.on)
    fun keep(ctx: Context, d: SpecialDay, on: Boolean) = prefs(ctx).edit().putBoolean("on.${d.id}", on).apply()

    fun own(ctx: Context): List<OwnDay> {
        val all = try { JSONArray(prefs(ctx).getString("own", null) ?: "[]") } catch (_: JSONException) { JSONArray() }
        return (0 until all.length()).mapNotNull { i ->
            try {
                all.getJSONObject(i).let { OwnDay(it.getString("id"), it.getString("name"), it.getInt("month"), it.getInt("day"), SceneJson.light(it.getJSONObject("front")), SceneJson.light(it.getJSONObject("feet"))) }
            } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }
        }
    }

    fun add(ctx: Context, d: OwnDay) = own(ctx, own(ctx).filter { it.id != d.id } + d)
    fun remove(ctx: Context, d: OwnDay) = own(ctx, own(ctx).filter { it.id != d.id })

    private fun own(ctx: Context, all: List<OwnDay>) {
        val a = JSONArray()
        for (d in all) a.put(
            JSONObject().put("id", d.id).put("name", d.name).put("month", d.month).put("day", d.day)
                .put("front", SceneJson.light(d.front)).put("feet", SceneJson.light(d.feet)),
        )
        prefs(ctx).edit().putString("own", a.toString()).apply()
    }
}
