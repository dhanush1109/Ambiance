package com.ambiance.hycross.voice

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.function.Consumer

/** [Ears] as events for the page, the same on the phone (VoicePlugin) and the car screen (car/CarWebHost). Main thread. */
object Voice {
    private val LANGS = listOf("en-IN", "hi-IN")

    private fun event(type: String, vararg more: Pair<String, Any>) =
        JSONObject().put("type", type).apply { for ((k, v) in more) put(k, v) }

    private fun teller(to: Consumer<JSONObject>) = object : Ears.Listener {
        override fun onListening() = to.accept(event("listening"))
        override fun onLevel(level: Float) = to.accept(event("level", "level" to Math.round(level * 100) / 100.0))
        override fun onPartial(text: String) = to.accept(event("partial", "text" to text))
        override fun onHeard(guesses: List<String>, lang: String) = to.accept(event("heard", "guesses" to JSONArray(guesses), "lang" to lang))
        override fun onTrouble(why: String) = to.accept(event("trouble", "why" to why))
    }

    @JvmStatic
    fun listen(ctx: Context, who: String, source: Ears.Source, lang: String, to: Consumer<JSONObject>) =
        Ears.listen(ctx, who, desk(ctx) ?: source, lang, teller(to))

    /** The desk test app speaks from a file (src/debug, DeskSource); every other build has no such class or no such file. */
    private fun desk(ctx: Context): Ears.Source? = if (!ctx.packageName.endsWith(".desk")) null else try {
        Class.forName("com.ambiance.hycross.voice.DeskSource").getMethod("of", Context::class.java).invoke(null, ctx) as Ears.Source?
    } catch (_: ReflectiveOperationException) {
        null
    }

    @JvmStatic
    fun again(ctx: Context, who: String, lang: String, to: Consumer<JSONObject>) = Ears.again(ctx, who, lang, teller(to))

    @JvmStatic
    fun tellLanguages(ctx: Context, to: Consumer<JSONObject>) = Ears.languages(ctx, LANGS) { ready, possible ->
        to.accept(event("can", "here" to Ears.canListen(ctx), "ready" to JSONArray(ready), "possible" to JSONArray(possible)))
    }
}
