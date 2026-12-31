package com.ambiance.hycross.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.function.Consumer

/** The phone's own microphone and recogniser, for a [VoiceSession]. Main thread. */
class PhoneEars(context: Context) : VoiceEars {
    private val ctx = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var turn = 0

    /**
     * Shows Android's question for the microphone and goes on once it is answered, whatever the answer: [Ears] says what
     * is missing. For the activity in front to set, and to clear when it goes; without one nothing is asked.
     */
    var ask: ((then: () -> Unit) -> Unit)? = null

    override fun listen(lang: String, to: Ears.Listener) {
        val t = ++turn
        val go = { if (t == turn) Voice.listen(ctx, Ears.PHONE, PhoneMic(), lang, teller(to)) } // unless it was called off meanwhile
        val ask = ask
        if (ask == null || ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) go() else ask(go)
    }

    /** Not from within the first recogniser's own answer: it is still on its way out. */
    override fun again(lang: String, to: Ears.Listener) {
        val t = ++turn
        main.post { if (t == turn) Voice.again(ctx, Ears.PHONE, lang, teller(to)) }
    }

    override fun stop() {
        turn++
        Ears.stop(Ears.PHONE)
    }

    override val inCall: Boolean
        get() = (ctx.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL) != AudioManager.MODE_NORMAL

    override fun languages(told: (Languages) -> Unit) = Voice.tellLanguages(ctx) { e ->
        told(Languages(e.optBoolean("here"), texts(e.optJSONArray("ready")), texts(e.optJSONArray("possible"))))
    }

    override fun fetch(lang: String, told: (ok: Boolean) -> Unit) = Ears.fetch(ctx, lang, told)

    /** [Voice] speaks in the page's events; through it the desk test app is heard from its recording here too. */
    private fun teller(to: Ears.Listener) = Consumer<JSONObject> { e ->
        when (e.optString("type")) {
            "listening" -> to.onListening()
            "level" -> to.onLevel(e.optDouble("level", 0.0).toFloat())
            "partial" -> to.onPartial(e.optString("text"))
            "heard" -> to.onHeard(texts(e.optJSONArray("guesses")), e.optString("lang"))
            "trouble" -> to.onTrouble(e.optString("why"))
        }
    }

    private fun texts(a: JSONArray?): List<String> = List(a?.length() ?: 0) { a!!.optString(it) }
}
