package com.ambiance.hycross.sound

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.afterglow.MusicListener
import com.ambiance.hycross.afterglow.NowPlaying
import com.ambiance.hycross.afterglow.PlayerSounds
import com.ambiance.hycross.smart.CarArrival
import com.ambiance.hycross.sound.brain.GenreLookup
import com.ambiance.hycross.sound.brain.SongName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * The phone around the sound, as it really is. What Ambiance watches already is not watched twice: the song and the
 * players' streams come from Music Sync's parts, Android Auto from the lights' ([CarArrival]).
 */
internal class Phone(private val app: Context, private val handler: Handler) : Around {
    private val main = Handler(Looper.getMainLooper())
    private val names = HashMap<String, String>()
    /** Looks at the Bluetooth outputs again, while someone listens. */
    @Volatile private var lookAtOutputs: (() -> Unit)? = null

    override val song: Flow<Song?> = flow {
        val me = Any() // each for itself: one that begins before the last has ended is not ended with it
        try {
            withContext(Dispatchers.Main) { NowPlaying.hold(app, me, true, cover = false) }
            emitAll(NowPlaying.song)
        } finally {
            main.post { NowPlaying.hold(app, me, false) }
        }
    }.map { t -> t?.let { Song(it.pkg, it.title, it.artist, it.album, it.playing) } }.distinctUntilChanged()

    override val streams: Flow<Map<String, PlayerSounds.Stream>> = flow {
        withContext(Dispatchers.Main) { PlayerSounds.watch(app) }
        emitAll(PlayerSounds.streams)
    }

    override val androidAuto: Flow<Boolean> = flow {
        CarArrival.watch(app)
        emitAll(CarArrival.androidAuto)
    }

    override val bluetooth: Flow<List<BluetoothOutput>> = callbackFlow {
        val audio = app.getSystemService(AudioManager::class.java)
        val heard = object : AudioDeviceCallback() { // it is told at once what there is
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
            fun look() {
                trySend(audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
                    .map { it.productName.toString() }.distinct().sorted())
            }
        }
        audio.registerAudioDeviceCallback(heard, handler)
        lookAtOutputs = heard::look
        awaitClose {
            lookAtOutputs = null
            audio.unregisterAudioDeviceCallback(heard)
        }
        // whether one says it is a car shows only with the permission the lights have, which may be given later
    }.map { all -> all.map { BluetoothOutput(it, saysCar(it)) } }.distinctUntilChanged()

    /** Whether the device of this name says of itself that it is a car's. Without the permission the lights have, nobody knows. */
    @SuppressLint("MissingPermission")
    private fun saysCar(name: String): Boolean = try {
        app.getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices.orEmpty()
            .any { it.name == name && it.bluetoothClass?.deviceClass in CARS }
    } catch (_: SecurityException) {
        false
    }

    override val otherApp: Flow<Boolean> = callbackFlow {
        val heard = AutoEq.Listener { trySend(it.inCharge) }
        // The first answer counts even when it is no news: until then nobody knows
        AutoEq.addListener(app, heard) { trySend(AutoEq.now.inCharge) }
        awaitClose { AutoEq.removeListener(app, heard) }
    }.distinctUntilChanged()

    override fun access() = MusicSyncBridge.hasAccess(app)
    override fun sees() = MusicListener.connected

    override fun askAgain() {
        if (access()) MusicListener.bindAgain(app)
        AutoEq.look(app, null)
        lookAtOutputs?.invoke()
    }

    override fun nameOf(pkg: String): String = names.getOrPut(pkg) {
        info(pkg)?.let { app.packageManager.getApplicationLabel(it).toString() } ?: pkg.substringAfterLast('.')
    }

    private fun info(pkg: String): ApplicationInfo? = try {
        app.packageManager.getApplicationInfo(pkg, 0)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    override suspend fun kindOf(song: SongName): GenreLookup.Answer? = withContext(Dispatchers.IO) {
        GenreLookup.ask(song.title, song.artist, Locale.getDefault().country)
    }

    override val canSearch: Boolean get() = StreamDump.allowed(app)

    override suspend fun search(pkg: String, known: Int?): Int? = withContext(Dispatchers.IO) {
        info(pkg)?.let { StreamDump.find(it.uid, known) }
    }

    override fun found(pkg: String, session: Int) = PlayerSounds.found(pkg, session)
    override fun now(): Long = SystemClock.elapsedRealtime()

    override fun log(text: String) {
        Log.i("AmbianceSound", text)
    }

    private companion object {
        /** Most cars call themselves hands-free; earbuds are headsets or headphones. */
        val CARS = setOf(BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO, BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE)
    }
}
