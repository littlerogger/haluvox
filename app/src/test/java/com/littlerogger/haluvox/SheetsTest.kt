package com.littlerogger.haluvox

import com.littlerogger.haluvox.render.Print
import com.littlerogger.haluvox.render.Reel
import com.littlerogger.haluvox.render.Sheet
import com.littlerogger.haluvox.render.Sheets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Onde as fotos caem no carrossel e nas folhas de imprimir. */
class SheetsTest {
    private val shapes = listOf(1.5f, 0.75f, 1.333f, 1f, 0.5625f, 1.777f)
    private fun mixed(n: Int) = List(n) { shapes[it % shapes.size] }
    private fun shown(sheets: List<Sheet>) = sheets.flatMap { s -> s.spots.map { it.photo } }.distinct()

    @Test fun `a tira passa por todas as fotos na ordem e a emenda bate`() {
        for (reel in Reel.entries) for (n in 2..14) {
            val pages = Sheets.carousel(mixed(n), reel)
            assertTrue("$reel $n: ${pages.size}", pages.size in 2..Sheets.MOST_SLIDES)
            assertEquals("$reel $n", (0 until n).toList(), shown(pages))
            pages.zipWithNext { a, b ->
                // A foto cortada em uma página continua na seguinte, exatamente de onde parou.
                val cut = a.spots.filter { it.box.right > a.width + 0.01f }
                for (spot in cut) assertEquals(spot.box.right - a.width, b.spots.first { it.photo == spot.photo }.box.right, 0.01f)
            }
        }
    }

    @Test fun `uma por pagina mostra cada foto inteira`() {
        for (n in 1..12) {
            val pages = Sheets.carousel(mixed(n), Reel.EACH)
            pages.take(n).forEachIndexed { i, page ->
                val spot = page.spots.single()
                assertEquals(i, spot.photo)
                assertTrue(spot.box.left >= 0f && spot.box.right <= page.width)
                assertEquals("no meio", page.width / 2, spot.box.center.x, 0.01f)
            }
        }
    }

    @Test fun `a tira nao termina com uma pagina quase vazia`() {
        for (n in 3..14) {
            val pages = Sheets.carousel(mixed(n), Reel.FLOW)
            val filled = pages.last().let { p -> p.spots.sumOf { (minOf(it.box.right, p.width) - maxOf(it.box.left, 0f)).toDouble() } / p.width }
            assertTrue("$n fotos: $filled da última página", filled > 0.35)
        }
    }

    @Test fun `com fotos demais a tira afina e uma por pagina para no limite`() {
        val flow = Sheets.carousel(List(24) { 1.5f }, Reel.FLOW)
        assertEquals(Sheets.MOST_SLIDES, flow.size)
        assertEquals("ninguém fica de fora", (0 until 24).toList(), shown(flow))
        val each = Sheets.carousel(List(24) { 1.5f }, Reel.EACH)
        assertEquals(Sheets.MOST_SLIDES, each.size)
        assertEquals((0 until Sheets.MOST_SLIDES).toList(), shown(each))
    }

    @Test fun `folhas para imprimir`() {
        val margin = Sheets.print(shapes, Print.MARGIN)
        assertEquals(shapes.size, margin.size)
        margin.forEachIndexed { i, s -> assertEquals("deitada como a foto", shapes[i] > 1, s.width > s.height); assertTrue(s.spots.single().whole) }
        for (n in 1..9) {
            val sheets = Sheets.print(mixed(n), Print.INSTANTS)
            assertEquals((n + 3) / 4, sheets.size)
            assertTrue("sem lugar vazio", sheets.all { it.spots.size == 4 })
            assertEquals((0 until n).toList(), shown(sheets).sorted())
            for (s in sheets) for (a in s.spots) {
                assertTrue(a.box.left > 3 && a.box.top > 3 && a.box.right < s.width - 3 && a.box.bottom < s.height - 3)
                assertTrue("sem encostar", s.spots.none { it !== a && it.box.overlaps(a.box) })
            }
        }
        for (n in 1..24) {
            val s = Sheets.print(mixed(n), Print.CONTACT).single()
            assertEquals((0 until n).toList(), s.spots.map { it.photo })
            assertTrue(s.spots.all { a -> a.box.left >= 0 && a.box.top >= 0 && a.box.right <= s.width && a.box.bottom <= s.height && s.spots.none { it !== a && it.box.overlaps(a.box) } })
        }
    }

    @Test fun `cada foto e aberta com os pixels que ocupa`() {
        val page = Sheets.print(listOf(1.5f), Print.INSTANTS).single()
        val spot = page.spots[0]
        assertTrue(spot.turn)
        // Deitada no cartão: os 51,8 mm da altura vêm da largura da foto.
        val side = page.side(spot, 1.5f, Sheets.PAPER)
        val px = Sheets.PAPER / page.width
        assertTrue("$side", side >= spot.box.height * px && side >= spot.box.width * px * 1.5f - 1 && side < 1000)
    }
}
