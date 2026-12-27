package com.littlerogger.haluvox

import com.littlerogger.haluvox.lut.Lut
import com.littlerogger.haluvox.lut.Skin
import com.littlerogger.haluvox.model.Backdrop
import com.littlerogger.haluvox.model.BackdropMode
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.model.ParamGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

/** A proteção da pele: vale igual para todas as peles e só para a cor delas. */
class SkinTest {
    /** Escala Monk, da mais clara à mais escura, e peles medidas em fotos com luz comum. */
    private val tones = listOf(
        0xF6EDE4, 0xF3E7DB, 0xF7EAD0, 0xEADABA, 0xD7BD96, 0xA07E56, 0x825C43, 0x604134, 0x3A312A,
        0xFFE0C4, 0xF1C7A8, 0xE0A98A, 0xC98F6D, 0xB0764F, 0x8D5A3C, 0x6E4430, 0x4C2E22,
    )
    private val others = listOf(0x3060C0, 0x2E8B3A, 0x20A0A0, 0x7030A0, 0x808080, 0x101010, 0xF0F0F0)

    private fun lab(film: Lut, rgb: Int): FloatArray {
        val out = FloatArray(3)
        film.sample((rgb shr 16) / 255f, (rgb shr 8 and 0xFF) / 255f, (rgb and 0xFF) / 255f, out)
        return FloatArray(3).also { Skin.toLab(out[0], out[1], out[2], it) }
    }

    private fun gap(a: FloatArray, b: FloatArray) = hypot(a[1] - b[1], a[2] - b[2])

    /** Filme que empurra a cor em Oklab, como os que deixam a pele verde ou cinza. */
    private fun film(a: Float, b: Float, keep: Float = 1f) = Lut.build { r, g, bl, out ->
        val c = FloatArray(3)
        Skin.toLab(r, g, bl, c)
        Skin.toRgb(c[0] * 0.95f, c[1] * keep + a, c[2] * keep + b, out)
    }

    @Test fun `a pele volta para perto da cor dela em todos os tons`() {
        val green = film(-0.05f, 0.02f)
        val guarded = Skin.guard(green)!!
        for (tone in tones) {
            val real = lab(Lut.IDENTITY, tone)
            val before = gap(lab(green, tone), real)
            val after = gap(lab(guarded, tone), real)
            // Na pele quase branca o que se vê é o tom geral do filme, que ela acompanha; por isso a folga maior ali.
            assertTrue("%06X: %.3f antes, %.3f depois".format(tone, before, after), after < before * if (tone in tones.take(2)) 0.97f else 0.9f)
        }
    }

    /** O defeito mais feio: os cinzas ficam certos e só a pele muda de cor. Aí não há tom geral do filme que explique o desvio. */
    @Test fun `a pele que so ela fica verde volta quase toda`() {
        val turn = Math.toRadians(40.0)
        val cos = kotlin.math.cos(turn).toFloat(); val sin = kotlin.math.sin(turn).toFloat()
        val turned = Lut.build { r, g, b, out ->
            val c = FloatArray(3)
            Skin.toLab(r, g, b, c)
            Skin.toRgb(c[0], c[1] * cos - c[2] * sin, c[1] * sin + c[2] * cos, out)
        }
        val guarded = Skin.guard(turned)!!
        for (tone in tones.drop(3)) {
            val real = lab(Lut.IDENTITY, tone)
            val before = gap(lab(turned, tone), real)
            val after = gap(lab(guarded, tone), real)
            assertTrue("%06X: %.3f antes, %.3f depois".format(tone, before, after), after < before * 0.6f || after < 0.01f)  // 0,01 os olhos não veem
        }
    }

    @Test fun `a luz do filme nao muda na pele`() {
        val green = film(-0.05f, 0.02f)
        val guarded = Skin.guard(green)!!
        for (tone in tones) assertEquals("%06X".format(tone), lab(green, tone)[0], lab(guarded, tone)[0], 0.012f)
    }

    @Test fun `o que nao e pele fica com o filme`() {
        val green = film(-0.05f, 0.02f)
        val guarded = Skin.guard(green)!!
        for (color in others) assertTrue("%06X".format(color), gap(lab(green, color), lab(guarded, color)) < 0.006f)
    }

    @Test fun `um filme fiel quase nao e tocado`() {
        val faithful = film(0.004f, 0.006f)
        val guarded = Skin.guard(faithful)!!
        for (tone in tones) assertTrue("%06X".format(tone), gap(lab(faithful, tone), lab(guarded, tone)) < 0.012f)
    }

