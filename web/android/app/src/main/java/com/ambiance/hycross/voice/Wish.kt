package com.ambiance.hycross.voice

import org.json.JSONArray
import org.json.JSONObject

/**
 * A wish in a few words, understood without the page: what "Play blue on Car Lights" leaves over
 * (carvoice, WishReceiver). The page's own reading (web/src/voice/understand.js) knows whole sentences;
 * this one is for the car's voice button, where a look is asked for by name, and it has to work with
 * Ambiance closed. The words are the page's, written into assets/wishes.json by scripts/car-catalog.mjs.
 * Pure.
 */
class Wish private constructor(private val words: Map<String, Word>, private val longest: Int) {
    enum class Kind { COLOUR, LOOK, ZONE, OFF, ON, UP, DOWN, MAX, MIN, MUSIC }

    class Word(val kind: Kind, val front: String = "", val rear: String = "", val frontLevel: Int = -1, val rearLevel: Int = -1, val zone: Int = 0, val mood: String? = null)

    /**
     * What to do. [look] is a look as the page saves it; [music]: Music Sync takes over. [most]: no brighter than this for
     * the two parts, where the wish was not about that: a colour asked for at night is no wish for more light.
     */
    class Does(val look: JSONObject?, val music: Boolean, val says: String, val most: IntArray = intArrayOf(9, 9))

    /**
     * Null when none of it was understood: then nothing changes. [now] is the look on the lights, or none; [lit] how bright
     * the two parts really are, if that is known: after dark, light that came by itself is held below what was chosen.
     */
    fun read(text: String, now: JSONObject?, lit: IntArray? = null): Does? {
        val found = find(text)
        if (found.isEmpty()) return null
        if (found.any { it.kind == Kind.MUSIC }) return Does(null, true, "Music Sync")

        val zones = now?.optJSONObject("zones")
        val hex = arrayOf(zones?.optJSONObject("1")?.optString("hex") ?: WARM, zones?.optJSONObject("2")?.optString("hex") ?: WARM)
        val level = intArrayOf(zones?.optJSONObject("1")?.optInt("brightness", 6) ?: 6, zones?.optJSONObject("2")?.optInt("brightness", 3) ?: 3)
        var mode = now?.optJSONObject("mode")
        var mood = now?.optString("moodId")?.takeIf { it.isNotEmpty() && it != "null" }

        val looks = found.filter { it.kind == Kind.LOOK }
        val colours = found.filter { it.kind == Kind.COLOUR }
        if (found.any { it.kind == Kind.OFF } && looks.isEmpty() && colours.isEmpty()) return Does(look(hex, level, mode, mood, false), false, "Off")

        if (looks.isNotEmpty()) {
            val l = looks.first()
            hex[0] = l.front; hex[1] = l.rear
            if (l.frontLevel >= 0) level[0] = l.frontLevel
            if (l.rearLevel >= 0) level[1] = l.rearLevel
            mode = null
            mood = l.mood
        }
        if (colours.isNotEmpty()) {
            mode = null
            mood = null
            val named = found.any { it.kind == Kind.ZONE && it.zone != ALL }
            if (!named) { // "red and blue", "bright white and blue": one for each
                val two = found.filter { it.kind == Kind.COLOUR || it.kind == Kind.LOOK }
                hex[0] = two[0].front
                hex[1] = two.getOrElse(1) { two[0] }.front
            } else {
                var zone = 0
                var waiting: Word? = null // "blue on the handles": the colour comes first
                for (w in found) when (w.kind) {
                    Kind.ZONE -> { zone = w.zone; waiting?.let { put(hex, it.front, zone); waiting = null; zone = 0 } }
                    Kind.COLOUR -> if (zone != 0) { put(hex, w.front, zone); zone = 0 } else waiting = w
                    else -> {}
                }
                waiting?.let { put(hex, it.front, ALL) }
            }
        }
        // "dimmer" counts from what is there
        if (lit != null && looks.isEmpty() && found.any { it.kind == Kind.UP || it.kind == Kind.DOWN }) for (i in 0..1) level[i] = lit[i]
        for (w in found) when (w.kind) {
            Kind.UP -> for (i in 0..1) level[i] += STEP
            Kind.DOWN -> for (i in 0..1) level[i] -= STEP
            Kind.MAX -> { level[0] = 9; level[1] = 9 }
            Kind.MIN -> { level[0] = 1; level[1] = 1 }
            else -> {}
        }
        // Asked for light: never none of it
        for (i in 0..1) level[i] = level[i].coerceIn(1, 9)
        val bright = looks.isNotEmpty() || found.any { it.kind == Kind.UP || it.kind == Kind.DOWN || it.kind == Kind.MAX || it.kind == Kind.MIN }
        return Does(look(hex, level, mode, mood, true), false, text.trim(), if (bright || lit == null) intArrayOf(9, 9) else IntArray(2) { lit[it].coerceAtLeast(1) })
    }

