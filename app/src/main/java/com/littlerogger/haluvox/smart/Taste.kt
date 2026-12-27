package com.littlerogger.haluvox.smart

import kotlin.math.pow
import org.json.JSONObject

/**
 * Os filmes e câmeras que a pessoa mais leva até o fim: conta o que ela salva, e não o que só experimenta. O peso de cada um
 * cai devagar, para o gosto de agora valer mais que o do ano passado. Fica só neste aparelho.
 */
class Taste(val weights: Map<String, Float> = emptyMap(), private val last: String? = null) {
    private val total = weights.values.sum()

    /** De 0 a 1: quanto do que ela salva é [id]. Com poucas fotos ainda não se tira conclusão. */
    fun share(id: String): Float = (weights[id] ?: 0f) / (total + DOUBT)

    /** Do mais usado para o menos. */
    val ranking: List<String> get() = weights.entries.sortedByDescending { it.value }.map { it.key }

    /** Mais um [id] salvo. Vinte fotos seguidas da mesma festa contam como uma escolha, não como vinte. */
    fun after(id: String): Taste {
        val step = if (id == last) REPEAT else 1f
        val kept = weights.mapValues { it.value * FADE.pow(step) }.filterValues { it > 0.05f }
        return Taste(kept + (id to (kept[id] ?: 0f) + step), id)
    }

    fun toJson(): JSONObject = JSONObject().put("last", last).put("weights", JSONObject().apply { weights.forEach { (k, v) -> put(k, v.toDouble()) } })

    companion object {
        private const val DOUBT = 6f
        private const val REPEAT = 0.2f
        private const val FADE = 0.97f

        fun fromJson(o: JSONObject): Taste {
            val w = o.optJSONObject("weights") ?: return Taste()
            return Taste(w.keys().asSequence().associateWith { w.optDouble(it, 0.0).toFloat() }.filterValues { it > 0f && it < 1e4f }, o.optString("last").ifEmpty { null })
        }
    }
}
