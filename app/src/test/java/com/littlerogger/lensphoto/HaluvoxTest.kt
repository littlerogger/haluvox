package com.littlerogger.lensphoto

import com.littlerogger.lensphoto.lut.Grading
import com.littlerogger.lensphoto.lut.Lut
import com.littlerogger.lensphoto.model.Backdrop
import com.littlerogger.lensphoto.model.BackdropMode
import com.littlerogger.lensphoto.model.Band
import com.littlerogger.lensphoto.model.Channel
import com.littlerogger.lensphoto.model.Curve
import com.littlerogger.lensphoto.model.EditState
import com.littlerogger.lensphoto.model.Film
import com.littlerogger.lensphoto.model.FilmCatalog
import com.littlerogger.lensphoto.model.Grade
import com.littlerogger.lensphoto.model.Hue
import com.littlerogger.lensphoto.model.Look
import com.littlerogger.lensphoto.model.Mark
import com.littlerogger.lensphoto.model.MarkKind
import com.littlerogger.lensphoto.model.Param
import com.littlerogger.lensphoto.model.Stroke
import com.littlerogger.lensphoto.smart.PersonFinder
import com.littlerogger.lensphoto.ui.kit.RulerTravel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Partes que nasceram na versão 3. */
class HaluvoxTest {
    private val assets = File("src/main/assets")
    private val catalog = FilmCatalog.parse(File(assets, "films.json").readText())

    // region Régua

    @Test fun `regua segura no zero e chega aos extremos`() {
        val t = RulerTravel(-100, 100, 0, emptyList())
        assertEquals(0f, t.toPosition(t.toFinger(0f)), 0f)
        assertEquals("a folga prende perto do zero", 0f, t.toPosition(t.toFinger(0f) + 2f), 0f)
        assertEquals(100f, t.toPosition(t.limit(9999f)), 1e-3f)
        assertEquals(-100f, t.toPosition(t.limit(-9999f)), 1e-3f)
    }

    @Test fun `dedo e regua se convertem nos dois sentidos`() {
        val t = RulerTravel(60, 100, 95, listOf(85))
        for (p in 60..100) assertEquals(p.toFloat(), t.toPosition(t.toFinger(p.toFloat())), 1e-3f)
        var last = 0f
        for (i in 0..200) { val p = t.toPosition(55f + i * 0.3f); assertTrue(p >= last); last = p }
    }

    @Test fun `inercia para em passo valido e encaixa perto do padrao`() {
        val t = RulerTravel(-100, 100, 0, emptyList())
        assertEquals(0, t.rest(1.7f))
        assertEquals(12, t.rest(12.4f))
        assertEquals(100, t.rest(400f))
    }

    // endregion

    // region Curvas e cores

    @Test fun `curva passa pelos pontos sem ondular`() {
        val c = Curve(listOf(0f, 0.1f, 0.5f, 0.9f, 1f))
        listOf(0f, 0.1f, 0.5f, 0.9f, 1f).forEachIndexed { i, y -> assertEquals(y, c.at(i / 4f), 1e-4f) }
        var last = -1f
        for (i in 0..400) { val y = c.at(i / 400f); assertTrue(y >= last - 1e-5f); last = y }
        for (i in 0..100) assertEquals(i / 100f, Curve().at(i / 100f), 1e-4f)
    }

    @Test fun `pesos das familias de cor somam um`() {
        val w = FloatArray(Hue.entries.size)
        for (h in 0..360) { Hue.weights(h.toFloat(), w); assertEquals("matiz $h", 1f, w.sum(), 1e-4f) }
        Hue.weights(Hue.GREEN.center, w)
        assertEquals(1f, w[Hue.GREEN.ordinal], 1e-4f)
    }

    private fun at(lut: Lut, r: Float, g: Float, b: Float) = FloatArray(3).also { lut.sample(r, g, b, it) }

    @Test fun `mexer nos verdes nao muda pele nem cinza`() {
        val lut = Grading.bake(Grade(bands = mapOf(Hue.GREEN to Band(saturation = -1f))), null, null, 0f, 1f)
        val green = at(lut, 0.2f, 0.7f, 0.2f)
        assertTrue("verde perde cor: ${green.toList()}", green.max() - green.min() < 0.12f)
        for (same in listOf(floatArrayOf(0.85f, 0.6f, 0.5f), floatArrayOf(0.5f, 0.5f, 0.5f))) {
            val out = at(lut, same[0], same[1], same[2])
            for (k in 0..2) assertEquals(same[k], out[k], 0.02f)
        }
    }

