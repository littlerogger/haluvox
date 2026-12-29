package com.littlerogger.haluvox

import com.littlerogger.haluvox.data.Exporter
import com.littlerogger.haluvox.model.EditState
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.model.Silhouette
import com.littlerogger.haluvox.model.Stroke
import com.littlerogger.haluvox.render.Backing
import com.littlerogger.haluvox.smart.Brain
import com.littlerogger.haluvox.smart.Enlarger
import com.littlerogger.haluvox.smart.Eraser
import com.littlerogger.haluvox.smart.ObjectFinder
import com.littlerogger.haluvox.smart.SheetFinder
import com.littlerogger.haluvox.ui.LOOSE_SHEET
import com.littlerogger.haluvox.ui.dragCorner
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** As contas em volta das IAs: o que vai para elas, o que volta e o que fica guardado na edição. */
class SmartPartsTest {
    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    private fun red(c: Int) = c shr 16 and 0xFF

    // region Silhueta

    @Test fun `a silhueta volta igual do arquivo`() {
        val bits = BooleanArray(40 * 30) { i -> hypot(i % 40 - 20f, i / 40 - 12f) < 9 }
        val shape = Silhouette.of(bits, 40, 30)
        assertArrayEquals(bits, shape.toBits())
        assertEquals(bits.count { it } / 1200f, shape.area, 1e-6f)
        val edit = EditState(erased = listOf(Stroke(listOf(0.1f, 0.2f), 0.02f), Stroke(emptyList(), 0.03f, shape, rebuilt = true)))
        assertEquals(edit, EditState.fromJson(JSONObject(edit.toJson().toString())))
    }

    @Test fun `uma silhueta que comeca no primeiro ponto tambem volta`() {
        val bits = BooleanArray(12) { it < 5 }
        assertArrayEquals(bits, Silhouette.of(bits, 4, 3).toBits())
    }

    @Test fun `silhueta estragada nao derruba a edicao`() {
        assertNull(Silhouette.fromJson(JSONObject("""{"w":4,"h":3,"c":[1,2]}""")))
        assertNull(Silhouette.fromJson(JSONObject("""{"w":4,"h":3,"c":[-5,17]}""")))
        assertNull(Silhouette.fromJson(JSONObject("""{"w":90000,"h":90000,"c":[1]}""")))
    }

    @Test fun `edicao antiga continua com a copia de retalhos`() {
        val old = Stroke.fromJson(JSONObject("""{"p":[0.5,0.5],"r":0.03}"""))
        assertFalse(old.rebuilt)
        assertFalse("um campo novo mudaria os arquivos antigos", old.toJson().has("ia"))
    }

    @Test fun `uma mancha pequena nao chama a IA`() {
        assertTrue(Stroke.isSpot(listOf(0.5f, 0.5f), 0.02f))
        assertTrue(Stroke.isSpot(listOf(0.5f, 0.5f, 0.52f, 0.51f), 0.015f))
        assertFalse("um fio atravessando o céu", Stroke.isSpot(listOf(0.1f, 0.2f, 0.9f, 0.25f), 0.01f))
        assertFalse(Stroke.isSpot(listOf(0.5f, 0.5f), 0.05f))
    }

    @Test fun `a folga engorda por igual`() {
        val dot = Silhouette.of(BooleanArray(21 * 21) { it == 10 * 21 + 10 }, 21, 21)
        val wide = Eraser.swollen(dot, 5f)
        val reach = wide.indices.filter { wide[it] }.maxOf { hypot(it % 21 - 10f, it / 21 - 10f) }
        assertTrue("$reach", reach in 4.5f..6.8f)
        assertTrue(wide[10 * 21 + 15] && wide[15 * 21 + 10] && !wide[10 * 21 + 16])
    }

    // endregion

    // region O que vai e volta das IAs

    @Test fun `um toque vira o pontinho de treze pontos que o modelo conhece`() {
        val one = ObjectFinder.canvas(listOf(0.5f, 0.5f))
        assertEquals(13, one.count { it == 1f })
        assertEquals(1f, one[(384 * ObjectFinder.SIDE + 384) * 3], 0f)
        assertTrue("só a primeira camada", one.indices.none { one[it] != 0f && it % 3 != 0 })
        assertEquals(13, ObjectFinder.canvas(listOf(0.5f, 0.5f, 0.5f, 0.5f)).count { it == 1f })
        val line = ObjectFinder.canvas(listOf(0.3f, 0.3f, 0.6f, 0.3f)).count { it == 1f }
        assertTrue("$line", line in 1100..1200)
        ObjectFinder.canvas(listOf(0f, 0f, 1f, 1f)) // na beirada não estoura
    }

    @Test fun `resposta errada da placa de video e percebida`() {
        val image = FloatArray(300) { it / 300f }
        val gap = BooleanArray(100) { it in 40..60 }
        assertTrue(Eraser.matches(FloatArray(300) { if (gap[it % 100]) 0.5f else image[it] + 0.01f }, image, gap))
        assertFalse(Eraser.matches(FloatArray(300), image, gap))
        val tile = FloatArray(Enlarger.TILE * Enlarger.TILE * 3) { (it / 3 % Enlarger.TILE) / 128f }
        val side = Enlarger.TILE * Enlarger.NATIVE
        assertTrue(Enlarger.matches(FloatArray(side * side * 3) { (it % side) / side.toFloat() }, tile))
        assertFalse(Enlarger.matches(FloatArray(side * side * 3) { 1f - (it % side) / side.toFloat() }, tile))
    }

