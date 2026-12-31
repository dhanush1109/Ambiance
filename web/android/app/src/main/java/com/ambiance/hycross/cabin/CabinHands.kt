package com.ambiance.hycross.cabin

import android.content.Context
import android.content.Intent
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.afterglow.AfterglowActivity
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.voice.CannotDo
import com.ambiance.hycross.voice.LightHands
import org.json.JSONObject

/** What a spoken wish does to the car: the same calls a finger makes ([CabinCore]). */
class CabinHands(private val app: Context, private val core: CabinCore) : LightHands {
    private val state get() = core.state.value

    override fun now(): Scene = state.scene
    override fun lit(part: Part): Int = state.lit.of(part)
    override fun power(on: Boolean) = core.power(on)
    override fun colour(part: Part, hex: String) = core.colour(part, hex)
    override fun level(part: Part, level: Int) = core.level(part, level)

    override fun mood(id: String, part: Part) {
        Catalogue.of(app).mood(id)?.let { core.look(it.front, it.feet, it.id, part = part) }
    }

    override fun saved(id: String) {
        state.looks.firstOrNull { it.id == id }?.let(core::applyLook)
    }

    override fun take(scene: Scene) = core.take(scene)
    override fun effect(effect: Effect) = core.effect(effect)
    override fun speed(speed: Int) = core.speed(speed)
    override fun still() = core.still()
    override fun goBack(): Boolean = core.goBack()

    override val musicLeads: Boolean get() = state.music
    override var musicLevel: Int
        get() = state.settings.musicLevel
        set(v) = core.settings(state.settings.copy(musicLevel = v))

    override fun music(on: Boolean) {
        if (on && !MusicSyncBridge.hasAccess(app)) throw CannotDo("Let Ambiance see the song first: open Music")
        core.music(on)
    }

    override fun drift(on: Boolean) = core.drift(on)

    override fun afterglow() = app.startActivity(Intent(app, AfterglowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    // in the page's own places (web/src/state/afterglowDesignStore.js, afterglowThemeStore.js); an Afterglow on screen follows
    override fun design(id: String) = keep("ambiance.afterglowDesign", "design", id)
    override fun theme(id: String) = keep("ambiance.afterglowTheme", "theme", id)

    private fun keep(key: String, name: String, id: String) {
        PageStore.of(app).edit().putString(key, JSONObject().put("state", JSONObject().put(name, id)).put("version", 1).toString()).apply()
    }
}
