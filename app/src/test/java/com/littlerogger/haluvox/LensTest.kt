package com.littlerogger.haluvox

import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Lens
import com.littlerogger.haluvox.render.Depth
import kotlin.math.abs
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** O desfoque por distância: a escala, o foco e o encaixe nas bordas da foto. */
class LensTest {
    @Test fun `a lente fica guardada na edicao`() {
        for (lens in listOf(Lens(), Lens(0.25f, 0.75f, 0.3f))) assertEquals(lens, EditState.fromJson(JSONObject(EditState(lens = lens).toJson().toString())).lens)
        assertNull(EditState.fromJson(EditState().toJson()).lens)
        assertFalse("um campo novo mudaria os arquivos antigos", EditState().toJson().has("lens"))
        assertFalse(EditState(lens = Lens()).isBlank)
    }

    @Test fun `um ponto perdido nao manda na escala`() {
        val d = Depth.of(FloatArray(1000) { if (it == 0) 900f else if (it == 1) -900f else it / 1000f * 4 }, 100, 10)
        assertTrue(d.near.all { it in 0f..1f })
        assertEquals(0.5f, d.near[500], 0.02f)
    }

    @Test fun `media na beirada conta so o que existe`() {
        assertArrayEquals(floatArrayOf(1.5f, 2f, 3f, 4f, 4.5f), Depth.mean(floatArrayOf(1f, 2f, 3f, 4f, 5f), 5, 1, 1), 1e-5f)
        val v = FloatArray(63) { (it * 37 % 11).toFloat() }; val m = Depth.mean(v, 9, 7, 2)
        var sum = 0f; var n = 0
        for (y in 1..5) for (x in 0..3) { sum += v[y * 9 + x]; n++ }
        assertEquals(sum / n, m[3 * 9 + 1], 1e-4f)
    }

    @Test fun `o foco automatico acha quem esta no meio e perto`() {
        val w = 120; val h = 90
        val d = Depth(w, h, FloatArray(w * h) { i -> val x = i % w; val y = i / w; if (x in 45..75 && y in 25..85) 0.7f else if (y > 84) 1f else 0.1f })
        assertEquals(0.7f, d.subject(), 0.03f)
        assertEquals(0.7f, d.at(0.5f, 0.5f), 1e-6f)
        assertEquals(0.1f, d.at(0.02f, 0.02f), 1e-6f)
        assertEquals("fora da foto vale a beirada", 1f, d.at(2f, 2f), 1e-6f)
    }

    @Test fun `a borda da distancia encosta na borda da foto`() {
        // A IA vê a borda em x = 800, mas na foto ela está quatro pontos adiante. A proporção é a do app: 1600 pontos para 686.
        val w = 1600; val h = 60
        val luma = FloatArray(w * h) { if (it % w < 804) 0.8f else 0.2f }
        val rough = Depth(686, 26, FloatArray(686 * 26) { if (it % 686 < 343) 0.9f else 0.1f })
        val d = Depth.refine(rough, luma, w, h)
        val row = 30 * w
        // Valores do filtro guiado feito com o OpenCV: o salto fica na borda da foto, e não onde a IA a viu.
        for ((x, v) in listOf(790 to 0.81f, 798 to 0.73f, 802 to 0.65f, 803 to 0.63f, 804 to 0.10f, 812 to 0.10f)) assertEquals("em $x", v, d.near[row + x], 0.02f)
        assertTrue(abs(d.near[row + 200] - 0.9f) < 0.03f && abs(d.near[row + 1400] - 0.1f) < 0.03f)
    }
}