    /** Filmes que azulam a foto e poupam a pele: seguir o tom geral deles só estragaria o que já estava certo. */
    @Test fun `um filme que ja poupa a pele nao e corrigido`() {
        val sparing = Lut.build { r, g, b, out ->
            val c = FloatArray(3)
            Skin.toLab(r, g, b, c)
            val away = 1 - Skin.likeness(c[0], c[1], c[2])
            Skin.toRgb(c[0], c[1] - 0.01f * away, c[2] - 0.05f * away, out)
        }
        val guarded = Skin.guard(sparing)!!
        for (tone in tones.drop(3)) {
            val real = lab(Lut.IDENTITY, tone)
            assertTrue("%06X".format(tone), gap(lab(guarded, tone), real) < gap(lab(sparing, tone), real) + 0.004f)
        }
    }

    @Test fun `preto e branco e sepia nao tem o que proteger`() {
        assertNull(Skin.guard(Lut.build(mono = true) { r, g, b, out -> out.fill(0.3f * r + 0.6f * g + 0.1f * b) }))
        assertNull("sépia", Skin.guard(film(0.03f, 0.06f, keep = 0.05f)))
        assertNull("banho de uma cor só", Skin.guard(film(0.1f, 0.11f, keep = 0.9f)))
    }

    @Test fun `curvas e cores da pessoa nao contam como desvio`() {
        val warmer = film(0.02f, 0.03f)
        val alone = Skin.guard(warmer)!!
        val chosen = Skin.guard(warmer, before = warmer)!!
        val tone = 0xC98F6D
        assertTrue(gap(lab(chosen, tone), lab(warmer, tone)) < gap(lab(alone, tone), lab(warmer, tone)))
    }

    @Test fun `todas as peles se parecem com pele e o ceu nao`() {
        val lab = FloatArray(3)
        fun likeness(rgb: Int): Float { Skin.toLab((rgb shr 16) / 255f, (rgb shr 8 and 0xFF) / 255f, (rgb and 0xFF) / 255f, lab); return Skin.likeness(lab[0], lab[1], lab[2]) }
        for (tone in tones.drop(3)) assertTrue("%06X %.2f".format(tone, likeness(tone)), likeness(tone) > 0.5f)
        for (color in others) assertTrue("%06X".format(color), likeness(color) < 0.05f)
    }

    // region Regras

    private val green = Look("kodak_portra_400")

    @Test fun `a protecao entra com o primeiro filme e sai com ele`() {
        val first = green.shielded(Look(), true)
        assertEquals(Look.SHIELD, first[Param.SKIN], 0f)
        assertTrue(first.guardsSkin && first.seeksPeople)
        assertEquals("desligada nas preferências", green, green.shielded(Look(), false))
        assertEquals("sem filme não há o que proteger", Look(), first.copy(lut = null).shielded(first, true))
    }

    @Test fun `o que a pessoa escolheu para a pele continua na troca de filme`() {
        val off = green.shielded(Look(), true).with(Param.SKIN, 0f)
        assertEquals(0f, off.copy(lut = "kodak_gold_200").shielded(off, true)[Param.SKIN], 0f)
        val on = green.shielded(Look(), true)
        assertEquals(Look.SHIELD, on.copy(lut = "kodak_gold_200").shielded(on, true)[Param.SKIN], 0f)
        // Câmeras e receitas: a pele não soma nem se perde.
        val camera = Look("kodak_gold_200", values = mapOf(Param.GRAIN to 0.3f))
        assertEquals(Look.SHIELD, on.restyled(Look(), camera)[Param.SKIN], 0f)
        val recipe = camera.with(Param.SKIN, 0.4f)
        assertEquals(0.4f, green.restyled(green, recipe)[Param.SKIN], 0f)
        assertEquals("trocar de receita leva a dela", 0f, recipe.restyled(recipe, camera)[Param.SKIN], 0f)
    }

    @Test fun `a pele fica guardada e edicoes antigas nao mudam`() {
        val look = green.with(Param.SKIN, 0.85f)
        assertEquals(look, Look.fromJson(look.toJson()))
        assertEquals(0f, Look.fromJson(green.toJson())[Param.SKIN], 0f)
        assertEquals(ParamGroup.FILM, Param.SKIN.group)
        assertTrue(EditState(Look().with(Param.SKIN, 0.5f).shielded(Look(), true)).isBlank)
        assertTrue(Look(backdrop = Backdrop(BackdropMode.BLUR)).seeksPeople && !green.seeksPeople)
    }

    // endregion
}
