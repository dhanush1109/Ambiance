package com.ambiance.hycross.lights

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.car.CardiFrames
import com.ambiance.hycross.car.WriteRoutes
import com.ambiance.hycross.drive.DriveLog
import com.ambiance.hycross.smart.Look
import com.ambiance.hycross.smart.SmartSettings
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.EnumSet
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ambiance's one link to the ambient controller.
 *
 * The page on the phone, the same page on the car screen, the car's own menus, Music Sync and the
 * greeting all light the cabin through here. There used to be three links, one each, that had to hand
 * the controller to each other and could each fail in their own way; now whoever has something to
 * show says so ([want]) and sends ([send]), and the link looks after itself:
 *
 * - it stays open while anyone wants it, and closes [LINGER_MS] after the last one leaves, so another
 *   phone can have the lights (the controller takes one phone at a time);
 * - it comes back by itself after a drop ([RetryPlan]) and says again what the lights were showing
 *   ([Shown]): the controller may have lost its power as the engine started;
 * - it sends one command at a time, [GAP_MS] apart, only the newest of each kind ([SendQueue]), in the
 *   way this controller takes them ([WriteRoutes]);
 * - before the first colour or effect on a new link it switches the controller's own microphone mode
 *   off, which would go on moving the lights by itself.
 *
 * Any thread may call it. Its work runs on a thread of its own; listeners are told on the main one.
 */
@SuppressLint("MissingPermission") // every Bluetooth call is behind permitted()
object LightsLink {
    private const val TAG = "AmbianceLights"
    /** The one controller Ambiance talks to: web/src/config/device.js. */
    const val PINNED_MAC = "7B:F7:38:62:BA:8A"
    private const val NAME = "ATW-FWD-AAA6"
    /**
     * Only in the test app that sits beside the real one (gradlew -Pdesk): any controller will do,
     * such as a laptop playing one (tools/car-sim/laptop-box.py), whose address is its own.
     */
    private val deskTest get() = app?.packageName?.endsWith(".desk") == true
    private val SERVICE = UUID.fromString(CardiFrames.SERVICE_UUID)

    /** As the page's own queue (commandQueue.js): frames pushed back to back may be lost. */
    private const val GAP_MS = 40L
    /** A write with no answer by then is taken as lost. */
    private const val STUCK_MS = 1_500L
    private const val SILENCES = 3
    private const val CONNECT_MS = 10_000L
    /** Android does the waiting in a standing request; asked afresh now and then, since one made before Bluetooth went off and on is dead. */
    private const val PATIENT_MS = 60_000L
    private const val SCAN_MS = 5_000L
    private const val LINGER_MS = 20_000L
    /** Something is waiting to be sent but nobody holds the link: give up reaching for it after this. */
    private const val ERRAND_MS = 60_000L
    private const val BUSY_MS = 25L
    private const val BUSY_TRIES = 60
    private const val STAMP_MS = 60_000L
    /** Nothing more was sent for this long: the run of commands is over, and is said once more ([Repeat]). */
    private const val REPEAT_MS = 350L
    /** With Android Auto connected and the link let go: how often to write down that the drive goes on. */
    private const val DRIVE_MS = 5 * 60_000L
    private const val WELCOME_MS = 5_000L
    /** A cue that is worth opening the link for comes within this, or not at all: another phone may have the lights. */
    private const val REACH_MS = 12_000L

    /**
     * Who wants the lights. CLASSIC is the page of version 1, opened from the new screens and closed again: each lets go only
     * for itself. CUE holds the link for as long as something is lent ([lend]), and never sends by itself.
     */
    enum class Who { PHONE, CLASSIC, CAR, MUSIC, GREETING, CUE }

    enum class State { IDLE, CONNECTING, READY, FAILED }

    /** Why the lights are not linked: out of reach or unpowered, held by another phone (likely), Bluetooth off, not allowed. */
    const val AWAY = "away"
    const val TAKEN = "taken"
    const val BLUETOOTH_OFF = "bluetooth"
    const val NOT_ALLOWED = "permission"
    const val REFUSED = "refused"

