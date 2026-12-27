package com.littlerogger.haluvox

import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Mood
import com.littlerogger.haluvox.model.Scene
import com.littlerogger.haluvox.smart.PhotoStats
import com.littlerogger.haluvox.smart.Recommender
import com.littlerogger.haluvox.smart.Taste
import com.littlerogger.haluvox.smart.Wish
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** O gosto da pessoa puxa as sugestões, sem tomar conta delas. */
class TasteTest {
    private val catalog = FilmCatalog.parse(File("src/main/assets/films.json").readText())
    private val recommender = Recommender(catalog)
    private val photo = PhotoStats.of(IntArray(1000) { val v = 20 + it % 216; (0xFF shl 24) or (v shl 16) or (v shl 8) or v })

    private fun taste(vararg ids: String) = ids.fold(Taste()) { t, id -> t.after(id) }
    /** Quem revela sempre com os mesmos três. */
    private val regular = taste(*Array(30) { listOf("fujifilm_sensia_100", "agfa_vista_200", "camera_street_bw")[it % 3] })
    private fun places(taste: Taste, scenes: Map<Scene, Float> = emptyMap(), wish: Wish = Wish()) =
        recommender.suggest(photo, scenes, wish, limit = 40, taste = taste).map { it.id }

    @Test fun `os filmes de sempre sobem`() {
        val before = places(Taste()); val after = places(regular)
        for (id in regular.weights.keys) {
            val was = before.indexOf(id).let { if (it < 0) 99 else it }
            assertTrue("$id: $was -> ${after.indexOf(id)}", after.indexOf(id) in 0 until 10 && after.indexOf(id) < was)
        }
    }

    @Test fun `a cena continua mandando`() {
        val top = places(regular, mapOf(Scene.PORTRAIT to 1.2f)).take(5)
        assertTrue(top.toString(), "kodak_portra_400" in top)
        val snow = places(regular, mapOf(Scene.SNOW to 1.2f)).take(4)
        assertTrue(snow.toString(), snow.count { it in Recommender.CURATED.getValue(Scene.SNOW) } >= 2)
    }

    @Test fun `quem pede um clima recebe o clima`() {
        val mono = recommender.suggest(photo, emptyMap(), Wish(setOf(Mood.MONO)), taste = regular).mapNotNull { catalog.byId(it.id) }
        assertTrue(mono.isNotEmpty() && mono.all { it.mono })
    }

    @Test fun `uma foto so nao vira a lista de cabeca para baixo`() {
        val before = places(Taste()).take(6); val after = places(taste("criativos_horror_blue")).take(6)
        assertTrue("$before -> $after", before.count { it in after } >= 5)
    }

    @Test fun `uma leva de fotos iguais conta como uma escolha`() {
        val party = taste(*Array(20) { "fujifilm_superia_800" })
        val varied = taste(*Array(20) { if (it % 2 == 0) "fujifilm_superia_800" else "fujifilm_sensia_100" })
        assertTrue(party.weights.getValue("fujifilm_superia_800") < 5f)
        assertTrue(varied.weights.getValue("fujifilm_superia_800") > party.weights.getValue("fujifilm_superia_800"))
    }

    @Test fun `o gosto antigo da lugar ao novo e o total nao cresce sem fim`() {
        var t = regular
        repeat(150) { t = t.after(if (it % 2 == 0) "ilford_hp5" else "kodak_ektar_100") }
        assertEquals(setOf("ilford_hp5", "kodak_ektar_100"), t.ranking.take(2).toSet())
        assertTrue(t.share("fujifilm_sensia_100") < 0.02f)
        assertTrue(t.weights.values.sum() < 40f)
    }

    @Test fun `guarda e le de volta, e um arquivo estranho nao atrapalha`() {
        val back = Taste.fromJson(JSONObject(regular.toJson().toString()))
        assertEquals(regular.weights, back.weights)
        assertEquals("a repetição também é lembrada", regular.after("camera_street_bw").weights, back.after("camera_street_bw").weights)
        assertTrue(Taste.fromJson(JSONObject("{}")).weights.isEmpty())
        assertTrue(Taste.fromJson(JSONObject("""{"weights":{"a":-3,"b":"x","c":1e30}}""")).weights.isEmpty())
    }
}
