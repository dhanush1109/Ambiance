package com.ambiance.hycross

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ambiance.hycross.cabin.Cabin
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
        watching = scope.launch { Cabin.state.collect { show(it.scene.power || it.music) } }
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

    private fun show(on: Boolean) {
        val t = qsTile ?: return
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.icon = Icon.createWithResource(this, R.drawable.ic_tile_cabin)
        t.label = getString(R.string.tile_lights)
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = getString(if (on) R.string.tile_on else R.string.tile_off)
        t.updateTile()
    }
}
