package com.ambiance.hycross.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.ambiance.hycross.cabin.CabinCore
import com.ambiance.hycross.cabin.CabinState
import com.ambiance.hycross.cabin.LooksFile
import com.ambiance.hycross.cabin.SavedLook
import com.ambiance.hycross.ui.parts.BigButton
import com.ambiance.hycross.ui.parts.LocalSay
import com.ambiance.hycross.ui.parts.SheetBody
import com.ambiance.hycross.ui.stage.Catalogue
import com.ambiance.hycross.ui.theme.Ink
import com.ambiance.hycross.ui.theme.LocalType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** What the file at [uri] brings; null when it is not one of Ambiance's. Not on the main thread. */
fun looksFrom(ctx: Context, uri: Uri, catalogue: Catalogue): List<SavedLook>? = try {
    val bytes = ctx.contentResolver.openInputStream(uri)?.use { s ->
        // no more than such a file can have, whatever it says of itself
        val all = ByteArray(LooksFile.MOST_BYTES + 1)
        var n = 0
        while (n < all.size) { val got = s.read(all, n, all.size - n); if (got < 0) break; n += got }
        if (n > LooksFile.MOST_BYTES) null else all.copyOf(n)
    }
    bytes?.let { LooksFile.read(String(it, Charsets.UTF_8)) { e -> if (e.listens) com.ambiance.hycross.cabin.Effect.LISTEN else catalogue.moving(e)?.effect } }
} catch (_: IOException) { null } catch (_: SecurityException) { null }

/** In words, after such a file was taken in. */
fun added(new: Int, had: Int): String = when {
    new == 0 && had > 0 -> "You have all of them already"
    new == 0 -> "There are no moods in it"
    new == 1 -> "One new mood, among yours"
    else -> "$new new moods, among yours"
}

/** The same moods on two phones: this one sends a file, the other takes it in. */
@Composable
fun ColumnScope.SendLooksBody(s: CabinState, core: CabinCore, catalogue: Catalogue, close: () -> Unit) {
    val ctx = LocalContext.current
    val say = LocalSay.current
    val type = LocalType.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val looks = withContext(Dispatchers.IO) { looksFrom(ctx, uri, catalogue) }
            if (looks == null) say("This is no file with moods from Ambiance")
            else {
                say(added(core.addLooks(looks), looks.size))
                close()
            }
        }
    }
    SheetBody {
        BasicText(
            "Send your moods as a file, by WhatsApp for example. On the other phone, save the file, open this page there, and tap “Add from a file”. What is there already stays.",
            Modifier.fillMaxWidth(), style = type.body.copy(color = Ink.Mid),
        )
        BigButton(if (s.looks.isEmpty()) "You have no moods of your own yet" else if (s.looks.size == 1) "Send my mood" else "Send my ${s.looks.size} moods", Modifier.fillMaxWidth(), s.looks.isNotEmpty()) {
            scope.launch {
                try {
                    val go = withContext(Dispatchers.IO) {
                        val dir = File(ctx.cacheDir, "report")
                        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("no folder")
                        val out = File(dir, LooksFile.NAME)
                        out.writeText(LooksFile.write(s.looks))
                        Intent(Intent.ACTION_SEND).setType("application/json")
                            .putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", out)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    open(ctx, Intent.createChooser(go, "Send my moods")) { say("No app on this phone takes it") }
                } catch (_: IOException) {
                    say("There is not enough space on the phone for this")
                }
            }
        }
        BigButton("Add from a file", Modifier.fillMaxWidth(), quiet = true) {
            // what a phone calls such a file depends on the app that saved it
            try { pick.launch(arrayOf("application/json", "application/octet-stream", "text/*")) } catch (_: android.content.ActivityNotFoundException) { say("No app on this phone can choose a file") }
        }
    }
}
