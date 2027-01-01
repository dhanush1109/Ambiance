package com.ambiance.hycross.smart

import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.SceneJson
import org.json.JSONException
import org.json.JSONObject
import java.time.DateTimeException
import java.time.LocalDate

/**
 * A day with a light of its own. [on]: whether it is kept unless the owner says otherwise. [sighted]: it waits for the moon
 * to be seen, and may come a day later.
 */
class SpecialDay(
    val id: String, val name: String, val front: Light, val feet: Light, val on: Boolean,
    private val fixed: String? = null, private val moving: List<String> = emptyList(), val sighted: Boolean = false,
) {
    /** Its dates in [year]; none where they are not known: then there is no such light, rather than one on the wrong day. */
    fun dates(year: Int): List<LocalDate> = (fixed?.let { listOf("$year-$it") } ?: moving.filter { it.startsWith("$year-") }).map(LocalDate::parse)

    /** The next one from [today] on. */
    fun next(today: LocalDate): LocalDate? = (dates(today.year) + dates(today.year + 1)).firstOrNull { !it.isBefore(today) }
}

/** One of the owner's own: a birthday, an anniversary. */
data class OwnDay(val id: String, val name: String, val month: Int, val day: Int, val front: Light, val feet: Light) {
    fun next(today: LocalDate): LocalDate = (today.year..today.year + 8).firstNotNullOf { y -> on(y)?.takeIf { !it.isBefore(today) } }
    /** The 29th of February has a day only now and then; else it is the 28th. */
    fun on(year: Int): LocalDate? = try { LocalDate.of(year, month, day) } catch (_: DateTimeException) { if (month == 2 && day == 29) LocalDate.of(year, 2, 28) else null }
}

/** The light of today, whichever kind of day it is. */
class TodaysLight(val id: String, val name: String, val front: Light, val feet: Light)

/**
 * How a special day gets its light, and the owner their own look back. Pure; [Days] keeps what is to be kept.
 *
 * At the first drive of such a day the day's light stands in the place of the chosen look ("ambiance.chosen", with "day" on
 * it), so that every screen, the greeting and the car's page begin with it, and the look that was there is laid aside. It is
 * offered once. Whatever they do with it on that day, what was laid aside is kept until the day is over: then it is back in
 * its place if the cabin still has the day's colours, brighter, dimmer or moving, and forgotten if they chose others.
 */
object DayRules {
    /**
     * What there is to keep: the chosen look, the one laid aside for it, the day whose light was shown last
     * ("2027-10-29 diwali"), and the two colours of that light, until the day is over.
     */
    data class Kept(val chosen: String?, val aside: String? = null, val shown: String? = null, val lit: String? = null)

    private fun colours(chosen: String?): String? = SceneJson.read(chosen)?.scene?.let { "${it.front.hex},${it.feet.hex}" }
    private fun inItsColours(k: Kept) = k.lit != null && colours(k.chosen) == k.lit

    /** The day's light still stands there. */
    fun isOn(k: Kept): Boolean = inItsColours(k) && SceneJson.read(k.chosen)?.scene?.effect == null

    /** What was laid aside, in its place again; as Ambiance's doing, for nobody has just chosen it. */
    private fun own(k: Kept): String? = read(k.aside)?.put("by", BY)?.toString()

    /** As the app begins: what was laid aside is back, unless the day is still on. */
    fun begin(k: Kept, today: LocalDate): Kept = when {
        k.lit == null || k.shown?.startsWith("$today ") == true -> k
        inItsColours(k) -> Kept(own(k), null, k.shown, null)
        else -> k.copy(aside = null, lit = null)
    }

    /** As a new drive begins. [light] is today's, or null: then there is none, or they want none any more. */
    fun drive(was: Kept, today: LocalDate, light: TodaysLight?, now: Long): Kept {
        val k = begin(was, today)
        if (light == null) return if (inItsColours(k)) Kept(own(k), null, k.shown, null) else k
        if (k.shown == "$today ${light.id}" || justChosen(k.chosen, now)) return k
        return Kept(look(light, k.chosen, now), if (inItsColours(k)) k.aside else k.chosen, "$today ${light.id}", "${light.front.hex},${light.feet.hex}")
    }

    /** Tapped as they get in: that is the welcome (cabin/CabinCore, linked), and the day's light waits for the next drive. */
    private fun justChosen(chosen: String?, now: Long): Boolean = SceneJson.read(chosen)?.let { it.by != BY && now - it.at in 0 until SOON_MS } == true

    /** "Not today": the owner's own look again, and no more of it on this day. */
    fun notToday(k: Kept): Kept = if (!isOn(k)) k else k.copy(chosen = own(k))

    private const val BY = "greeting"
    private const val SOON_MS = 5 * 60_000L

    /** In the page's own format, and as Ambiance's own doing: no habit is made of it (smart/Habits). */
    private fun look(l: TodaysLight, own: String?, now: Long): String {
        fun part(x: Light) = JSONObject().put("hex", x.hex).put("brightness", x.level)
        return JSONObject().put("power", true).put("zones", JSONObject().put("1", part(l.front)).put("2", part(l.feet)))
            .put("mode", JSONObject.NULL).put("moodId", JSONObject.NULL).put("speed", read(own)?.optInt("speed", 3) ?: 3)
            .put("at", now).put("by", BY).put("day", l.id).toString()
    }

    private fun read(s: String?): JSONObject? = try { s?.let(::JSONObject) } catch (_: JSONException) { null }
}
