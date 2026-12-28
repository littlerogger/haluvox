package com.littlerogger.haluvox.data

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.edit
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class ThemeMode(private val word: Int) {
    DARK(R.string.theme_dark), LIGHT(R.string.theme_light), SYSTEM(R.string.automatic);

    val label get() = tr(word)
}

enum class Format(val extension: String, val mime: String) {
    JPG("jpg", "image/jpeg"), PNG("png", "image/png"), WEBP("webp", "image/webp");

    val hasQuality get() = this != PNG

    @Suppress("DEPRECATION")
    fun codec(): Bitmap.CompressFormat = when (this) {
        JPG -> Bitmap.CompressFormat.JPEG
        PNG -> Bitmap.CompressFormat.PNG
        WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }
}

enum class Resolution(val label: String, val limit: Int) { ORIGINAL("Original", Int.MAX_VALUE), K2("2K", 2048), WEB("Web", 1280) }

/** [enlarge] é quantas vezes a IA aumenta a foto antes do filme; vale para uma foto só e não fica nas preferências. */
data class ExportOptions(val format: Format = Format.JPG, val quality: Int = 95, val resolution: Resolution = Resolution.ORIGINAL, val exif: Boolean = true, val enlarge: Int = 1)

data class SettingsState(
    val theme: ThemeMode = ThemeMode.DARK, val export: ExportOptions = ExportOptions(), val columns: Int = 3,
    val favorites: Set<String> = emptySet(),
    /** Abertura, trocas de filme e de câmera, passagem entre telas. */
    val motion: Boolean = true,
    /** O filme entra sem estragar a cor da pele. */
    val skin: Boolean = true,
    /** As sugestões acompanham o que a pessoa costuma salvar. */
    val taste: Boolean = true,
)

/** Preferências da pessoa e fotos favoritas; tudo fica no aparelho. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val current = MutableStateFlow(read())
    val state: StateFlow<SettingsState> = current

    private inline fun <reified E : Enum<E>> choice(key: String, default: E) = enumValues<E>().find { it.name == prefs.getString(key, null) } ?: default

    private fun read() = SettingsState(
        choice("theme", ThemeMode.DARK),
        ExportOptions(choice("format", Format.JPG), prefs.getInt("quality", 95).coerceIn(60, 100), choice("resolution", Resolution.ORIGINAL), prefs.getBoolean("exif", true)),
        prefs.getInt("columns", 3).coerceIn(3, 4), prefs.getStringSet("favorites", emptySet()).orEmpty().toSet(), prefs.getBoolean("motion", true),
        prefs.getBoolean("skin", true), prefs.getBoolean("taste", true),
    )

    /** Verdadeiro só na primeira vez: para dicas que não devem se repetir. */
    fun once(key: String): Boolean {
        if (prefs.getBoolean("hint_$key", false)) return false
        prefs.edit { putBoolean("hint_$key", true) }
        return true
    }

    fun update(change: (SettingsState) -> SettingsState) {
        current.update(change)
        val s = current.value
        prefs.edit {
            putString("theme", s.theme.name)
            putString("format", s.export.format.name)
            putInt("quality", s.export.quality)
            putString("resolution", s.export.resolution.name)
            putBoolean("exif", s.export.exif)
            putInt("columns", s.columns)
            putStringSet("favorites", s.favorites)
            putBoolean("motion", s.motion)
            putBoolean("skin", s.skin)
            putBoolean("taste", s.taste)
        }
    }
}
