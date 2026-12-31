package com.ambiance.hycross.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.ambiance.hycross.AppPermissions
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.sound.CarSound
import com.ambiance.hycross.ui.light.CabinPicture
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.Touch
import com.ambiance.hycross.ui.settings.open
import com.ambiance.hycross.ui.stage.Stage
import com.ambiance.hycross.ui.stage.appPage
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Motion
import com.ambiance.hycross.ui.theme.Type
import com.ambiance.hycross.ui.voice.Speaking
import com.ambiance.hycross.voice.Buzz
import kotlinx.coroutines.launch

/** What the icon opens. Everything on it is drawn by [Stage]; the lights are [Cabin]'s. */
class AmbianceActivity : ComponentActivity() {
    // Android's questions for everything Ambiance may need, together, the first time it opens
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        Cabin.core.tryAgain()
        // refused for good, Android no longer asks: only its own page is left
        if (again && got.values.any { !it } && got.keys.none(::shouldShowRequestPermissionRationale)) open(this, appPage(this)) {}
        again = false
    }
    private var again = false
    private var heard: (() -> Unit)? = null
    private val askMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        // refused for good: only Ambiance's own page in the phone's settings is left
        if (!ok && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) say(getString(com.ambiance.hycross.R.string.microphone_refused))
        heard?.invoke()
        heard = null
    }
    private var resumed by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Cabin.begin(this)
        lifecycleScope.launch { CabinPicture.load(this@AmbianceActivity) }
        waitForTheCar()
        setContent {
            val s by Cabin.state.collectAsState()
            val type = remember { Type(assets) }
            val touch = remember { Touch(this) }
            touch.on = s.settings.haptics
            Speaking.buzz = { if (it == Buzz.TAP) touch.click() else touch.thud() }
            val calm = remember { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            LaunchedEffect(s.settings.keepAwake) {
                if (s.settings.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val still = calm || s.settings.reduceMotion
            Motion.still = still
            CompositionLocalProvider(LocalType provides type, LocalTouch provides touch, LocalStill provides still) { Stage(resumed, ::allow, ::microphone) }
        }
        if (savedInstanceState != null) return
        AppPermissions.toAsk(this).takeIf { it.isNotEmpty() }?.let(ask::launch)
        obey(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        obey(intent)
    }

    /** What a long press on the icon asks for (res/xml/shortcuts.xml). Once: not again when the screen is made anew. */
    private fun obey(intent: Intent) {
        val what = intent.getStringExtra(DO) ?: return
        intent.removeExtra(DO)
        when (what) {
            "speak" -> window.decorView.postDelayed({ if (!isFinishing) Speaking.of(this).talk() }, OPENING_MS)
            "lights" -> Cabin.state.value.let { Cabin.core.power(!(it.scene.power || it.music)) }
        }
    }

    /**
     * The first thing seen is the car, not an empty screen: Android keeps its own opening picture until this one draws,
     * and it draws once the car's picture is there and the bars know where they stand. That is a fraction of a second.
     */
    private fun waitForTheCar() {
        val all = findViewById<View>(android.R.id.content)
        val began = SystemClock.uptimeMillis()
        all.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (CabinPicture.now == null && SystemClock.uptimeMillis() - began < PATIENCE_MS) return false
                all.viewTreeObserver.removeOnPreDrawListener(this)
                return true
            }
        })
    }

    /** The lights are reached through "Nearby devices"; on older phones through the location. */
    private fun allow() {
        again = true
        ask.launch(
            if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION),
        )
    }

    private fun microphone(then: () -> Unit) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) return then()
        heard = then
        askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun say(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    override fun onResume() {
        super.onResume()
        CarSound.start(this) // the access it needs may just have been given in Android's settings
        resumed++
    }

    override fun onStart() {
        super.onStart()
        Cabin.inFront(true)
        Speaking.of(this)
        Speaking.ears.ask = ::microphone
    }

    override fun onStop() {
        Speaking.of(this).left()
        Speaking.ears.ask = null
        Cabin.inFront(false)
        super.onStop()
    }

    private companion object {
        const val DO = "do"
        /** The car's light has come up by then. */
        const val OPENING_MS = 900L
        const val PATIENCE_MS = 1_500L
    }
}