    @Test fun `mistura de filmes e a media ponderada dos dois`() {
        val black = Lut.build { _, _, _, o -> o.fill(0f) }
        val white = Lut.build { _, _, _, o -> o.fill(1f) }
        assertEquals(0.25f, at(Grading.bake(Grade(), black, white, 0.25f, 1f), 0.5f, 0.5f, 0.5f)[0], 0.01f)
        assertEquals("metade da intensidade fica no meio do caminho", 0.35f, at(Grading.bake(Grade(), black, white, 0.2f, 0.5f), 0.5f, 0.5f, 0.5f)[0], 0.01f)
    }

    @Test fun `curva do vermelho so mexe no vermelho`() {
        val lut = Grading.bake(Grade(mapOf(Channel.RED to Curve(listOf(0f, 0.4f, 0.7f, 0.9f, 1f)))), null, null, 0f, 1f)
        val out = at(lut, 0.5f, 0.5f, 0.5f)
        assertEquals(0.7f, out[0], 0.01f)
        assertEquals(0.5f, out[1], 0.01f)
        assertEquals(0.5f, out[2], 0.01f)
    }

    // endregion

    @Test fun `edicao completa sobrevive a ida e volta em texto`() {
        val state = EditState(
            Look(
                "a", 0.7f, mapOf(Param.VHS to 0.4f), lut2 = "b", mix = 0.3f,
                grade = Grade(mapOf(Channel.BLUE to Curve(listOf(0.1f, 0.25f, 0.5f, 0.75f, 0.9f))), mapOf(Hue.CYAN to Band(0.1f, -0.2f, 0.3f))),
                backdrop = Backdrop(BackdropMode.FILM, 0.8f, "c"),
            ),
            erased = listOf(Stroke(listOf(0.1f, 0.2f, 0.3f, 0.4f), 0.02f)),
            marks = listOf(Mark("m", MarkKind.LABEL, "Olá, “mundo”\nação", 0xFF112233.toInt(), 0.2f, 0.9f, 0.05f, -12f)),
        )
        assertEquals(state, EditState.fromJson(JSONObject(state.toJson().toString())))
    }

    @Test fun `edicao salva por versao antiga continua abrindo`() {
        val old = """{"look":{"lut":"kodak_x","strength":1,"values":{"GRAIN":0.5},"leak":2,"frame":"SLIDE","date":true},"geometry":{"turns":1},"style":{"strength":1}}"""
        val state = EditState.fromJson(JSONObject(old))
        assertEquals(0.5f, state.look[Param.GRAIN], 0f)
        assertTrue(state.look.grade.isFlat && state.look.lut2 == null && state.erased.isEmpty() && state.marks.isEmpty())
    }

    @Test fun `guia cobre todo filme de marca`() {
        val guide = JSONObject(File(assets, "guide.json").readText())
        val pages = guide.getJSONArray("pages")
        val ids = (0 until pages.length()).flatMap { i -> pages.getJSONObject(i).getJSONArray("match").let { m -> List(m.length()) { m.getString(it) } } }
        assertEquals("filme em duas páginas", ids.size, ids.toSet().size)
        assertEquals(emptyList<String>(), ids.filter { catalog.byId(it) == null })
        val brands = guide.getJSONObject("brands")
        assertEquals(emptyList<String>(), catalog.films.filter { it.id !in ids && !brands.has(it.brand) }.map { it.id })
        assertTrue(brands.has(Film.CUSTOM))
    }

    @Test fun `contorno da pessoa encosta na borda da foto`() {
        // Foto com borda nítida em x = 20 e máscara grosseira com a borda borrada em volta dela.
        val w = 40; val h = 30
        val photo = FloatArray(w * h) { if (it % w < 20) 0.9f else 0.1f }
        val mask = FloatArray(w * h) { ((24 - it % w) / 10f).coerceIn(0f, 1f) }
        val fine = PersonFinder.guided(photo, mask, w, h, 7, 0.0008f)
        val row = 15 * w
        assertTrue("${fine[row + 19]} e ${fine[row + 20]}", fine[row + 19] - fine[row + 20] > 0.35f)
        assertTrue(abs(fine[row + 2] - 1f) < 0.1f && fine[row + 37] < 0.1f)
    }
}
