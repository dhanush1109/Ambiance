package com.ambiance.hycross.sound.brain

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One question to a web service. Blocks: never on the main thread, nor on the sound's. */
internal object Web {
    private const val MOST = 512 * 1024

    /** @throws IOException when there is no answer within [ms], or not a good one */
    fun ask(url: String, ms: Int): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = ms
            c.readTimeout = ms
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Android") // left to itself, Android names the model of the phone
            if (c.responseCode !in 200..299) throw IOException("answer ${c.responseCode}")
            return c.inputStream.use { s ->
                val out = ByteArrayOutputStream()
                val part = ByteArray(8192)
                while (out.size() <= MOST) {
                    val n = s.read(part)
                    if (n < 0) break
                    out.write(part, 0, n)
                }
                String(out.toByteArray())
            }
        } finally {
            c.disconnect()
        }
    }
}
