package com.littlerogger.lensphoto.model

import org.json.JSONArray

/** Características medidas no próprio LUT (ver tools/build_luts.py). */
data class LutStats(val warmth: Float, val contrast: Float, val saturation: Float, val fade: Float, val brightness: Float)

data class Variant(val label: String, val lut: String, val stats: LutStats)

data class Film(
    val id: String,
    val brand: String,
    val name: String,
    val mono: Boolean,
    val source: String,
    val variants: List<Variant>,
) {
    /** Revelação normal, sem puxar o filme. */
    val normal: Variant get() = variants.firstOrNull { it.label == "Normal" } ?: variants[variants.size / 2]

    val fullName: String get() = if (brand in MAKERS) "$brand $name" else name

    /** Sem a marca quando o nome já basta: "Portra 400", mas "Polaroid 669". */
    val shortName: String get() = if (name.first().isLetter() && name.takeWhile { it.isLetter() }.length >= 3) name else fullName

    /** Os LUTs de cópia de cinema esperam negativo plano; a 100% ficam duros demais numa foto comum. */
    val defaultStrength: Float get() = if (brand == CINEMA) 0.6f else 1f

    companion object {
        const val CINEMA = "Cinema"
        const val CUSTOM = "Meus"
        val MAKERS = listOf("Kodak", "Fujifilm", "Polaroid", "Ilford", "Agfa", "Rollei", "Lomography")
        val BRAND_ORDER = MAKERS + listOf(CINEMA, "Vintage", "Criativos", "PictureFX")
    }
}

class FilmCatalog(val films: List<Film>) {
    private val byLut = films.flatMap { f -> f.variants.map { it.lut to f } }.toMap()
    private val byId = films.associateBy { it.id }
    val brands: List<String> =
        films.map { it.brand }.distinct().sortedBy { Film.BRAND_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }

    fun ofLut(lut: String?): Film? = lut?.let { byLut[it] }
    fun byId(id: String): Film? = byId[id]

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
                )
            })
        }
    }
}
