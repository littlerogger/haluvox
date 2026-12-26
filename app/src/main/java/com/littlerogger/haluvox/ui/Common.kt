package com.littlerogger.haluvox.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.littlerogger.haluvox.Haluvox
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.data.Project
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.render.ThumbLab
import com.littlerogger.haluvox.tr
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import kotlin.math.roundToInt

internal val Context.core get() = applicationContext as Haluvox

/** Miniatura da cena de [lab] neste visual; mantém a anterior até a nova ficar pronta. */
@Composable
fun rememberThumb(lab: ThumbLab, look: Look): Bitmap? {
    val version by lab.version.collectAsStateWithLifecycle()
    val thumb by produceState<Bitmap?>(null, lab, look, version) { lab.get(look)?.let { value = it } }
    return thumb
}

internal fun openSettings(context: Context) = context.startActivity(
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
)

internal fun share(context: Context, uris: List<Uri>, mime: String = "image/*") {
    if (uris.isEmpty()) return
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(send, tr(R.string.share)))
}

internal fun openMovie(context: Context, uri: Uri) = try {
    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
} catch (_: android.content.ActivityNotFoundException) {
    context.core.say(tr(R.string.no_player))
}

internal fun displayName(context: Context, uri: Uri): String {
    val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    return (name ?: tr(R.string.imported_filter)).substringBeforeLast('.').replace('_', ' ').trim().take(40).ifEmpty { tr(R.string.imported_filter) }
}

internal fun searchable(s: String) = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+|[^a-z0-9]"), "")

/** Nome do visual de um negativo, no idioma do app. */
@Composable
internal fun Project.title(): String = LocalContext.current.core.library.shown(film)

private val LocalDate.monthName get() = month.getDisplayName(TextStyle.FULL, Words.locale).uppercase()

internal fun dateOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
internal fun LocalDate.short() = "%02d %s".format(dayOfMonth, monthName.take(3))
internal fun LocalDate.month() = "$monthName $year"

internal fun weight(bytes: Long) = when {
    bytes >= 1_000_000_000 -> "%.1f GB".format(Words.locale, bytes / 1e9)
    bytes >= 10_000_000 -> "%d MB".format(bytes / 1_000_000)
    bytes >= 1_000_000 -> "%.1f MB".format(Words.locale, bytes / 1e6)
    else -> "%d KB".format((bytes / 1000).coerceAtLeast(1))
}

/** Valor de controle como número de instrumento: +12, −30, 0. */
internal fun signed(v: Float): String = (v * 100).roundToInt().let { if (it > 0) "+$it" else if (it < 0) "−${-it}" else "0" }
internal fun percent(v: Float) = "${(v * 100).roundToInt()}%"
