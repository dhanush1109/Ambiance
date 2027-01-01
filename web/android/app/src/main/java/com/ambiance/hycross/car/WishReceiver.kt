package com.ambiance.hycross.car

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.ambiance.hycross.MusicSyncBridge
import com.ambiance.hycross.PageStore
import com.ambiance.hycross.cabin.Cabin
import com.ambiance.hycross.cabin.SceneJson
import com.ambiance.hycross.lights.LightsLink
import com.ambiance.hycross.smart.Look
import com.ambiance.hycross.voice.Wish
import org.json.JSONException
import org.json.JSONObject

/**
 * A wish from the steering wheel's voice button: "Play blue on Car Lights" goes from Google to the
 * Car Lights app (carvoice), and from there to here. Only an app signed with the same key may send one
 * (AndroidManifest). It works with Ambiance closed; an open page, on the phone or the car's screen,
 * hears of the new look as it does of one chosen on the other screen (chosenLook.js).
 */
class WishReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val said = intent.getStringExtra("text").orEmpty()
        Cabin.begin(ctx)
        // "Dimmer" begins with what the cabin has, which may be the light of the hour and not what was chosen
        val lit = Cabin.core.lit()
        val there = Look.chosen(ctx)?.let { JSONObject(SceneJson.write(Cabin.core.state.value.scene, 0)) }
        val does = try {
            Wish.of(words(ctx), saved(ctx)).read(said, there, intArrayOf(lit.front, lit.feet))
        } catch (e: JSONException) {
            Log.w(TAG, "the words could not be read", e)
            null
        }
        if (does == null) {
            Log.i(TAG, "not understood: \"$said\"")
            return
        }
        LightsLink.blocked(ctx)?.let { Log.i(TAG, it) }
        if (does.music) {
            Log.i(TAG, "\"$said\": Music Sync")
            if (!MusicSyncBridge.isOn(ctx)) MusicSyncBridge.start(ctx, MusicSyncBridge.BY_CAR)
            return
        }
        val o = does.look!!.put("speed", SavedLooks.speed(ctx)).put("at", System.currentTimeMillis())
        val look = Look.of(o) ?: return
        Log.i(TAG, "\"$said\": ${if (look.power) "${look.front} ${look.frontLevel}, ${look.rear} ${look.rearLevel}" else "off"}")
        // choosing by voice is choosing by hand: Music Sync lets go, as it does for a touch
        if (MusicSyncBridge.isOn(ctx)) MusicSyncBridge.stop(ctx, MusicSyncBridge.BY_CAR)
        CarPrefs.setPower(ctx, look.power)
        PageStore.of(ctx).edit().putString(Look.CHOSEN, o.toString()).apply()
        for (frame in look.whole(ctx, does.most[0], does.most[1])) LightsLink.send(ctx, LightsLink.Who.CAR, frame)
    }

    private fun words(ctx: Context) = JSONObject(ctx.assets.open("wishes.json").bufferedReader().use { it.readText() })

    private fun saved(ctx: Context) = PageStore.of(ctx).getString("ambiance.favorites", null)?.let { JSONObject(it).optJSONObject("state")?.optJSONArray("items") }

    private companion object { const val TAG = "AmbianceWish" }
}
