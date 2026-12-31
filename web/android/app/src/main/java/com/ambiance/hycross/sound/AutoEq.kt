package com.ambiance.hycross.sound

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * AutoEQ, an app of its own (com.hycross.autoeq) that shapes the car's sound for each song. Ambiance does that itself now
 * ([CarSound]), but AutoEQ may be installed as well, and two equalisers on one player's stream take it from each other.
 * So where AutoEQ is switched on, it has the sound, and Ambiance stands back. This is how Ambiance knows, how it shows
 * what AutoEQ says of itself, and how it can switch it off ([SoundCard]).
 *
 * The two talk through a content provider of AutoEQ's ([AUTHORITY]), which answers only an app signed with the same key:
 * - `state` → v, ready, on, works, status, sound
 * - `switch` on/off → the same, once it is so
 * - a notice on [STATE] whenever one of these changes
 *
 * Where AutoEQ is not installed, [Now.here] is false.
 */
object AutoEq {
    private const val TAG = "AmbianceAutoEq"
    private const val AUTHORITY = "com.hycross.autoeq.remote"
    private val STATE: Uri = Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(AUTHORITY).path("state").build()

    /** The agreement this was written for. A later one may add to it, and still says these things. */
    private const val VERSION = 1
    /** Longer than anything AutoEQ says: it goes on the car's screen. */
    private const val MOST_TEXT = 90
    /**
     * No answer yet: Android may only just have started AutoEQ for the question, or it is being updated. Asked again
     * after this, so many times; a tap less often, for someone waits for it (services/autoEq.js, ANSWER_MS).
     */
    private const val AGAIN_MS = 700L
    private const val AGAIN = 4
    private const val AGAIN_FOR_A_TAP = 2

    /**
     * [here]: it is installed, and answered. [on]: its switch. [works]: it changes what is heard now. [status] and [sound]
     * are its own words, "Working on Spotify" and "Rock"; [sound] is empty while no song is being shaped.
     */
    data class Now(val here: Boolean = false, val on: Boolean = false, val works: Boolean = false, val status: String = "", val sound: String = "") {
        /** It has the sound, and Ambiance stands back. */
        val inCharge: Boolean get() = here && on

        fun json(): JSONObject =
            JSONObject().put("here", here).put("on", on).put("works", works).put("status", status).put("sound", sound)

        companion object {
            /** What an answer says; null when it is none: another agreement, or AutoEQ has not read its settings yet. Pure. */
            fun of(said: (String) -> Any?): Now? {
                if ((said("v") as? Int ?: 0) < VERSION || said("ready") != true) return null
                fun text(key: String) = (said(key) as? String).orEmpty().trim().take(MOST_TEXT)
                val on = said("on") == true
                val works = on && said("works") == true
                return Now(here = true, on = on, works = works, status = text("status"), sound = if (works) text("sound") else "")
            }
        }
    }

    fun interface Listener {
        /** On the main thread, whenever something of [now] has changed. */
        fun onAutoEq(now: Now)
    }

    /** An answer, on the main thread; null when AutoEQ gave none. */
    fun interface Answer {
        fun onAnswer(now: Now?)
    }

    private val main = Handler(Looper.getMainLooper())
    private val h by lazy { Handler(HandlerThread("ambiance-autoeq").apply { start() }.looper) }
    private val listeners = CopyOnWriteArraySet<Listener>()

    /** What it said last. */
    @Volatile
    @JvmStatic
    var now = Now()
        private set

    // on the link's own thread from here
    private var watching: ContentObserver? = null
    private var app: Context? = null
    private val noticed = Runnable { app?.let { ask(it, null, AGAIN) } }

    /** Hear of changes until [removeListener]. Asks at once; [first] gets the answer to that. */
    @JvmStatic
    fun addListener(ctx: Context, l: Listener, first: Answer? = null) {
        listeners += l
        look(ctx, first)
    }

    @JvmStatic
    fun removeListener(ctx: Context, l: Listener) {
        listeners -= l
        val app = ctx.applicationContext
        h.post { if (listeners.isEmpty()) unwatch(app) }
    }

