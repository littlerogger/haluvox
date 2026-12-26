package com.littlerogger.haluvox.data

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.Words
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.LutStats
import com.littlerogger.haluvox.model.Scene
import com.littlerogger.haluvox.model.objects
import com.littlerogger.haluvox.smart.Recommender
import com.littlerogger.haluvox.tr
import org.json.JSONObject
import kotlin.math.sqrt

/** Página de um filme: história, quando usar e o temperamento medido no próprio filtro. */
class FilmPage(val kind: String?, val years: String?, val story: String, val use: String?, val traits: List<Trait>, val scenes: List<Scene>)

/** [value] vai de -1 a 1 em relação à média do catálogo. */
class Trait(val low: String, val high: String, val value: Float)

class Guide private constructor(private val pages: Map<String, Entry>, private val brands: Map<String, String>, catalog: FilmCatalog) {
    private class Entry(val kind: String, val years: String, val story: String, val use: String)

    private val measures = listOf<Triple<Int, Int, (LutStats) -> Float>>(
        Triple(R.string.trait_cold, R.string.trait_warm) { it.warmth }, Triple(R.string.trait_soft, R.string.trait_contrast) { it.contrast },
        Triple(R.string.trait_muted, R.string.trait_saturated) { it.saturation }, Triple(R.string.trait_clean, R.string.trait_faded) { it.fade },
        Triple(R.string.trait_dark, R.string.trait_bright) { it.brightness },
    )
    private val spread = measures.map { (_, _, f) ->
        val all = catalog.films.map { f(it.normal.stats) }
        val mean = all.average().toFloat()
        mean to sqrt(all.map { (it - mean) * (it - mean) }.average()).toFloat().coerceAtLeast(1e-3f)
    }

    fun page(film: Film): FilmPage {
        val e = pages[film.id]
        // Filtros importados não têm medidas próprias.
        val traits = if (film.brand == Film.CUSTOM) emptyList() else measures.mapIndexed { i, (low, high, f) ->
            Trait(tr(low), tr(high), ((f(film.normal.stats) - spread[i].first) / spread[i].second / 2).coerceIn(-1f, 1f))
        }.filterIndexed { i, _ -> !film.mono || i != 0 && i != 2 }
        return FilmPage(e?.kind, e?.years, e?.story ?: brands[film.brand].orEmpty(), e?.use, traits, Recommender.CURATED.filterValues { film.id in it }.keys.toList())
    }

    companion object {
        fun load(catalog: FilmCatalog): Guide {
            val o = JSONObject(Words.read(R.raw.guide))
            val pages = o.getJSONArray("pages").objects { p ->
                val match = p.getJSONArray("match")
                val e = Entry(p.getString("kind"), p.getString("years"), p.getString("story"), p.getString("use"))
                List(match.length()) { match.getString(it) to e }
            }.flatten().toMap()
            val brands = o.getJSONObject("brands").let { b -> b.keys().asSequence().associateWith(b::getString) }
            return Guide(pages, brands, catalog)
        }
    }
}
