package com.ambiance.hycross.voice

import com.ambiance.hycross.cabin.Effect
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.Part
import com.ambiance.hycross.cabin.Scene

/** Lights that remember what they are told, and nothing more. */
internal class FakeHands : LightHands {
    var scene = Scene(power = true, front = Light("#112233", 6), feet = Light("#445566", 5))
    /** What was asked of them, in order. */
    val told = ArrayList<String>()
    private val earlier = ArrayList<Scene>()
    override var musicLeads = false
    override var musicLevel = 9
    /** Whatever is asked next fails with this. */
    var fails: Exception? = null

    private fun hear(what: String, change: (Scene) -> Scene = { it }) {
        fails?.let { throw it }
        told += what
        val next = change(scene)
        if (next != scene) earlier += scene
        scene = next
    }

    override fun now() = scene
    override fun power(on: Boolean) = hear(if (on) "on" else "off") { it.copy(power = on) }
    override fun colour(part: Part, hex: String) = hear("$part $hex") { it.with(part) { l -> l.copy(hex = hex) }.copy(power = true, effect = null, moodId = null) }
    override fun level(part: Part, level: Int) = hear("$part $level") { it.with(part) { l -> l.copy(level = level) } }
    override fun mood(id: String, part: Part) = hear("mood $id $part") { it.with(part) { l -> l.copy(hex = "#00000a") }.copy(power = true, effect = null, moodId = id) }
    override fun saved(id: String) = hear("saved $id")
    override fun take(scene: Scene) = hear("take ${scene.front.hex} ${scene.feet.hex}") { scene }
    override fun effect(effect: Effect) = hear("effect ${effect.id}") { it.copy(power = true, effect = effect, moodId = null) }
    override fun speed(speed: Int) = hear("speed $speed") { it.copy(speed = speed) }
    override fun still() = hear("still") { it.copy(effect = null) }

    override fun goBack(): Boolean {
        val before = earlier.removeLastOrNull() ?: return false
        told += "back"
        scene = before
        return true
    }

    override fun music(on: Boolean) {
        hear(if (on) "music" else "no music")
        musicLeads = on
    }

    override fun drift(on: Boolean) = hear(if (on) "drift" else "no drift")
    override fun afterglow() = hear("afterglow")
    override fun design(id: String) = hear("design $id")
    override fun theme(id: String) = hear("theme $id")
}
