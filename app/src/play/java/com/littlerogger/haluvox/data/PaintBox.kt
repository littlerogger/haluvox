package com.littlerogger.haluvox.data

import com.littlerogger.haluvox.Haluvox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** A versão da Play Store não usa a internet: o colorir só entra quando a própria loja puder entregá-lo. */
class PaintBox(@Suppress("UNUSED_PARAMETER") app: Haluvox) {
    val supported get() = false
    val megabytes get() = 0
    val metered get() = false
    val state: StateFlow<PaintBoxState> = MutableStateFlow(PaintBoxState())

    fun fetch() = Unit
    fun stop() = Unit
    fun remove() = Unit
}
