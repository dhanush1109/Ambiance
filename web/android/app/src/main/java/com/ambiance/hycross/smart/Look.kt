package com.ambiance.hycross.smart

import android.content.Context
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.car.CarCatalog
import com.ambiance.hycross.car.CardiFrames
import org.json.JSONException
import org.json.JSONObject

/** A look as the page saves it (web/src/services/chosenLook.js), and the commands that show it. */
class Look private constructor(val json: JSONObject) {
    private fun zone(id: String) = json.getJSONObject("zones").getJSONObject(id)
    val front: String get() = zone("1").getString("hex")
    val rear: String get() = zone("2").getString("hex")
    val power: Boolean get() = json.optBoolean("power", true)
    val frontLevel: Int get() = zone("1").optInt("brightness", 5)
    val rearLevel: Int get() = zone("2").optInt("brightness", 3)
    private val mode: JSONObject? get() = json.optJSONObject("mode")
    val moodId: String? get() = json.optString("moodId").takeIf { it.isNotEmpty() && it != "null" }

    /** What makes it the same look again: a mood by its name, an effect by its number, colours roughly. */
    val key: String
        get() = mode?.let { "effect:${it.optString("family")}:${it.optInt("index")}" }
            ?: moodId?.let { "mood:$it" }
            ?: "colour:${rough(front)}:${rough(rear)}"

    private fun rough(hex: String): String = CardiFrames.hexToRgb(hex).joinToString("") { (it / 43).toString() }

    fun colours(): List<ByteArray> = listOf(rgb(front, CardiFrames.ZONE_FRONT), rgb(rear, CardiFrames.ZONE_REAR))

    fun levels(front: Int, rear: Int): List<ByteArray> =
        listOf(CardiFrames.brightness(front, CardiFrames.ZONE_FRONT), CardiFrames.brightness(rear, CardiFrames.ZONE_REAR))

    /** The effect it runs, or none. */
    fun effect(ctx: Context): List<ByteArray> {
        val m = mode ?: return emptyList()
        if (m.optString("family") == "mic") return listOf(CardiFrames.mic(true))
        return CarCatalog.animation(ctx, m.optString("family"), m.optInt("index"), json.optInt("speed", 3))
    }

    /** All of it at once, no brighter than [front] and [rear]; or only "off" for lights that were switched off. */
    @JvmOverloads
    fun whole(ctx: Context, front: Int = 9, rear: Int = 9): List<ByteArray> =
        if (!power) listOf(CardiFrames.power(false))
        else listOf(CardiFrames.power(true)) + colours() + levels(minOf(frontLevel, front), minOf(rearLevel, rear)) + effect(ctx)

    private fun rgb(hex: String, zone: Int) = CardiFrames.hexToRgb(hex).let { CardiFrames.rgb(it[0], it[1], it[2], zone) }

    companion object {
        const val CHOSEN = "ambiance.chosen"

        fun parse(s: String?): Look? = try {
            s?.let { Look(JSONObject(it)) }?.also { it.front; it.rear; CardiFrames.hexToRgb(it.front); CardiFrames.hexToRgb(it.rear) }
        } catch (_: JSONException) { null } catch (_: IllegalArgumentException) { null }

        fun of(o: JSONObject?): Look? = parse(o?.toString())

        /** What was last chosen by hand. */
        fun chosen(ctx: Context): Look? = parse(PageStore.of(ctx).getString(CHOSEN, null))

        /** It shows now, though nobody touched a screen: both pages follow. */
        fun nowShowing(ctx: Context, look: Look) {
            val o = JSONObject(look.json.toString()).put("power", true).put("by", "greeting")
            PageStore.of(ctx).edit().putString(CHOSEN, o.toString()).apply()
        }
    }
}
