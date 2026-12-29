package com.littlerogger.haluvox

import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Restored
import com.littlerogger.haluvox.render.Hues
import com.littlerogger.haluvox.render.Mending
import com.littlerogger.haluvox.render.Recolor
import com.littlerogger.haluvox.smart.Restorer
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A restauração em volta da IA: separar riscos de buracos, fechar, e devolver a cor. */
class RestoreTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun parts(c: Int) = intArrayOf(c shr 16 and 0xFF, c shr 8 and 0xFF, c and 0xFF)

    @Test fun `a cor sai igual a do treino`() {
        // Valores tirados de corrige(), em treino/treinar.py, com a mesma grade e a mesma foto.
        val w = 40; val h = 30
        val recolor = Recolor(FloatArray(Recolor.SIZE) { (0.2 * sin(it * 0.37)).toFloat() })
        fun photo(rows: IntRange) = IntArray(w * rows.count()) { i -> val x = i % w; val y = rows.first + i / w; rgb(x * 6 % 256, (y * 8 + x) % 256, x * y % 256) }
        val out = photo(0 until h).also { recolor.apply(it, w, h, 0, 1f) }
        val expected = listOf(listOf(0, 0, 0, 49, 0), listOf(39, 29, 255, 0, 84), listOf(13, 7, 101, 72, 62), listOf(20, 20, 121, 204, 103), listOf(5, 28, 70, 182, 177), listOf(38, 1, 198, 106, 0))
        for ((x, y, r, g, b) in expected) { val p = parts(out[y * w + x]); assertTrue("$x,$y: ${p.toList()}", abs(p[0] - r) <= 1 && abs(p[1] - g) <= 1 && abs(p[2] - b) <= 1) }
        // Em faixas dá no mesmo, e com zero nada muda.
        val lower = photo(17 until h).also { recolor.apply(it, w, h, 17, 1f) }
        assertArrayEquals(out.copyOfRange(17 * w, h * w), lower)
        assertArrayEquals(photo(0 until h), photo(0 until h).also { recolor.apply(it, w, h, 0, 0f) })
    }

    private val inks = listOf(20 to 30, -40 to 25, 10 to -50, 3 to -2, 60 to -60, -15 to 40)
    private val papers = intArrayOf(rgb(200, 200, 200), rgb(30, 30, 30), rgb(128, 90, 60), rgb(5, 5, 5), rgb(240, 235, 210), rgb(90, 120, 200))

    @Test fun `as cores entram sem mexer na claridade`() {
        // Valores do OpenCV: a mesma claridade no Lab, com os canais a e b trocados.
        val whole = listOf(listOf(253, 185, 145), listOf(0, 41, 0), listOf(26, 98, 181), listOf(10, 3, 10), listOf(255, 194, 255), listOf(119, 128, 51))
        val part = listOf(listOf(224, 194, 178), listOf(8, 35, 15), listOf(112, 92, 108), listOf(7, 4, 7), listOf(255, 220, 255), listOf(116, 122, 141))
        for ((amount, expected) in listOf(1f to whole, 0.4f to part)) for (k in papers.indices) {
            val n = Hues.SIDE * Hues.SIDE
            val hues = Hues(ByteArray(n) { inks[k].first.toByte() }, ByteArray(n) { inks[k].second.toByte() })
            val got = parts(IntArray(6) { papers[k] }.also { hues.apply(it, 3, 2, 0, amount) }[4])
            assertTrue("$amount, $k: ${got.toList()} ${expected[k]}", (0..2).all { abs(got[it] - expected[k][it]) <= 1 })
        }
        val hues = Hues(ByteArray(Hues.SIDE * Hues.SIDE) { 30 }, ByteArray(Hues.SIDE * Hues.SIDE) { 9 })
        val same = papers.copyOf().also { hues.apply(it, 6, 1, 0, 0f) }
        for (k in papers.indices) assertTrue("com zero, a cor que havia", (0..2).all { abs(parts(same[k])[it] - parts(papers[k])[it]) <= 1 })
    }

    @Test fun `a IA de colorir ve so a claridade e nao exagera`() {
        val grey = Hues.grey(papers)
        for ((k, v) in listOf(0.7832f, 0.1175f, 0.3837f, 0.0195f, 0.9176f, 0.4804f).withIndex()) for (c in 0..2) assertEquals(v, grey[c * papers.size + k], 0.003f)
        val n = Hues.SIDE * Hues.SIDE
        // A IA devolve uma foto; os valores de a e b são os do OpenCV, e uma cor muito forte sai mais calma.
        val colors = listOf(listOf(200, 150, 120) to (15 to 23), listOf(40, 60, 90) to (2 to -20), listOf(255, 255, 255) to (0 to 0), listOf(90, 160, 70) to (-34 to 34))
        val answer = FloatArray(3 * n)
        colors.forEachIndexed { i, (rgb, _) -> for (c in 0..2) answer[c * n + i] = rgb[c] / 255f }
        val bytes = Hues.of(answer).bytes
        colors.forEachIndexed { i, (rgb, ab) -> assertTrue("$rgb: ${bytes[i]} ${bytes[n + i]}", abs(bytes[i] - ab.first) <= 1 && abs(bytes[n + i] - ab.second) <= 1) }
        assertArrayEquals(bytes, Hues.of(bytes).bytes)
    }

    @Test fun `risco se fecha e buraco vai para o apagador`() {
        val w = 200; val h = 160
        val map = FloatArray(w * h) { i -> val x = i % w; val y = i / w; if (abs(x - 40) <= 1 || hypot(x - 130f, y - 80f) < 20) 0.9f else 0.1f }
        val m = Mending.of(map, w, h)
        assertEquals(1, m.wide.size)
        val hole = m.wide[0].toBits()
        assertTrue(hole[80 * w + 130] && hole[80 * w + 112])
        assertFalse(hole[80 * w + 40])
        assertTrue(m.thin[80 * w + 40] && m.thin[10 * w + 40])
        assertFalse("um ponto não é dos dois", hole.indices.any { hole[it] && m.thin[it] })
        assertTrue(Mending.of(FloatArray(w * h), w, h).isEmpty)
    }

    @Test fun `buracos demais viram riscos em vez de demorar`() {
        val w = 400; val h = 100
        val map = FloatArray(w * h) { i -> if (hypot(i % w % 40 - 20f, i / w - 50f) < 9 + i % w / 40 * 0.5f) 1f else 0f }
        val m = Mending.of(map, w, h)
        assertEquals(8, m.wide.size)
        assertTrue("o menor fecha com o que está em volta", m.thin[50 * w + 20])
        assertTrue("o maior vai para o apagador", m.wide[0].toBits()[50 * w + 380])
    }

    @Test fun `na beirada basta desconfiar, no meio nao`() {
        val w = 60; val h = 40
        val bold = FloatArray(w * h) { i -> val x = i % w; val y = i / w; if (y >= 34) (if (x < 10) 0.9f else 0.02f) else if (x in 20..30 && y in 10..20) (if (x == 25) 0.9f else 0.02f) else if (x < 3 && y < 20) 0.02f else 0f }
        val map = FloatArray(w * h)
        Mending.edges(map, bold, w, h, 0.25f)
        assertTrue("a faixa de baixo inteira", (34 until h).all { y -> (0 until w).all { map[y * w + it] == 1f } })
        assertEquals("no meio da foto nada muda", 0f, map[15 * w + 25])
        assertEquals("só desconfiança, sem nenhuma certeza, não vale", 0f, map[5 * w + 1])
    }

    @Test fun `uma borda inteira roida vai em partes que o apagador alcanca`() {
        val w = 600; val h = 400
        val m = Mending.of(FloatArray(w * h) { i -> if (i / w >= 330 || (i % w < 40 && i / w > 100)) 1f else 0f }, w, h)
        val all = BooleanArray(w * h)
        for (s in m.wide) {
            val bits = s.toBits(); val on = bits.indices.filter { bits[it] }
            assertTrue("largura", on.maxOf { it % w } - on.minOf { it % w } < 240 && on.maxOf { it / w } - on.minOf { it / w } < 240)
            for (i in on) { assertFalse("um ponto em duas partes", all[i]); all[i] = true }
        }
        assertTrue("nada ficou de fora", (0 until w * h).none { (it / w >= 330) && !all[it] && !m.thin[it] })
        assertTrue(m.wide.size in 3..8)
    }

    @Test fun `o risco some num degrade e o resto fica intacto`() {
        val w = 120; val h = 90
        fun clean(i: Int) = rgb(60 + i % w, 40 + i / w * 2, 120)
        val hole = BooleanArray(w * h) { abs(it % w - it / w - 10) <= 2 }
        val photo = IntArray(w * h) { if (hole[it]) rgb(255, 255, 255) else clean(it) }
        Mending.close(photo, w, h, hole)
        for (i in photo.indices) {
            if (!hole[i]) assertEquals(clean(i), photo[i])
            else { val a = parts(photo[i]); val b = parts(clean(i)); assertTrue("${i % w},${i / w}: ${a.toList()} ${b.toList()}", (0..2).all { abs(a[it] - b[it]) <= 9 }) }
        }
    }

    @Test fun `uma foto toda marcada nao trava`() {
        Mending.close(IntArray(50) { rgb(9, 9, 9) }, 10, 5, BooleanArray(50) { true })
        Mending.close(IntArray(3) { rgb(9, 9, 9) }, 3, 1, booleanArrayOf(false, true, false))
    }

    @Test fun `engordar e emagrecer`() {
        val w = 9; val h = 7
        val one = BooleanArray(w * h) { it == 3 * w + 4 }
        val fat = Mending.grow(one, w, h, 2)
        assertEquals(25, fat.count { it })
        assertArrayEquals(one, Mending.shrink(fat, w, h, 2))
        assertEquals("a borda da foto não come o buraco", w * h, Mending.shrink(BooleanArray(w * h) { true }, w, h, 2).count { it })
    }

    @Test fun `o mapa visto de longe volta ao tamanho da foto`() {
        val map = FloatArray(4 * 3) { it % 4 * 0.1f + it / 4 }
        assertEquals(1.15f, Restorer.between(map, 4, 3, 1.5f, 1f), 1e-5f)
        assertEquals("fora da foto vale a borda", 0f, Restorer.between(map, 4, 3, -0.4f, -0.4f), 1e-5f)
        assertEquals(2.3f, Restorer.between(map, 4, 3, 3.4f, 2.4f), 1e-5f)
    }

    @Test fun `os pedacos cobrem a foto toda`() {
        for (n in listOf(300, 512, 513, 900, 1200, 1600)) {
            val cuts = Restorer.cuts(n)
            assertEquals(0, cuts.first())
            assertTrue("$n: $cuts", cuts.last() + Restorer.TILE >= n)
            assertTrue(cuts.zipWithNext().all { (a, b) -> b > a && b - a <= Restorer.TILE - 96 })
            for (i in 0 until cuts.last() + Restorer.TILE) assertTrue(Restorer.mirror(i, n) in 0 until n)
        }
        assertEquals(listOf(0, 1, 2, 1, 0, 1), (0..5).map { Restorer.mirror(it, 3) })
        assertEquals(0, Restorer.mirror(400, 1))
    }

    @Test fun `a restauracao fica guardada na edicao`() {
        val edit = EditState(restored = Restored(color = 0.4f, paint = 0.7f))
        val back = EditState.fromJson(JSONObject(edit.toJson().toString()))
        assertEquals(false, back.restored?.mend)
        assertEquals(0.4f, back.restored!!.color, 1e-6f)
        assertEquals(0.7f, back.restored.paint, 1e-6f)
        assertNull("nada ligado é o mesmo que nunca ter restaurado", Restored().orNull())
        assertFalse(edit.isBlank)
        assertFalse("um campo novo mudaria os arquivos antigos", EditState().toJson().has("restored"))
        assertNull(EditState.fromJson(EditState().toJson()).restored)
        // O fundo que o apagador imaginou antes do conserto não serve depois dele.
        assertNotEquals(EditState().negative("a"), EditState(restored = Restored(mend = true)).negative("a"))
        assertEquals("a", edit.negative("a"))
    }
}
