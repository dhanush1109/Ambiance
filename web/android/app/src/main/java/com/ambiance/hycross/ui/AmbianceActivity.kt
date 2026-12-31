package com.ambiance.hycross.ui

import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.ambiance.hycross.AppPermissions
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.ui.parts.LocalTouch
import com.ambiance.hycross.ui.parts.Touch
import com.ambiance.hycross.ui.stage.Stage
import com.ambiance.hycross.ui.theme.LocalStill
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Type

/** What the icon opens. Everything on it is drawn by [Stage]; the lights are [Cabin]'s. */
class AmbianceActivity : ComponentActivity() {
    // Android's questions for everything Ambiance may need, together, the first time it opens
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { Cabin.core.tryAgain() }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        Cabin.begin(this)
        setContent {
            val s by Cabin.state.collectAsState()
            val type = remember { Type(assets) }
            val touch = remember { Touch(this) }
            touch.on = s.settings.haptics
            val calm = remember { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            LaunchedEffect(s.settings.keepAwake) {
                if (s.settings.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            CompositionLocalProvider(LocalType provides type, LocalTouch provides touch, LocalStill provides (calm || s.settings.reduceMotion)) { Stage() }
        }
        if (savedInstanceState == null) AppPermissions.toAsk(this).takeIf { it.isNotEmpty() }?.let(ask::launch)
    }

    override fun onStart() {
        super.onStart()
        Cabin.inFront(true)
    }

    override fun onStop() {
        Cabin.inFront(false)
        super.onStop()
    }
}
