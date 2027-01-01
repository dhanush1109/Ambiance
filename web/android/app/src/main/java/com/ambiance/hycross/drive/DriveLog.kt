package com.ambiance.hycross.drive

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import com.ambiance.hycross.BuildConfig
import com.ambiance.hycross.CarInstall
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.car.PhoneSpeed
import com.ambiance.hycross.smart.CarArrival
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * What happened on the last drives, so that a question from the real car can be answered without a laptop in it: when the car
 * connected and dropped, how the lights' link held, whether the phone told its speed, how smoothly the car's screen was drawn.
 *
 * Never a place, a song, a word that was said, or an address. It is kept on this phone, left out of backups, and goes only
 * where the owner sends it ("Share the drive report").
 */
object DriveLog {
    private const val NAME = "drive_report.txt"
    private const val DRIVES = 3
    private const val MOST = 120_000
    private const val MINUTE_MS = 60_000L
    /** Away for longer, it is another drive (lights/LightRules, Drive). */
    private const val SAME_MS = 20 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { Thread(it, "ambiance-drive") }
    private val tally = Tally()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT) // the writer's thread only
    private val day = SimpleDateFormat("d MMM yyyy", Locale.ROOT)
    private var app: Context? = null
    @Volatile private var on = false
    private var since = 0L

    private val minute = object : Runnable {
        override fun run() {
            if (!on) return
            note(tally.take(SystemClock.elapsedRealtime()) + warmth())
            main.postDelayed(this, MINUTE_MS)
        }
    }

    /** Once, as the process begins (smart/CarArrival.watch). Main thread. */
    fun begin(ctx: Context) {
        if (app != null) return
        app = ctx
        MainScope().launch { CarArrival.androidAuto.collect(::ride) }
    }

    private fun ride(now: Boolean) {
        if (now == on) return
        val t = SystemClock.elapsedRealtime()
        if (now) {
            on = true
            since = t
            tally.begin(t)
            io.execute(::head)
            main.postDelayed(minute, MINUTE_MS)
        } else {
            main.removeCallbacks(minute)
            note(tally.take(t) + warmth())
            note("the car is gone after ${(t - since) / 60_000} min")
            on = false
        }
    }

    /** One line, while the car is connected. Any thread. Nothing personal, whoever calls it. */
    @JvmStatic
    fun note(what: String) {
        if (!on || what.isBlank()) return
        val at = Date()
        io.execute { add("${time.format(at)}  $what\n") }
    }

    /** Ambiance is on the car's screen, or another app is. Main thread. */
    @JvmStatic
    fun screen(front: Boolean) = tally.screen(front, SystemClock.elapsedRealtime())

    /** The phone has told its speed once more. Main thread. */
    @JvmStatic
    fun speed() = tally.speed()

    private fun warmth(): String {
        if (Build.VERSION.SDK_INT < 29) return ""
        val s = app?.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0
        return if (s > PowerManager.THERMAL_STATUS_NONE) "; the phone is warm ($s)" else ""
    }

    // ------------------------------------------------------- on the writer's thread --

    private fun file(ctx: Context) = File(ctx.filesDir, NAME)

    private fun head() {
        val f = file(app ?: return)
        val now = Date()
        // Android may have ended Ambiance on the way, and begun it again: that is worth knowing
        if (f.exists() && now.time - f.lastModified() < SAME_MS) return add("${time.format(now)}  the car is connected again, or Ambiance has begun afresh\n")
        try {
            if (f.exists()) f.writeText(Drives.trim(f.readText(), DRIVES - 1, MOST))
        } catch (_: IOException) {}
        add("${Drives.HEAD}${day.format(now)}, ${time.format(now)}: the car connected. Ambiance ${BuildConfig.VERSION_NAME}\n")
    }

    private fun add(line: String) {
        try { file(app ?: return).appendText(line) } catch (_: IOException) {} // no room: it can do without
    }

    // ---------------------------------------------------------------- sharing it --

    fun exists(ctx: Context) = file(ctx).length() > 0

    /** What to hand to Android's "share with". Not on the main thread. */
    @Throws(IOException::class)
    fun share(ctx: Context): Intent {
        val dir = File(ctx.cacheDir, "report")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder")
        val out = File(dir, "Ambiance-drive-report.txt")
        val f = file(ctx)
        out.writeText(about(ctx) + "\n" + if (f.exists()) f.readText() else "")
        return Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", out))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun about(ctx: Context): String = buildString {
        appendLine("Ambiance ${BuildConfig.VERSION_NAME} on ${Build.MODEL}, Android ${Build.VERSION.RELEASE}. No places, no songs, nothing that was said.")
        appendLine("Android Auto may show it: ${yes(CarInstall.ready(ctx))}. Sees the song: ${yes(MusicSyncBridge.hasAccess(ctx))}. May use the speed: ${yes(PhoneSpeed.allowed(ctx))}.")
        if (Build.VERSION.SDK_INT >= 28) {
            val limited = ctx.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted == true
            appendLine("Stopped by the phone when closed: ${yes(limited)}. How often used, as Android sees it: ${ctx.getSystemService(UsageStatsManager::class.java)?.appStandbyBucket}.")
        }
        if (Build.VERSION.SDK_INT >= 30) append(ends(ctx))
    }

    private fun yes(b: Boolean) = if (b) "yes" else "no"

    /** When and why Ambiance was ended lately. */
    @RequiresApi(30)
    private fun ends(ctx: Context): String {
        val all = try {
            ctx.getSystemService(ActivityManager::class.java)?.getHistoricalProcessExitReasons(ctx.packageName, 0, 12).orEmpty()
        } catch (_: RuntimeException) { emptyList() }
        val f = SimpleDateFormat("d MMM HH:mm:ss", Locale.ROOT)
        return all.joinToString("") { "Ended ${f.format(Date(it.timestamp))}: ${why(it)}\n" }
    }

    @RequiresApi(30)
    private fun why(e: ApplicationExitInfo) = when (e.reason) {
        ApplicationExitInfo.REASON_ANR -> "it did not answer"
        ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE -> "a fault"
        ApplicationExitInfo.REASON_EXIT_SELF -> "by itself"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "the phone needed the memory"
        ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED -> "stopped by hand, or updated"
        else -> "reason ${e.reason}"
    } + ", importance ${e.importance}"
}