    private fun put(hex: Array<String>, to: String, zone: Int) {
        if (zone != REAR) hex[0] = to
        if (zone != FRONT) hex[1] = to
    }

    private fun look(hex: Array<String>, level: IntArray, mode: JSONObject?, mood: String?, on: Boolean) = JSONObject()
        .put("power", on)
        .put("zones", JSONObject()
            .put("1", JSONObject().put("hex", hex[0]).put("brightness", level[0]))
            .put("2", JSONObject().put("hex", hex[1]).put("brightness", level[1])))
        .put("mode", mode ?: JSONObject.NULL)
        .put("moodId", mood ?: JSONObject.NULL)

    /** The words that mean something, in the order they were said; the longest match wins. */
    private fun find(text: String): List<Word> {
        val said = tidy(text).split(' ').filter { it.isNotEmpty() }
        val out = ArrayList<Word>()
        var i = 0
        while (i < said.size) {
            var took = 0
            for (n in minOf(longest, said.size - i) downTo 1) {
                val w = words[said.subList(i, i + n).joinToString(" ")] ?: continue
                out += w
                took = n
                break
            }
            i += maxOf(1, took)
        }
        return out
    }

    companion object {
        private const val WARM = "#ff8a3d"
        private const val STEP = 2
        const val FRONT = 1
        const val REAR = 2
        const val ALL = 3

        /** Lower case, no signs, and without the name of the app it was asked of. */
        fun tidy(text: String): String = text.lowercase()
            .replace("\u093c", "") // as the page's list: no nukta
            .replace("[^\\p{L}\\p{M}\\p{N}]+".toRegex(), " ")
            .replace("\\b(on|in|with|from|using) (the )?(car lights?|ambiance|ambience)\\b".toRegex(), " ")
            .trim()

        /** [list]: assets/wishes.json. [saved]: the looks the owner saved, by name; theirs win. */
        fun of(list: JSONObject, saved: JSONArray? = null): Wish {
            val all = HashMap<String, Word>()
            fun add(said: JSONArray, w: Word) { for (i in 0 until said.length()) all.putIfAbsent(tidy(said.getString(i)), w) }
            for (i in 0 until (saved?.length() ?: 0)) {
                val s = saved!!.optJSONObject(i) ?: continue
                val a = s.optJSONObject("z1") ?: continue
                val b = s.optJSONObject("z2") ?: continue
                val name = tidy(s.optString("name"))
                if (name.isNotEmpty() && s.optJSONObject("mode") == null) all.putIfAbsent(name, Word(Kind.LOOK, a.optString("hex"), b.optString("hex"), a.optInt("brightness", 6), b.optInt("brightness", 3)))
            }
            val looks = list.getJSONArray("looks")
            for (i in 0 until looks.length()) looks.getJSONObject(i).let {
                add(it.getJSONArray("said"), Word(Kind.LOOK, it.getString("front"), it.getString("rear"), it.getInt("frontLevel"), it.getInt("rearLevel"), mood = it.optString("mood").ifEmpty { null }))
            }
            val colours = list.getJSONArray("colours")
            for (i in 0 until colours.length()) colours.getJSONObject(i).let { add(it.getJSONArray("said"), Word(Kind.COLOUR, it.getString("hex"))) }
            val acts = list.getJSONObject("acts")
            for (k in acts.keys()) add(acts.getJSONArray(k), Word(Kind.valueOf(k.uppercase())))
            val zones = list.getJSONObject("zones")
            for (k in zones.keys()) add(zones.getJSONArray(k), Word(Kind.ZONE, zone = k.toInt()))
            all.remove("")
            return Wish(all, all.keys.maxOf { it.count { c -> c == ' ' } + 1 })
        }
    }
}
