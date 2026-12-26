package com.littlerogger.haluvox.ui

import android.app.Activity
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.data.ThemeMode

/** Todas as cores do app. Nenhuma tela define cor própria. */
@Immutable
data class Palette(
    val canvas: Color,
    val surface: Color,
    val elevated: Color,
    val glass: Color,
    val hairline: Color,
    val strong: Color,
    val text: Color,
    val secondary: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val danger: Color,
    val dark: Boolean,
)

val DarkPalette = Palette(
    canvas = Color(0xFF0C0C0B), surface = Color(0xFF141412), elevated = Color(0xFF1D1C19), glass = Color(0xC7141412),
    hairline = Color(0xFF2A2825), strong = Color(0xFF3D3A35),
    text = Color(0xFFF2EFEA), secondary = Color(0xFF9A948A), muted = Color(0xFF635E56),
    accent = Color(0xFFE07A3A), accentSoft = Color(0x29E07A3A), danger = Color(0xFFC95248), dark = true,
)

/** Mesma lógica em papel claro; o âmbar escurece para continuar legível. */
val LightPalette = Palette(
    canvas = Color(0xFFE8E6E1), surface = Color(0xFFF5F3EF), elevated = Color(0xFFFFFFFF), glass = Color(0xD9F5F3EF),
    hairline = Color(0xFFD6D2CA), strong = Color(0xFFB4AEA3),
    text = Color(0xFF1B1A17), secondary = Color(0xFF5E5951), muted = Color(0xFF8D877C),
    accent = Color(0xFFBF5517), accentSoft = Color(0x24BF5517), danger = Color(0xFFB23A30), dark = false,
)

private val LocalPalette = staticCompositionLocalOf { DarkPalette }

object Tokens {
    val colors: Palette @Composable @ReadOnlyComposable get() = LocalPalette.current

    /** Cores que representam a própria cor da foto (canais, matizes, temperatura), iguais nos dois temas. */
    object Swatch {
        val red = Color(0xFFD0584C)
        val green = Color(0xFF6FA066)
        val blue = Color(0xFF5B87C4)
        val temperature = listOf(Color(0xFF5B87C4), Color(0xFFB9B4AA), Color(0xFFE0A04A))
        val tint = listOf(Color(0xFF6FA066), Color(0xFFB9B4AA), Color(0xFFB8609E))
        val light = listOf(Color(0xFF2A2825), Color(0xFFF2EFEA))
        fun hue(degrees: Float, saturation: Float = 0.55f) = Color.hsv((degrees % 360 + 360) % 360, saturation, 0.82f)
    }

    object Radius {
        val frame = RoundedCornerShape(6.dp)
        val control = RoundedCornerShape(10.dp)
        val button = RoundedCornerShape(12.dp)
        val sheet = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    }

    object Motion {
        /** Seca e amortecida, sem quique. */
        val easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
        const val QUICK = 160
        const val NORMAL = 220
        const val LONG = 320
        fun <T> quick() = tween<T>(QUICK, easing = easing)
        fun <T> normal() = tween<T>(NORMAL, easing = easing)
        fun <T> long() = tween<T>(LONG, easing = easing)
    }

    object Type {
        @OptIn(ExperimentalTextApi::class)
        private fun variable(id: Int, vararg weights: Int) = FontFamily(
            weights.map { Font(id, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) },
        )

        val sans = variable(R.font.inter, 400, 500, 600)
        val mono = variable(R.font.jetbrains_mono, 400, 500, 600)

        /** Gravação de barril de lente: usar sempre em caixa alta. */
        val micro = TextStyle(fontFamily = sans, fontWeight = FontWeight.Medium, fontSize = 10.5.sp, lineHeight = 14.sp, letterSpacing = 0.1.em)
        val button = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp, lineHeight = 16.sp, letterSpacing = 0.08.em)
        val body = TextStyle(fontFamily = sans, fontSize = 14.sp, lineHeight = 20.sp)
        val small = TextStyle(fontFamily = sans, fontSize = 12.5.sp, lineHeight = 17.sp)
        val title = TextStyle(fontFamily = sans, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 24.sp)

        /** Números, códigos de filme e dimensões: algarismos de largura fixa. */
        val code = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.02.em)
        val value = TextStyle(fontFamily = mono, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp)
    }
}

/** Paleta escura fixa, para telas em que a foto é julgada sobre preto (câmera e tela cheia). */
@Composable
fun DarkRoom(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalPalette provides DarkPalette, LocalContentColor provides DarkPalette.text, content = content)

private fun Palette.material() = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent, onPrimary = if (dark) canvas else elevated, secondary = secondary, background = canvas, onBackground = text,
    surface = surface, onSurface = text, onSurfaceVariant = secondary, surfaceVariant = elevated, surfaceContainer = surface,
    surfaceContainerLow = elevated, surfaceContainerHigh = elevated, surfaceContainerHighest = elevated,
    outline = strong, outlineVariant = hairline, error = danger, scrim = Color.Black,
)

@Composable
fun HaluvoxTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val palette = if (dark) DarkPalette else LightPalette
    val view = LocalView.current
    LaunchedEffect(dark) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(palette.material(), typography = Typography(bodyLarge = Tokens.Type.body, bodyMedium = Tokens.Type.body, labelLarge = Tokens.Type.button)) {
            Surface(color = palette.canvas, contentColor = palette.text, content = content)
        }
    }
}
