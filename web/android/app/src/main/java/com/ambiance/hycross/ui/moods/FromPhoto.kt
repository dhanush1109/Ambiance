package com.ambiance.hycross.ui.moods

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.Levels
import com.ambiance.hycross.cabin.Light
import com.ambiance.hycross.cabin.PhotoLight
import com.ambiance.hycross.ui.home.Colours
import com.ambiance.hycross.ui.light.CabinPicture
import com.ambiance.hycross.ui.light.CabinView
import com.ambiance.hycross.ui.light.View
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import com.ambiance.hycross.ui.theme.Smooth
import java.io.IOException

private const val SIDE = 64

/** The two colours of the photo at [uri], or null when it cannot be read. Only looked at; nothing of it is kept. Not on the main thread. */
fun photoLight(ctx: Context, uri: Uri): Pair<String, String>? = try {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, size) }
    // as small as it may be: a photo of 200 megapixels does not fit into memory
    val how = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (minOf(size.outWidth, size.outHeight) / (inSampleSize * 2) >= SIDE) inSampleSize *= 2
    }
    ctx.contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, how) }?.let { photo ->
        val small = Bitmap.createScaledBitmap(photo, SIDE, SIDE, true)
        val px = IntArray(SIDE * SIDE)
        small.getPixels(px, 0, SIDE, 0, 0, SIDE, SIDE)
        PhotoLight.of(px)
    }
} catch (_: IOException) { null } catch (_: RuntimeException) { null } catch (_: OutOfMemoryError) { null }

/** What the photo makes of the cabin, seen before it is done. */
@Composable
fun ColumnScope.PhotoBody(colours: Pair<String, String>, levels: Levels, picture: CabinPicture?, core: CabinCore, close: () -> Unit) {
    val type = LocalType.current
    var turned by remember(colours) { mutableStateOf(false) }
    val (front, feet) = if (turned) colours.second to colours.first else colours
    SheetBody {
        CabinView(picture, Light(front, 7), Light(feet, 5), View.FRONT, Modifier.fillMaxWidth().aspectRatio(1.5f).clip(Smooth(24.dp)), glow = { 1.3f })
        val a = Colours.name(front)
        val b = Colours.name(feet)
        BasicText(if (a == b) a else "$a, with ${b.lowercase()} at the feet", Modifier.fillMaxWidth(), style = type.head.copy(textAlign = TextAlign.Center))
        BasicText(
            "The car’s lamps show clear colours: it is the mood of your photo, and no copy of it.",
            Modifier.fillMaxWidth(), style = type.note.copy(color = Ink.Mid, textAlign = TextAlign.Center),
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
            BigButton("Swap", Modifier.weight(1f), quiet = true) { turned = !turned }
            BigButton("Use this light", Modifier.weight(1.4f)) {
                core.look(Light(front, levels.front.takeIf { it > 0 } ?: 5), Light(feet, levels.feet.takeIf { it > 0 } ?: 3))
                close()
            }
        }
    }
}
