package com.ambiance.hycross.afterglow

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.smart.CarArrival
import com.ambiance.hycross.sound.CarSound

/**
 * What lets Ambiance see which song the phone plays: Android shows media sessions only to an app
 * with notification access. No notification is ever read. There is no onNotificationPosted here, and
 * the manifest turns every kind of notification off, so Android does not send Ambiance any.
 *
 * Android keeps an allowed listener running, so Music Sync follows the music with the screen off
 * and Ambiance closed, without a service of its own.
 */
class MusicListener : NotificationListenerService() {

    override fun onListenerConnected() {
        connected = true
        PlayerSounds.watch(this)
        CarArrival.watch(this)
        NowPlaying.sync(this)
        CarSound.start(this)
    }

    override fun onListenerDisconnected() {
        gone()
        // Android may drop the listener; ask for it back while Music Sync or the car sound needs it
        if (MusicSyncBridge.isOn(this) || CarSound.state.value.on) bindAgain(this)
    }

    override fun onDestroy() {
        gone()
        super.onDestroy()
    }

    private fun gone() {
        connected = false
        NowPlaying.sync(this)
        CarSound.start(this)
    }

    companion object {
        /** Android has the listener running: the access is given, and the song can be read. */
        @Volatile
        var connected = false
            private set

        /** The access is given but Android has not started the listener (it can lose it after an update). */
        @JvmStatic
        fun bindAgain(ctx: Context) {
            if (connected) return
            try {
                requestRebind(ComponentName(ctx, MusicListener::class.java))
            } catch (_: RuntimeException) {
                // the access has just been taken back
            }
        }
    }
}
