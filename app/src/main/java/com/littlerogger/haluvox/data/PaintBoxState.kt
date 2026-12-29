package com.littlerogger.haluvox.data

/** A IA de colorir, que se baixa à parte: [ready] quando já está no celular; [progress] (0 a 1) enquanto baixa. */
data class PaintBoxState(val ready: Boolean = false, val progress: Float? = null)
