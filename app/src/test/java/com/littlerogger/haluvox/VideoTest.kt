package com.littlerogger.haluvox

import com.littlerogger.haluvox.model.Chance
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.Param
import com.littlerogger.haluvox.render.Pace
import com.littlerogger.haluvox.render.Rhythm
import com.littlerogger.haluvox.ui.clock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As regras do vídeo que não dependem do aparelho: o corte, o ritmo e o relógio. */
class VideoTest {
    private fun taken(fps: Int, wanted: Int, seconds: Int = 4): Int {
        val pace = Pace(wanted)
        return (0 until fps * seconds).count { pace.takes(it * 1_000_000L / fps) }
    }

    @Test fun `o ritmo nunca passa do pedido nem descarta um video mais lento`() {
        assertEquals(30 * 4, taken(60, 30))
        assertEquals(30 * 4, taken(30, 30))
        assertEquals(25 * 4, taken(25, 30))
        assertEquals(24 * 4, taken(24, 30))
        assertEquals(18f * 4, taken(30, 18).toFloat(), 3f)
        assertEquals(18f * 4, taken(60, 18).toFloat(), 3f)
        assertEquals(30f * 4, taken(120, 30).toFloat(), 2f)
        assertEquals(30f * 4, taken(50, 30).toFloat(), 2f)
    }

    @Test fun `um buraco no video nao solta uma rajada de quadros depois`() {
        val pace = Pace(30)
        assertTrue(pace.takes(0) && pace.takes(2_000_000))
        val after = (1..60).count { pace.takes(2_000_000L + it * 1_000_000L / 60) }
        assertTrue("$after", after in 29..31)
    }

    @Test fun `o corte nunca fica vazio nem maior que o limite`() {
        val total = 600_000L
        val first = Cut.first(total)
        assertEquals(30_000L, first.length)
        assertEquals(Cut(0, 12_000), Cut.first(12_000))
        assertEquals(Cut.SHORTEST, first.startAt(40_000).length)
        assertEquals(Cut.SHORTEST, first.endAt(-5, total).length)
        assertEquals(Cut.LONGEST, first.endAt(total, total).length)
        assertEquals(Cut.LONGEST, Cut(500_000, 600_000).startAt(0).length)
        assertEquals(Cut(570_000, 600_000), first.moved(999_999, total))
        assertEquals(first, first.moved(-10, total))
        // Um vídeo menor que o mínimo entra inteiro.
        val blink = Cut.first(300)
        assertEquals(blink, blink.endAt(9_999, 300))
        assertEquals(blink, blink.startAt(200))
        assertEquals(blink, blink.moved(50, 300))
    }

    @Test fun `o projetor muda a poeira e a luz e o video comum so o grao`() {
        val chance = Chance(5)
        val look = Look("kodak_portra_400")
        val still = List(40) { Rhythm.FILMED.tick(chance, it) }
        assertEquals(1, still.map { it.dust }.toSet().size)
        assertTrue(still.map { it.grain }.toSet().size > 10)
        assertEquals(look, Rhythm.FILMED.lit(Rhythm.FILMED.dress(look), 7))
        val moving = List(40) { Rhythm.PROJECTOR.tick(chance, it) }
        assertTrue(moving.map { it.dust }.toSet().size > 10)
        val dressed = Rhythm.PROJECTOR.dress(look)
        assertTrue(dressed[Param.DUST] > 0f && dressed[Param.GRAIN] >= 0.3f)
        val lights = List(40) { Rhythm.PROJECTOR.lit(dressed, it)[Param.EXPOSURE] }
        assertTrue(lights.toSet().size > 20 && lights.all { it in -0.03f..0.03f })
        assertEquals("a prévia e o arquivo tremem igual", lights, List(40) { Rhythm.PROJECTOR.lit(dressed, it)[Param.EXPOSURE] })
    }

    @Test fun `o relogio mostra decimos`() {
        assertEquals(listOf("0:00.0", "0:07.3", "1:04.3", "10:00.0", "0:59.9", "1:00.0"), listOf(0L, 7_300L, 64_270L, 600_000L, 59_940L, 59_960L).map(::clock))
    }
}
