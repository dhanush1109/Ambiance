package com.ambiance.hycross.voice

import android.content.Context
import java.io.File
import java.io.FileInputStream

/**
 * Only in the desk test app (gradlew -Pdesk): a recording instead of the microphone, so what is said
 * can be the same every time and nobody has to speak. files/say.wav, 16 kHz, one channel; played at
 * the speed of speech.
 */
class DeskSource(private val file: File) : Ears.Source {
    private var input: FileInputStream? = null

    override fun open(): Boolean {
        input = FileInputStream(file).also { it.skip(44) }
        return true
    }

    override fun read(buf: ByteArray): Int {
        Thread.sleep(buf.size / 32L)
        val n = input?.read(buf) ?: -1
        return if (n > 0) n else buf.size.also { buf.fill(0) } // and then quiet
    }

    override fun close() {
        input?.close()
    }

    companion object {
        @JvmStatic
        fun of(ctx: Context): Ears.Source? =
            File(ctx.filesDir, "say.wav").takeIf { ctx.packageName.endsWith(".desk") && it.exists() }?.let { DeskSource(it) }
    }
}
