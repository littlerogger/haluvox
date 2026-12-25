package com.littlerogger.haluvox.data

import android.content.Intent
import com.littlerogger.haluvox.Haluvox
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Na Play Store quem atualiza é a loja: aqui não há nada para fazer. */
class Updates(@Suppress("UNUSED_PARAMETER") app: Haluvox) {
    val supported get() = false
    val canBeAutomatic get() = false
    val state: StateFlow<UpdateState> = MutableStateFlow(UpdateState())

    fun opened() = Unit
    fun check() = Unit
    fun install() = Unit
    fun stop() = Unit
    fun allowed() = true
    fun permission() = Intent()
    fun automatic(@Suppress("UNUSED_PARAMETER") on: Boolean) = Unit
}
