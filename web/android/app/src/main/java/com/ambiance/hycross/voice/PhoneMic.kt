package com.ambiance.hycross.voice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder

/** The phone's own microphone, while Ambiance is in front on the phone. */
class PhoneMic : Ears.Source {
    @Volatile private var rec: AudioRecord? = null

    @SuppressLint("MissingPermission") // Ears has checked it
    override fun open(): Boolean {
        val least = AudioRecord.getMinBufferSize(Ears.RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) return false
        val r = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, Ears.RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(least, Ears.CHUNK * 4),
        )
        rec = r
        if (r.state != AudioRecord.STATE_INITIALIZED) return false
        r.startRecording()
        return r.recordingState == AudioRecord.RECORDSTATE_RECORDING
    }

    override fun read(buf: ByteArray): Int = rec?.read(buf, 0, buf.size) ?: -1

    override fun close() {
        val r = rec ?: return
        rec = null
        try { r.stop() } catch (_: IllegalStateException) {}
        r.release()
    }
}