    /** [link] counts the links opened so far: the same number is the same link, told about again. */
    class Now(@JvmField val state: State, @JvmField val detail: String?, @JvmField val trouble: String?, @JvmField val link: Int = 0)

    fun interface Listener {
        /** The link opened, closed, or could not. On the main thread. */
        fun onLights(now: Now)
    }

    fun interface Watcher {
        /** [who] tells the lights something. On the main thread. So a screen can show what the cabin shows, the music's light too. */
        fun onTold(who: Who, frame: ByteArray)
    }

    private val lentNow = MutableStateFlow<Cue?>(null)
    /** The sign the handles and feet give just now ([lend]); null while they have their own light, or fade back to it. */
    @JvmStatic
    val cue: StateFlow<Cue?> = lentNow.asStateFlow()

    private val thread = HandlerThread("ambiance-lights").apply { start() }
    private val h = Handler(thread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val watchers = CopyOnWriteArraySet<Watcher>()

    @Volatile private var app: Context? = null
    @Volatile private var handAt = 0L
    @Volatile private var now = Now(State.IDLE, null, null)

    // on the link's own thread from here
    private val users = EnumSet.noneOf(Who::class.java)
    private var lingerUntil = 0L
    private var errandUntil = 0L
    private val queue = SendQueue()
    private val shown = Shown()
    private val loan = Loan()
    private var lending = false
    /** Waits for the link to open. */
    private var reaching: Cue? = null
    private val plan = RetryPlan()
    private var gatt: BluetoothGatt? = null
    private var routes: WriteRoutes? = null
    private var linking = false
    private var ready = false
    private var scanning: ScanCallback? = null
    private var found: BluetoothDevice? = null
    private var retryAt = 0L
    private var flying: Pair<Kind, ByteArray>? = null
    private var busy = 0
    private var paced = BluetoothGatt.CONNECTION_PRIORITY_BALANCED
    private var lastSentAt = 0L
    private var stampedAt = 0L
    /** This link has not yet been told to stop listening to the cabin by itself. */
    private var micUnknown = false
    private var freshDrive = false
    private val drive = Drive()
    private var opens = 0
    private val repeat = Repeat()
    private var watchingBluetooth = false
    /** The way to start with on the next link, when the last one went silent. */
    private var tryWay: String? = null
    private var silences = 0
    private var told = "" // the last trouble logged, so it is said once

    private val pumpRun = Runnable { pump() }
    private val openRun = Runnable { open() }
    private val lateRun = Runnable { late() }
    private val stuckRun = Runnable { stuck() }
    private val leaveRun = Runnable { leaveIfUnwanted() }
    private val noWelcomeRun = Runnable { claimWelcome() }
    private val repeatRun = Runnable {
        if (!ready || queue.size > 0 || flying != null) return@Runnable
        for ((k, f) in repeat.take()) queue.put(k, f)
        pump()
    }
    private val loanRun = Runnable { fade() }
    private val reachRun = Runnable {
        reaching = null
        if (!loan.lent) letGo(Who.CUE)
    }
    private val driveRun = object : Runnable {
        override fun run() {
            if (!drive.going) return
            stamp()
            h.postDelayed(this, DRIVE_MS)
        }
    }

    private fun clock() = SystemClock.elapsedRealtime()

    // ------------------------------------------------------------------ api --

    @JvmStatic
    fun state(): Now = now

    @JvmStatic
    fun isReady(): Boolean = now.state == State.READY

    @JvmStatic
    fun addListener(l: Listener) { listeners.add(l) }

    @JvmStatic
    fun removeListener(l: Listener) { listeners.remove(l) }

    @JvmStatic
    fun watch(w: Watcher, on: Boolean) { if (on) watchers.add(w) else watchers.remove(w) }

    /** [who] has something to show for as long as [on]: open the link and keep it, or let it go. */
    @JvmStatic
    fun want(ctx: Context, who: Who, on: Boolean) {
        val a = ctx.applicationContext
        h.post {
            attach(a)
            if (on) {
                users.add(who)
                pace()
                // whoever asks is told, even one who had asked before: a page that was loaded again knows nothing
                if (ready) tell(State.READY, "Connected", null) else tryNow()
            } else letGo(who)
        }
    }

    private fun letGo(who: Who) {
        if (!users.remove(who)) return
        pace()
        if (users.isEmpty()) linger()
    }

    /** Nobody holds the link: it closes in a while. */
    private fun linger() {
        lingerUntil = clock() + LINGER_MS
        h.removeCallbacks(leaveRun)
        h.postDelayed(leaveRun, LINGER_MS)
    }

    /** Android Auto connected or went: a drive lasts as long as it does ([Drive]). */
    @JvmStatic
    fun inCar(ctx: Context, here: Boolean) {
        val a = ctx.applicationContext
        h.post {
            attach(a)
            if (drive.car(here, ready)) stamp()
            h.removeCallbacks(driveRun)
            driveRun.run()
        }
    }

    private fun attach(a: Context) {
        app = a
        if (watchingBluetooth) return
        watchingBluetooth = true
        giveBackLate()
        // Android mostly says nothing about a link that goes with Bluetooth itself
        a.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, i: Intent) {
                when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0)) {
                    BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                        if (!ready && !linking && scanning == null) return
                        scanning = null // it ended with Bluetooth
                        flying?.let { (k, f) -> queue.putBack(k, f) }
                        val owes = lending
                        drop()
                        if (owes) comeBack()
                        found = null
                        if (wanted()) cannot("Bluetooth is off", BLUETOOTH_OFF) else quiet()
                    }
                    BluetoothAdapter.STATE_ON -> if (wanted()) tryNow()
                }
            }
        }, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), null, h)
    }

    /**
     * One command, as soon as its turn comes. The link opens for it if it has to. False for one
     * Ambiance never sends ([LightRules.kindOf]). [untouchedSince]: only if no screen has sent anything
     * since then (elapsedRealtime), for lights that change by themselves.
     */
    @JvmStatic
    @JvmOverloads
    fun send(ctx: Context, who: Who, frame: ByteArray, untouchedSince: Long = Long.MAX_VALUE): Boolean {
        val kind = LightRules.kindOf(frame)
        if (kind == null) {
            Log.w(TAG, "not a command for the lights: ${String(frame, Charsets.US_ASCII)}")
            return false
        }
        val a = ctx.applicationContext
        h.post {
            attach(a)
            if (handAt > untouchedSince) return@post
            // Music Sync's colours are the song's: what comes back after a drop, or after the music, is the driver's own look
            if (who != Who.MUSIC) shown.note(kind, frame)
            if (who == Who.PHONE || who == Who.CLASSIC || who == Who.CAR) handAt = clock()
            if (watchers.isNotEmpty()) main.post { for (w in watchers) w.onTold(who, frame) }
            put(kind, frame)
            errandUntil = clock() + ERRAND_MS
            if (users.isEmpty()) linger()
            if (ready) pump() else if (!linking && scanning == null) tryNow()
        }
        return true
    }

    /** All that is meant for the cabin goes this way: while a part of it is lent, what is for that part waits ([Loan]). */
    private fun put(kind: Kind, frame: ByteArray) {
        for ((k, f) in loan.pass(kind, frame)) queue.put(k, f)
        if (loan.lent != lending) lentChanged()
    }

    // --------------------------------------------------------------- a sign --

    /**
     * The handles and feet give a sign for a moment, whoever has the cabin, and get their own light back ([takeBack], or after
     * [Cue.longestMs]). Nothing else hears of it, and nothing of it is kept. [reach]: open the link for it if it is not there.
     */
    @JvmStatic
    @JvmOverloads
    fun lend(ctx: Context, cue: Cue, reach: Boolean = false) {
        val a = ctx.applicationContext
        h.post {
            attach(a)
            if (ready) lendNow(cue)
            // a link that opens is told everything afresh, and an effect would begin anew for a sign that cannot be given
            else if (reach && reaching == null && loan.would(cue)) {
                reaching = cue
                users.add(Who.CUE)
                h.postDelayed(reachRun, REACH_MS)
                tryNow()
            }
        }
    }

    /** Whoever asked for [cue] is done with it: the handles and feet fade back to what they would have shown by now. */
    @JvmStatic
    fun takeBack(cue: Cue) {
        h.post {
            if (reaching == cue) {
                h.removeCallbacks(reachRun)
                reachRun.run()
            }
            loan.done(cue)
            fade()
        }
    }

    /** Someone reached for the lights, on any screen: what was lent is theirs again at once. */
    @JvmStatic
    fun handsOn() {
        h.post {
            for ((k, f) in loan.handsOn()) queue.put(k, f)
            lentChanged()
            pump()
        }
    }

    private fun lendNow(cue: Cue) {
        val most = app?.let { SmartSettings.ceiling(it)[1] } ?: return
        if (loan.ask(cue, clock(), most)) fade() else if (!loan.lent) letGo(Who.CUE)
    }

    /**
     * Told a moment ago, and nobody has stayed: the engine was started, or the link broke as a sign was given back. The light is
     * to come back all the same.
     */
    private fun comeBack() {
        if (users.isNotEmpty() || clock() >= lingerUntil) return
        for ((k, f) in shown.again().ifEmpty { savedLook() }) put(k, f)
        errandUntil = clock() + ERRAND_MS
    }

    /** One step of the way there or back, and the next when it is due. */
    private fun fade() {
        h.removeCallbacks(loanRun)
        for ((k, f) in loan.next(clock())) queue.put(k, f)
        lentChanged()
        loan.wait(clock())?.let { h.postDelayed(loanRun, it) }
        pump()
    }

    private fun lentChanged() {
        if (lentNow.value != loan.cue) {
            note(loan.cue?.let { "a sign at the feet: ${it.name.lowercase(Locale.ROOT)}" } ?: "the sign is over")
            lentNow.value = loan.cue
        }
        if (loan.lent == lending) return
        lending = loan.lent
        // Ambiance may end in the middle of it, and the controller would go on showing it
        prefs()?.edit()?.run { if (lending) putLong("lent", System.currentTimeMillis()) else remove("lent") }?.apply()
        if (lending) {
            users.add(Who.CUE)
            pace()
        } else {
            h.removeCallbacks(loanRun)
            if (reaching == null) letGo(Who.CUE)
        }
    }

    /** Ambiance ended while something was lent, and this is its next beginning: the owner's look once more. */
    private fun giveBackLate() {
        val since = prefs()?.getLong("lent", 0L) ?: 0L
        if (since == 0L) return
        prefs()?.edit()?.remove("lent")?.apply()
        if (Drive.isNew(since, System.currentTimeMillis())) return // without power since, or welcomed since
        note("Ambiance had ended during a sign at the feet")
        for ((k, f) in savedLook()) queue.put(k, f)
        errandUntil = clock() + ERRAND_MS
        if (users.isEmpty()) linger()
        h.post { tryNow() }
    }

    /** When a screen last sent anything (elapsedRealtime): after that, nothing automatic may change the lights. */
    @JvmStatic
    fun lastHandAt(): Long = handAt

    /** The car may be here now (Android Auto connected, a screen opened): stop waiting and try, if anyone wants the lights. */
    @JvmStatic
    fun near() {
        h.post { if (!ready && wanted()) tryNow() }
    }

    /** Say again what the driver last chose (Music Sync has stopped, and nothing new was picked). */
    @JvmStatic
    fun showAgain() {
        h.post {
            for ((k, f) in shown.again().ifEmpty { savedLook() }) put(k, f)
            pump()
        }
    }

    /** A drive has begun and nobody has welcomed it yet: asked without taking it ([claimWelcome]). */
    @JvmStatic
    fun newDrive(): Boolean = synchronized(this) { freshDrive }

    /**
     * True once a drive, to whoever asks first: the lights have not been linked for a while, so a
     * welcome is in order. Everyone after that leaves the cabin as it is.
     */
    @JvmStatic
    fun claimWelcome(): Boolean = synchronized(this) { freshDrive.also { freshDrive = false } }

    /** When this phone last talked to the lights (wall clock); 0: never. */
    @JvmStatic
    fun lastReached(ctx: Context): Long =
        if (isReady()) System.currentTimeMillis() else ctx.getSharedPreferences("ambiance_lights", Context.MODE_PRIVATE).getLong("linkedAt", 0L)

    /** What would keep a command from the lights right now, in words for the driver; null when nothing would. */
    @JvmStatic
    fun blocked(ctx: Context): String? = when {
        !permitted(ctx, connectPermission) -> "Open Ambiance on your phone to allow Bluetooth, when it is safe to do so"
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter?.isEnabled != true -> "Bluetooth is off"
        else -> null
    }

    /** Someone looked: the lights do not do as they are told. Send another way from now on. */
    @JvmStatic
    fun anotherWay() {
        h.post {
            val r = routes ?: return@post
            r.next()
            micUnknown = true
            note("not obeyed: writing to $r")
        }
    }

    /** Someone looked: they do. Remember the way for every link from now on. */
    @JvmStatic
    fun rememberWay() {
        h.post {
            val r = routes ?: return@post
            tryWay = null
            prefs()?.edit()?.putString("way", r.way())?.apply()
            note("obeyed: remembering $r")
        }
    }

    /** What happened lately, for the report the owner can share. Nothing personal: no address, no songs. */
    @JvmStatic
    fun report(): String = synchronized(log) { log.joinToString("\n") }

    // ---------------------------------------------------------------- link --

    private fun wanted() = users.isNotEmpty() || (queue.size > 0 && clock() < errandUntil)

    /** Something new asks for the lights: do not sit out a wait. */
    private fun tryNow() {
        if (ready || linking && !plan.patient) return
        if (scanning != null) return
        if (linking) drop()
        plan.reset()
        retryAt = 0L
        open()
    }

    private fun open() {
        h.removeCallbacks(openRun)
        val ctx = app ?: return
        if (ready || linking || scanning != null || !wanted()) return
        val wait = retryAt - clock()
        if (wait > 0) {
            h.postDelayed(openRun, wait)
            return
        }
        if (!permitted(ctx, connectPermission)) return cannot("Allow Nearby devices for Ambiance on your phone", NOT_ALLOWED)
        val adapter = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            ?: return cannot("This phone has no Bluetooth", BLUETOOTH_OFF)
        if (!adapter.isEnabled) return cannot("Bluetooth is off", BLUETOOTH_OFF)
        if ((plan.scanFirst || deskTest) && found == null && look(ctx, adapter)) return
        val device = found ?: try { adapter.getRemoteDevice(PINNED_MAC) } catch (e: IllegalArgumentException) { return }
        val patient = plan.patient
        linking = true
        if (!patient) tell(State.CONNECTING, "Connecting to your controller", null)
        // TRANSPORT_LE explicitly: otherwise a dual-mode address can be tried as classic Bluetooth
        gatt = try {
            device.connectGatt(ctx, patient, callback, BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, h)
        } catch (e: RuntimeException) {
            note("connect: ${e.javaClass.simpleName}")
            null
        }
        if (gatt == null) return failed("Could not reach the controller", AWAY)
        note(if (patient) "waiting for the controller to appear" else "connecting" + if (found != null) " to the one just seen" else "")
        h.postDelayed(lateRun, if (patient) PATIENT_MS else CONNECT_MS)
    }

    /**
     * Look for the controller before the next try. Seen, Android knows how to address it; not seen, it
     * has no power, is out of reach, or another phone has it (it goes quiet while linked).
     */
    private fun look(ctx: Context, adapter: BluetoothAdapter): Boolean {
        // Android 11 and older call it a matter of location
        val allowed = if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_SCAN else Manifest.permission.ACCESS_FINE_LOCATION
        if (!permitted(ctx, allowed)) return false
        val scanner = adapter.bluetoothLeScanner ?: return false
        val cb = object : ScanCallback() {
            override fun onScanResult(type: Int, r: ScanResult) {
                h.post {
                    if (scanning !== this) return@post
                    endLook(scanner)
                    found = r.device
                    note("seen, signal ${r.rssi}")
                    open()
                }
            }
        }
        val filters = if (deskTest) listOf(ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build())
        else listOf(ScanFilter.Builder().setDeviceAddress(PINNED_MAC).build(), ScanFilter.Builder().setDeviceName(NAME).build())
        try {
            scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        } catch (e: RuntimeException) {
            note("scan: ${e.javaClass.simpleName}")
            return false
        }
        scanning = cb
        h.postDelayed({
            if (scanning !== cb) return@postDelayed
            endLook(scanner)
            note("not seen in ${SCAN_MS / 1000} s")
            failed("The controller has no power, is out of reach, or another phone is using it", TAKEN)
        }, SCAN_MS)
        return true
    }

    private fun endLook(scanner: android.bluetooth.le.BluetoothLeScanner) {
        val cb = scanning ?: return
        scanning = null
        try { scanner.stopScan(cb) } catch (_: RuntimeException) {}
    }

    /** A try that got no answer in its time. */
    private fun late() {
        if (ready || !linking) return
        if (plan.patient) {
            drop()
            plan.failed()
            open()
        } else failed("The controller did not answer", AWAY)
    }

    private fun failed(why: String, trouble: String) {
        drop()
        found = null
        val wait = plan.failed()
        retryAt = clock() + wait
        if (!wanted()) return quiet()
        cannot(why, trouble)
        h.postDelayed(openRun, wait)
    }

    private fun cannot(why: String, trouble: String) {
        if (told != why) note(why)
        told = why
        tell(State.FAILED, why, trouble)
        if (trouble == BLUETOOTH_OFF || trouble == NOT_ALLOWED) {
            // neither mends itself; look again now and then while someone wants the lights
            h.removeCallbacks(openRun)
            h.postDelayed(openRun, 5_000)
        }
    }

    /** Close whatever is open or being tried. Every try ends here: one left behind holds the controller, and its late answer would spoil the next. */
    private fun drop() {
        h.removeCallbacks(lateRun)
        h.removeCallbacks(stuckRun)
        h.removeCallbacks(pumpRun)
        h.removeCallbacks(repeatRun)
        repeat.clear()
        val g = gatt
        gatt = null
        routes = null
        flying = null
        busy = 0
        paced = BluetoothGatt.CONNECTION_PRIORITY_BALANCED
        linking = false
        if (ready) stamp()
        ready = false
        // The next link is told everything afresh: what is left of a sign would come after that, and stay
        if (loan.lost()) queue.forget(Kind.COLOUR_REAR, Kind.BRIGHT_REAR)
        lentChanged()
        if (g != null) {
            try { g.disconnect() } catch (_: RuntimeException) {}
            try { g.close() } catch (_: RuntimeException) {}
        }
    }

    private fun leaveIfUnwanted() {
        if (users.isNotEmpty()) return
        val left = lingerUntil - clock()
        if (left > 0) {
            h.postDelayed(leaveRun, left)
            return
        }
        if (queue.size > 0 && clock() < errandUntil) {
            h.postDelayed(leaveRun, 1_000)
            return
        }
        quiet()
    }

    private fun quiet() {
        val had = ready || linking
        drop()
        queue.clear()
        plan.reset()
        retryAt = 0L
        h.removeCallbacks(openRun)
        if (had) note("letting go")
        tell(State.IDLE, null, null)
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g !== gatt) return // an older try
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                h.removeCallbacks(lateRun)
                h.postDelayed(lateRun, CONNECT_MS)
                if (!g.discoverServices()) failed("The controller did not answer", AWAY)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                note(if (ready) "the link dropped ($status)" else "no link ($status)")
                if (ready) {
                    flying?.let { (k, f) -> queue.putBack(k, f) }
                    drop()
                    found = null
                    plan.reset()
                    comeBack()
                    if (!wanted()) return quiet()
                    retryAt = clock() + plan.failed()
                    tell(State.CONNECTING, "Reconnecting to your controller", null)
                    h.postDelayed(openRun, retryAt - clock())
                } else failed("The controller is out of reach, or another phone has it", AWAY)
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt || ready) return
            // a radio error here says nothing about what the device is: only try again
            if (status != BluetoothGatt.GATT_SUCCESS) return failed("The controller did not answer ($status)", AWAY)
            val service = g.getService(SERVICE)
            val r = WriteRoutes.of(service, tryWay ?: rememberedWay())
                ?: return failed("This is not the ambient controller", AWAY)
            note("linked: ${WriteRoutes.describe(service)}; writing to $r")
            opened(r)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (g !== gatt || flying == null) return
            if (status == BluetoothGatt.GATT_SUCCESS) landed() else refused("answered $status")
        }
    }

    private fun opened(r: WriteRoutes) {
        h.removeCallbacks(lateRun)
        routes = r
        ready = true
        linking = false
        plan.reset()
        told = ""
        micUnknown = true
        opens++
        val fresh = drive.linked(prefs()?.getLong("linkedAt", 0L) ?: 0L, System.currentTimeMillis())
        h.removeCallbacks(driveRun)
        if (drive.going) h.postDelayed(driveRun, DRIVE_MS)
        synchronized(this) { freshDrive = fresh }
        // nobody welcomed it: whoever opens a screen later in the drive must not either
        h.removeCallbacks(noWelcomeRun)
        h.postDelayed(noWelcomeRun, WELCOME_MS)
        stamp()
        // The controller may have forgotten everything. Music Sync paints for itself, and so does whoever welcomes a new drive.
        if (!users.contains(Who.MUSIC) && !fresh) {
            val since = ArrayList<Pair<Kind, ByteArray>>()
            generateSequence { queue.poll() }.toCollection(since)
            // nothing told yet: Android has closed and started Ambiance during a stop, and only the saved look is left
            for ((k, f) in shown.again().ifEmpty { savedLook() }) put(k, f)
            for ((k, f) in since) queue.put(k, f)
        }
        pace()
        tell(State.READY, "Connected", null)
        reaching?.let {
            h.removeCallbacks(reachRun)
            reaching = null
            lendNow(it)
        }
        pump()
    }

    /** After dark no brighter than light may be that nobody has just asked for. */
    private fun savedLook(): List<Pair<Kind, ByteArray>> = try {
        app?.let { a -> SmartSettings.ceiling(a).let { m -> Look.chosen(a)?.whole(a, m[0], m[1]) } }.orEmpty().mapNotNull { f -> LightRules.kindOf(f)?.let { it to f } }
    } catch (e: RuntimeException) {
        note("saved look: ${e.javaClass.simpleName}")
        emptyList()
    }

    /**
     * The phone meets the controller often (every 15 ms or so) while anyone is using the lights. At the usual pace two
     * commands sent [GAP_MS] apart may still arrive in the same meeting, one on the heels of the other; and a beat should be
     * seen when it is heard. Nobody using them: the usual pace, which costs the phone less.
     */
    private fun pace() {
        val want = if (users.isNotEmpty()) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED
        if (!ready || want == paced) return
        paced = want
        try { gatt?.requestConnectionPriority(want) } catch (_: RuntimeException) {}
    }

    // ------------------------------------------------------------- sending --

    private fun pump() {
        if (!ready || flying != null) return
        val g = gatt ?: return
        val r = routes ?: return
        val wait = GAP_MS - (clock() - lastSentAt)
        if (wait > 0) {
            h.removeCallbacks(pumpRun)
            h.postDelayed(pumpRun, wait)
            return
        }
        var next = queue.poll() ?: return
        if (micUnknown && (LightRules.isColour(next.first) || next.first == Kind.MODE)) {
            // past the queue, which holds one command of a kind: an "on" may be waiting there
            queue.putBack(next.first, next.second)
            next = Kind.MIC to CardiFrames.mic(false)
        }
        val (kind, frame) = next
        if (kind == Kind.MIC) micUnknown = LightRules.on(frame)
        flying = next
        lastSentAt = clock()
        when (write(g, r, frame)) {
            SENT -> { busy = 0; h.postDelayed(stuckRun, STUCK_MS) }
            BUSY -> {
                // the phone is still at an earlier one, perhaps another app's: this way is fine, only wait
                flying = null
                queue.putBack(kind, frame)
                if (++busy >= BUSY_TRIES) {
                    note("the phone stayed busy")
                    return lost()
                }
                h.removeCallbacks(pumpRun)
                h.postDelayed(pumpRun, BUSY_MS)
            }
            NO -> refused("not allowed")
            else -> {
                // the link is gone and Android has not said so yet, or Bluetooth is being switched off
                flying = null
                queue.putBack(kind, frame)
                lost()
            }
        }
    }

    private const val SENT = 0
    private const val BUSY = 1
    private const val NO = 2
    private const val GONE = 3

    private fun write(g: BluetoothGatt, r: WriteRoutes, frame: ByteArray): Int = try {
        val c = r.channel()
        if (Build.VERSION.SDK_INT >= 33) {
            when (g.writeCharacteristic(c, frame, r.type())) {
                BluetoothStatusCodes.SUCCESS -> SENT
                BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY -> BUSY
                BluetoothStatusCodes.ERROR_GATT_WRITE_NOT_ALLOWED -> NO
                else -> GONE
            }
        } else {
            @Suppress("DEPRECATION")
            c.writeType = r.type()
            @Suppress("DEPRECATION")
            c.value = frame
            @Suppress("DEPRECATION")
            if (g.writeCharacteristic(c)) SENT
            // older Android says only "no": a channel that does not offer writing is the one kind it always refuses
            else if (c.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) == 0) NO
            else BUSY
        }
    } catch (e: RuntimeException) {
        note("write: ${e.javaClass.simpleName}")
        GONE
    }

    private fun landed() {
        h.removeCallbacks(stuckRun)
        flying?.let { (k, f) -> said(k, f) }
        flying = null
        silences = 0
        routes?.taken()
        if (clock() - stampedAt > STAMP_MS) stamp()
        pump()
    }

    /** One went out. The music's own need no repeat: the next beat is one. */
    private fun said(kind: Kind, frame: ByteArray) {
        h.removeCallbacks(repeatRun)
        if (users.contains(Who.MUSIC) || routes?.type() != BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) return repeat.clear()
        repeat.sent(kind, frame)
        h.postDelayed(repeatRun, REPEAT_MS)
    }

    /** The controller did not take it: the same command another way, if there is one it has not tried. */
    private fun refused(how: String) {
        h.removeCallbacks(stuckRun)
        val f = flying
        flying = null
        val r = routes ?: return
        val was = r.toString()
        if (r.refused()) {
            note("$was: $how; writing to $r")
            if (f != null) queue.putBack(f.first, f.second)
        } else {
            note("$was: $how; a command was dropped")
            tell(State.READY, "The controller refused a command", REFUSED)
        }
        pump()
    }

    /** No answer at all. Android keeps the channel blocked until it gives up on it, so begin a new link, another way. */
    private fun stuck() {
        val f = flying ?: return
        note("no answer to a command (writing to $routes)")
        val r = routes
        // one lost answer is a hiccup; several are not, unless someone has seen this way work
        if (r != null && ++silences >= SILENCES && r.way() != rememberedWay() && r.silent()) {
            tryWay = r.way()
            silences = 0
        }
        flying = null
        queue.putBack(f.first, f.second)
        lost()
    }

    private fun lost() {
        drop()
        comeBack()
        retryAt = clock() + plan.failed()
        tell(State.CONNECTING, "Reconnecting to your controller", null)
        h.removeCallbacks(openRun)
        h.postDelayed(openRun, retryAt - clock())
    }

    // -------------------------------------------------------------- around --

    private val connectPermission =
        if (Build.VERSION.SDK_INT >= 31) Manifest.permission.BLUETOOTH_CONNECT else Manifest.permission.BLUETOOTH

    private fun permitted(ctx: Context, p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun rememberedWay() = prefs()?.getString("way", null)

    private fun prefs() = app?.getSharedPreferences("ambiance_lights", Context.MODE_PRIVATE)

    /** The lights are linked now: tells one drive from the next ([Drive]). */
    private fun stamp() {
        stampedAt = clock()
        prefs()?.edit()?.putLong("linkedAt", System.currentTimeMillis())?.apply()
    }

    private fun tell(state: State, detail: String?, trouble: String?) {
        val n = Now(state, detail, trouble, opens)
        now = n
        main.post { for (l in listeners) l.onLights(n) }
    }

    private val log = ArrayDeque<String>()
    private val stampFormat = SimpleDateFormat("dd MMM HH:mm:ss", Locale.ROOT)

    private fun note(what: String) {
        Log.i(TAG, what)
        DriveLog.note("lights: $what")
        synchronized(log) {
            if (log.size >= 300) log.removeFirst()
            log.addLast("${stampFormat.format(Date())}  $what")
        }
    }
}