    @Test fun `o ladrilho aumentado perde a sobra e guarda as cores`() {
        val side = Enlarger.TILE * Enlarger.NATIVE
        val big = FloatArray(side * side * 3) { if (it < side * side) (it % side) / side.toFloat() else if (it < 2 * side * side) 0.5f else 0f }
        for (times in listOf(2, 4)) {
            val out = Enlarger.shrink(big, 40, 20, times)
            assertEquals(40 * 20 * times * times, out.size)
            assertEquals("começa depois da sobra", 12 / 128f * 255, red(out[0]).toFloat(), 1.5f)
            assertEquals((12 + 40) / 128f * 255, red(out[40 * times - 1]).toFloat(), 2f)
            assertEquals(128, out[5] shr 8 and 0xFF)
            assertEquals(0, out[5] and 0xFF)
        }
    }

    @Test fun `o fundo imaginado ganha o grao da foto e nada muda fora dele`() {
        val n = Backing.SIZE
        val random = Random(2)
        val big = IntArray(2 * n * 2 * n) { val v = 120 + random.nextInt(-30, 31); rgb(v, v, v) }
        val hole = BooleanArray(n * n) { i -> hypot(i % n - 256f, i / n - 256f) < 70 }
        val photo = IntArray(n * n) { i -> val a = i / n * 2 * 2 * n + i % n * 2; ((red(big[a]) + red(big[a + 1]) + red(big[a + 2 * n]) + red(big[a + 2 * n + 1])) / 4).let { rgb(it, it, it) } }
        val backing = Backing.of(0, 0, n, photo, IntArray(n * n) { rgb(120, 120, 120) }, hole)
        val out = big.copyOf()
        backing.paint(out, 2 * n, 2 * n, 0, 0, 2f) { i -> if (hole[i / (2 * n) / 2 * n + i % (2 * n) / 2]) 1f else 0f }
        fun rough(p: IntArray, x0: Int, y0: Int) = (0 until 80 * 80).sumOf { i -> val a = (y0 + i / 80) * 2 * n + x0 + i % 80; abs(red(p[a]) - red(p[a + 1])) } / 6400.0
        val inside = rough(out, 472, 472)
        assertTrue("grão $inside", inside > rough(big, 40, 40) * 0.6)
        assertArrayEquals("fora do buraco", big.copyOfRange(0, 2 * n * 300), out.copyOfRange(0, 2 * n * 300))
    }

    // endregion

    // region Foto de papel

    private fun table(corners: List<Pair<Float, Float>>, w: Int, h: Int, paper: Int, wood: Int): IntArray {
        val random = Random(9)
        return IntArray(w * h) { i ->
            val x = i % w + 0.5f; val y = i / w + 0.5f
            val inside = (0..3).all { k -> val (a, b) = corners[k]; val (c, d) = corners[(k + 1) % 4]; (c - a) * (y - b) - (d - b) * (x - a) > 0 }
            val v = (if (inside) paper else wood) + random.nextInt(-5, 6)
            if (inside && hypot(x - w / 2f, y - h / 2f) < 40) rgb(v / 2, v / 3, v / 3) else rgb(v, v * 9 / 10, v * 8 / 10)
        }
    }

    @Test fun `as bordas da folha sao achadas`() {
        val real = listOf(70f to 48f, 290f to 66f, 276f to 214f, 58f to 200f)
        for ((paper, wood) in listOf(225 to 90, 110 to 190)) {
            val found = SheetFinder.find(table(real, 360, 270, paper, wood), 360, 270)
            assertNotNull("$paper sobre $wood", found)
            assertTrue("confiança ${found!!.trust}", found.trust > 0.8f)
            real.forEachIndexed { i, (x, y) -> assertTrue("canto $i", hypot(found.corners[2 * i] * 360 - x, found.corners[2 * i + 1] * 270 - y) < 4) }
            assertTrue(Geometry.isSheet(found.corners))
        }
        val plain = SheetFinder.find(IntArray(360 * 270) { val v = 120 + Random(it).nextInt(-6, 7); rgb(v, v, v) }, 360, 270)
        assertTrue("uma parede lisa não é folha", plain == null || plain.trust < 0.7f)
    }

    @Test fun `a folha endireitada tem o tamanho dos lados dela`() {
        val g = Geometry(sheet = listOf(0.25f, 0.25f, 0.75f, 0.25f, 0.75f, 0.75f, 0.25f, 0.75f))
        assertEquals(2000 to 1500, g.base(4000, 3000))
        assertEquals(4000 to 3000, Geometry().base(4000, 3000))
        assertEquals("para sair com 1000 a foto tem de ser aberta com o dobro", 2000, Exporter.neededSide(4000 to 3000, g, 1000))
        assertEquals(g, Geometry.fromJson(JSONObject(g.toJson().toString())))
        assertNull("folha dobrada", Geometry.fromJson(JSONObject("""{"sheet":[0.2,0.2,0.8,0.8,0.8,0.2,0.2,0.8]}""")).sheet)
        assertNull("faltam cantos", Geometry.fromJson(JSONObject("""{"sheet":[0.2,0.2]}""")).sheet)
    }

    @Test fun `arrastar um canto nao dobra a folha nem sai da foto`() {
        assertEquals(listOf(0f, 0f), dragCorner(LOOSE_SHEET, 0, -1f, -1f).take(2))
        assertEquals("passaria por cima do canto oposto", LOOSE_SHEET, dragCorner(LOOSE_SHEET, 0, 0.8f, 0.8f))
        assertEquals(0.93f, dragCorner(LOOSE_SHEET, 2, 0.05f, 0f)[4], 1e-4f)
    }

    // endregion

    @Test fun `todas as IAs do codigo estao no app, e nenhuma sobra`() {
        val here = File("src/main/assets/ia").list()!!.map { "ia/$it" }.toSet()
        assertEquals(Brain.entries.filter { !it.extra }.map { it.file }.toSet(), here)
    }
}
