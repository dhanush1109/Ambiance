package com.ambiance.hycross

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.Link
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The cabin's lights among the phone's quick switches: on and off without opening Ambiance. */
class LightsTile : TileService() {
    private val scope = MainScope()
    private var watching: Job? = null

    override fun onStartListening() {
        Cabin.begin(this)
        watching = scope.launch { Cabin.state.collect(::show) }
    }

    override fun onStopListening() {
        watching?.cancel()
        watching = null
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        Cabin.begin(this)
        val s = Cabin.state.value
        Cabin.core.power(!(s.scene.power || s.music))
    }

    private fun show(s: CabinState) {
        val t = qsTile ?: return
        val on = s.scene.power || s.music
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile_cabin)
        t.label = getString(R.string.tile_lights)
        // what is in the way, if they cannot be reached: "On" over a dark cabin would be a riddle
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = getString(
            when (s.link) {
                Link.BLUETOOTH_OFF -> R.string.tile_no_bluetooth
                Link.NOT_ALLOWED -> R.string.tile_not_allowed
                Link.AWAY, Link.TAKEN -> R.string.tile_away
                else -> if (on) R.string.tile_on else R.string.tile_off
            },
        )
        t.updateTile()
    }
}