    /** Ask AutoEQ how it stands. It may have been installed, opened or removed since. */
    @JvmStatic
    fun look(ctx: Context, answer: Answer?) {
        val app = ctx.applicationContext
        h.post { ask(app, answer, AGAIN) }
    }

    /** Turn it on or off. */
    @JvmStatic
    fun turn(ctx: Context, on: Boolean, answer: Answer?) {
        val app = ctx.applicationContext
        h.post { turn(app, on, answer, AGAIN_FOR_A_TAP) }
    }

    private fun turn(app: Context, on: Boolean, answer: Answer?, left: Int) {
        if (!installed(app)) {
            tell(Now(), answer, null)
            return
        }
        val said = call(app, "switch", if (on) "on" else "off")
        if (said == null && left > 0) {
            h.postDelayed({ turn(app, on, answer, left - 1) }, AGAIN_MS)
            return
        }
        Log.i(TAG, "switched ${if (on) "on" else "off"}: ${said?.status ?: "no answer"}")
        tell(said ?: silent(), answer, said)
    }

    /** It is installed and says nothing. A card that is there stays, and says so; one that is not does not come. */
    private fun silent(): Now = now.let { if (it.here) it.copy(works = false, status = "AutoEQ does not answer", sound = "") else it }

    private fun ask(app: Context, answer: Answer?, left: Int) {
        if (!installed(app)) {
            unwatch(app)
            tell(Now(), answer, Now())
            return
        }
        watch(app)
        val said = call(app, "state", null)
        if (said == null && left > 0) {
            h.postDelayed({ ask(app, answer, left - 1) }, AGAIN_MS)
            return
        }
        if (said == null) Log.i(TAG, "AutoEQ is here, and does not answer")
        tell(said ?: silent(), answer, said)
    }

    private fun tell(next: Now, answer: Answer?, said: Now?) {
        main.post {
            if (next != now) {
                now = next
                for (l in listeners) l.onAutoEq(next)
            }
            answer?.onAnswer(said)
        }
    }

    /** It is here, and it is ours: any app could call itself by that name where AutoEQ is not installed. */
    private fun installed(app: Context): Boolean {
        val pm = app.packageManager
        val owner = pm.resolveContentProvider(AUTHORITY, 0)?.packageName ?: return false
        return pm.checkSignatures(app.packageName, owner) == PackageManager.SIGNATURE_MATCH
    }

    private fun watch(app: Context) {
        if (watching != null || listeners.isEmpty()) return
        this.app = app
        val o = object : ContentObserver(h) {
            override fun onChange(self: Boolean) {
                // several notices that come together are one question
                h.removeCallbacks(noticed)
                h.post(noticed)
            }
        }
        try {
            app.contentResolver.registerContentObserver(STATE, false, o)
            watching = o
        } catch (e: RuntimeException) {
            Log.i(TAG, "cannot hear of changes: ${e.javaClass.simpleName}") // removed a moment ago
        }
    }

    private fun unwatch(app: Context) {
        val o = watching ?: return
        watching = null
        app.contentResolver.unregisterContentObserver(o)
    }

    private fun call(app: Context, method: String, arg: String?): Now? {
        // Unstable: Android ends an app together with a provider it holds on to, and Ambiance is not to go with AutoEQ
        val client = try {
            app.contentResolver.acquireUnstableContentProviderClient(AUTHORITY)
        } catch (_: RuntimeException) {
            null
        } ?: return null
        return try {
            @Suppress("DEPRECATION") // one look for any type: the text it is to be may not be one
            client.call(method, arg, null)?.let { said -> Now.of { said.get(it) } }
        } catch (e: RemoteException) {
            Log.i(TAG, "AutoEQ went away in the middle")
            null
        } catch (e: RuntimeException) {
            Log.i(TAG, "AutoEQ would not: ${e.javaClass.simpleName}")
            null
        } finally {
            client.close()
        }
    }
}
