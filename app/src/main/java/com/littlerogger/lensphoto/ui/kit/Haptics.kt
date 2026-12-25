package com.littlerogger.lensphoto.ui.kit

import android.os.Build
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/** Toques táteis de instrumento. Em aparelhos sem motor háptico o sistema ignora em silêncio. */
class Haptics(private val view: View) {
    private var last = 0L

    /** Um passo da régua; em arrastes rápidos, no máximo um pulso a cada [EVERY] ms. */
    fun tick() {
        val now = SystemClock.uptimeMillis()
        if (now - last < EVERY) return
        last = now
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** Encaixe no valor padrão ou fim de curso. */
    fun detent() {
        last = SystemClock.uptimeMillis()
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun success() {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun hold() {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private companion object {
        const val EVERY = 32L
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}
