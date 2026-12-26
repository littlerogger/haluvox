package com.littlerogger.haluvox.model

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import org.json.JSONArray

/** Características medidas no próprio LUT (ver tools/build_luts.py). */
data class LutStats(val warmth: Float, val contrast: Float, val saturation: Float, val fade: Float, val brightness: Float)

/** [label] vem do catálogo e identifica a revelação: "Normal", "+1", "Suave". */
data class Variant(val label: String, val lut: String, val stats: LutStats) {
    val title get() = when (label) { "Suave" -> tr(R.string.variant_soft); "Rico" -> tr(R.string.variant_rich); else -> label }
}

data class Film(
    val id: String,
    val brand: String,
    val name: String,
    val mono: Boolean,
    val source: String,
    val variants: List<Variant>,
    /** Grão, halação e brilho próprios da película (ver tools/build_bodies.py); vazio nas receitas de cor. */
    val body: Map<Param, Float> = emptyMap(),
) {
    /** Revelação normal, sem puxar o filme. */
    val normal: Variant get() = variants.firstOrNull { it.label == "Normal" } ?: variants[variants.size / 2]

    val fullName: String get() = if (brand in MAKERS) "$brand $name" else name

    /** Sem a marca quando o nome já basta: "Portra 400", mas "Polaroid 669". */
    val shortName: String get() = if (name.first().isLetter() && name.takeWhile { it.isLetter() }.length >= 3) name else fullName

    /** Os LUTs de cópia de cinema esperam negativo plano; a 100% ficam duros demais numa foto comum. */
    val defaultStrength: Float get() = if (brand == CINEMA) 0.6f else 1f

    /** Corpo do filme na revelação [variant]: puxar engrossa o grão, rebaixar afina. */
    fun body(variant: Variant = normal): Map<Param, Float> {
        val push = PUSH.find(variant.label)?.let { it.groupValues[2].toInt() * if (it.groupValues[1] == "+") 1 else -1 } ?: 0
        if (push == 0) return body
        return body.mapValues { (p, v) ->
            when (p) {
                Param.GRAIN -> v * (1 + (if (push > 0) 0.2f else 0.11f) * push)
                Param.GRAIN_SIZE -> v + 0.03f * push
                else -> v
            }.coerceIn(0f, 1f)
        }
    }

    /** O filme sozinho, como sai da câmera. */
    fun look(variant: Variant = normal) = body(variant).entries.fold(Look(lut = variant.lut, strength = defaultStrength)) { l, (p, v) -> l.with(p, v) }

    companion object {
        /** O que vem com o filme e troca junto com ele. */
        val BODY = listOf(Param.GRAIN, Param.GRAIN_SIZE, Param.HALATION, Param.BLOOM)
        private val PUSH = Regex("^([+−])(\\d)")
        // Marcas como estão no catálogo; o nome mostrado vem de Groups.label.
        /** Receitas de cor sem um filme por trás. */
        const val LAB = "Laboratório"
        const val CINEMA = "Cinema"
        const val CUSTOM = "Meus"
        val MAKERS = listOf("Kodak", "Fujifilm", "Polaroid", "Ilford", "Agfa", "Rollei", "Lomography")
        val BRAND_ORDER = MAKERS + listOf(CINEMA, LAB)
    }
}

class FilmCatalog(val films: List<Film>) {
    private val byLut = films.flatMap { f -> f.variants.map { it.lut to f } }.toMap()
    private val byId = films.associateBy { it.id }
    val brands: List<String> =
        films.map { it.brand }.distinct().sortedBy { Film.BRAND_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }

    fun ofLut(lut: String?): Film? = lut?.let { byLut[it] }
    fun byId(id: String): Film? = byId[id]

    /** Corpo do filme que está em [look]; vazio sem filme ou com um que não tem corpo. */
    fun body(look: Look): Map<Param, Float> = ofLut(look.lut)?.let { f -> f.body(f.variants.first { it.lut == look.lut }) }.orEmpty()

    companion object {
        fun parse(json: String): FilmCatalog {
            val array = JSONArray(json)
            return FilmCatalog(List(array.length()) { i ->
                val o = array.getJSONObject(i)
                val variants = o.getJSONArray("variants")
                Film(
                    id = o.getString("id"), brand = o.getString("brand"), name = o.getString("name"),
                    mono = o.getBoolean("bw"), source = o.getString("source"),
                    variants = List(variants.length()) { j ->
                        val v = variants.getJSONObject(j)
                        val s = v.getJSONArray("stats")
                        fun stat(k: Int) = s.getDouble(k).toFloat()
                        Variant(v.getString("label"), v.getString("lut"), LutStats(stat(0), stat(1), stat(2), stat(3), stat(4)))
                    },
                    body = o.optJSONArray("body")?.let { b -> Film.BODY.mapIndexed { j, p -> p to b.getDouble(j).toFloat() }.toMap() }.orEmpty(),
                )
            })
        }
    }
}
