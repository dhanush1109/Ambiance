package com.ambiance.hycross.smart

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.ui.AmbianceActivity
import com.ambiance.hycross.voice.Ears
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The sign at the feet, asked for from inside the app. What the lights show is for tools/car-sim/smart.py to see. */
@RunWith(AndroidJUnit4::class)
class SignsTest {
    private val app: Context = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
    private fun main(what: () -> Unit) = InstrumentationRegistry.getInstrumentation().runOnMainSync(what)

    /** As it is while Ambiance is open: the instrumentation has started the app afresh. */
    @Before
    fun open() {
        app.startActivity(android.content.Intent(app, AmbianceActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        val end = System.currentTimeMillis() + 30_000
        while (!LightsLink.isReady() && System.currentTimeMillis() < end) Thread.sleep(100)
        assertTrue("the pretend lights are there", LightsLink.isReady())
        Thread.sleep(4_000) // whatever is said as a link opens, and once more after that
        main { assertTrue(Cabin.state.value.ready) }
    }

    private fun listen(ms: Long) {
        Signs.listening(app, Ears.PHONE, true)
        Thread.sleep(ms)
        Signs.listening(app, Ears.PHONE, false)
        Thread.sleep(2_000)
    }

    @Test fun listens() = listen(2_500)

    @Test fun listensLong() = listen(14_000)

    /** As if Android Auto were connected, for half a minute: the emulator makes the call. */
    @Test
    fun inTheCar() {
        lateinit var calls: Signs.Calls
        main { calls = Signs.Calls(app).also { it.watch(true) } }
        Thread.sleep(26_000)
        main { calls.watch(false) }
        Thread.sleep(1_500)
    }
}
