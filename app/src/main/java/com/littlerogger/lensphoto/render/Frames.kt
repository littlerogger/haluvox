package com.littlerogger.lensphoto.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.littlerogger.lensphoto.model.FrameStyle
import com.littlerogger.lensphoto.model.Look
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** Molduras e carimbo de data. Todas as medidas são proporcionais à foto, então preview e exportação saem iguais. */
object Frames {
    private const val PAPER = 0xFFF5F2EA.toInt()
    private const val EDGE = "HALUVOX 400"
    private const val EDGE_PRINT = 0xFFE8963A.toInt()

    /** Tamanho final de uma foto de [w] x [h] pixels depois da moldura. */
    fun size(w: Int, h: Int, frame: FrameStyle): Pair<Int, Int> {
        val i = insets(frame, w.toFloat(), h.toFloat(), max(w, h) / 100f)
        return (w + i.left + i.right).roundToInt() to (h + i.top + i.bottom).roundToInt()
    }

    /**
     * [seed] é o acaso do negativo: muda o número do fotograma e a lixa do porta-negativo. [edge] é o que vem impresso
     * na borda da película.
     */
    fun apply(photo: Bitmap, look: Look, date: LocalDate, seed: Int = 0, edge: String = EDGE): Bitmap {
        if (look.frame == FrameStyle.NONE && !look.dateStamp) return photo
        val w = photo.width.toFloat()
        val h = photo.height.toFloat()
        val u = max(w, h) / 100f
        val insets = insets(look.frame, w, h, u)
        val out = Bitmap.createBitmap(
            (w + insets.left + insets.right).roundToInt(), (h + insets.top + insets.bottom).roundToInt(), Bitmap.Config.ARGB_8888,
        )
        val canvas = Canvas(out)
        val area = RectF(insets.left, insets.top, insets.left + w, insets.top + h)
        canvas.drawColor(
            when (look.frame) {
                FrameStyle.WHITE, FrameStyle.SQUARE -> Color.WHITE
                FrameStyle.INSTANT -> PAPER
                FrameStyle.SLIDE -> 0xFFE6E0D2.toInt()
                else -> 0xFF0B0A09.toInt()
            },
        )
        canvas.drawBitmap(photo, area.left, area.top, null)
        if (look.dateStamp) dateStamp(canvas, area, u, date, look.frame)
        when (look.frame) {
            FrameStyle.INSTANT -> innerEdge(canvas, area, u)
            FrameStyle.FILM_STRIP -> filmStrip(canvas, out.width.toFloat(), out.height.toFloat(), w >= h, u, edge, if (seed == 0) 12 else 1 + seed % 36)
            FrameStyle.MEDIUM_FORMAT -> mediumFormat(canvas, area, u, 7 + seed)
            FrameStyle.SLIDE -> slide(canvas, area, u, date)
            FrameStyle.CINEMA -> {
                val bar = cinemaBar(w, h)
                val black = fill(Color.BLACK)
                canvas.drawRect(0f, 0f, w, bar, black)
                canvas.drawRect(0f, h - bar, w, h, black)
            }
            else -> Unit
        }
        out.setHasAlpha(false)
        return out
    }

    private fun insets(frame: FrameStyle, w: Float, h: Float, u: Float): RectF = when (frame) {
        FrameStyle.NONE, FrameStyle.CINEMA -> RectF()
        FrameStyle.WHITE, FrameStyle.BLACK -> RectF(4 * u, 4 * u, 4 * u, 4 * u)
        FrameStyle.SQUARE -> {
            val side = max(w, h) + 8 * u
            RectF((side - w) / 2, (side - h) / 2, (side - w) / 2, (side - h) / 2)
        }
        FrameStyle.INSTANT -> RectF(5 * u, 6 * u, 5 * u, 20 * u)
        FrameStyle.FILM_STRIP -> if (w >= h) RectF(2 * u, 12 * u, 2 * u, 12 * u) else RectF(12 * u, 2 * u, 12 * u, 2 * u)
        FrameStyle.MEDIUM_FORMAT -> RectF(5 * u, 5 * u, 5 * u, 5 * u)
        FrameStyle.SLIDE -> {
            val side = max(w, h) + 26 * u
            RectF((side - w) / 2, (side - h) / 2, (side - w) / 2, (side - h) / 2)
        }
    }

    private fun cinemaBar(w: Float, h: Float) = if (w > h * 1.25f) min((h - w / 2.39f) / 2, h * 0.14f).coerceAtLeast(0f) else h * 0.07f

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun innerEdge(canvas: Canvas, area: RectF, u: Float) {
        canvas.drawRect(area, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.35f * u; color = 0x33000000
        })
    }

    private fun edgeText(u: Float, size: Float, color: Int = EDGE_PRINT) = fill(color).apply {
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textSize = size * u
        letterSpacing = 0.08f
    }

    private fun filmStrip(canvas: Canvas, width: Float, height: Float, landscape: Boolean, u: Float, edge: String, number: Int) {
        canvas.save()
        // Em fotos verticais a tira é desenhada deitada e girada, como no filme de verdade.
        val length = if (landscape) width else height
        val across = if (landscape) height else width
        if (!landscape) { canvas.translate(width, 0f); canvas.rotate(90f) }
        val hole = fill(0xFFF4EFE4.toInt())
        val pitch = length / (length / (6.2f * u)).roundToInt()
        var x = pitch / 2
        while (x < length) {
            for (y in floatArrayOf(5.6f * u, across - 5.6f * u)) {
                canvas.drawRoundRect(x - 1.5f * u, y - 2.1f * u, x + 1.5f * u, y + 2.1f * u, 0.7f * u, 0.7f * u, hole)
            }
            x += pitch
        }
        val text = edgeText(u, 2.1f)
        canvas.drawText(edge, 6 * u, 2.5f * u, text)
        canvas.drawText("▷ $number", length * 0.55f, 2.5f * u, text)
        canvas.drawText("${number}A", length * 0.85f, 2.5f * u, text)
        canvas.drawText("SAFETY FILM", length * 0.3f, across - 1.0f * u, text)
        canvas.drawText("▷ ${number + 1}", length * 0.72f, across - 1.0f * u, text)
        canvas.restore()
    }

    /** Borda preta irregular do porta-negativo limado. */
    private fun mediumFormat(canvas: Canvas, area: RectF, u: Float, seed: Int) {
        val random = Random(seed)
        val path = Path().apply { fillType = Path.FillType.EVEN_ODD }
        path.addRect(area.left - 2 * u, area.top - 2 * u, area.right + 2 * u, area.bottom + 2 * u, Path.Direction.CW)
        val inner = Path()
        fun edge(x0: Float, y0: Float, x1: Float, y1: Float, nx: Float, ny: Float, first: Boolean) {
            val steps = 60
            var drift = 0.5f
            for (i in 0 until steps) {
                drift = (drift + random.nextFloat() * 0.3f - 0.15f).coerceIn(0.1f, 0.9f)
                val t = i / steps.toFloat()
                val x = x0 + (x1 - x0) * t + nx * drift * u
                val y = y0 + (y1 - y0) * t + ny * drift * u
                if (first && i == 0) inner.moveTo(x, y) else inner.lineTo(x, y)
            }
        }
        edge(area.left, area.top, area.right, area.top, 0f, 1f, true)
        edge(area.right, area.top, area.right, area.bottom, -1f, 0f, false)
        edge(area.right, area.bottom, area.left, area.bottom, 0f, -1f, false)
        edge(area.left, area.bottom, area.left, area.top, 1f, 0f, false)
        inner.close()
        path.addPath(inner)
        canvas.drawPath(path, fill(0xFF0B0A09.toInt()))
        val text = edgeText(u, 1.9f, 0xFFD9CDB4.toInt())
        canvas.drawText("▸ 6", area.left + 4 * u, area.bottom + 3.4f * u, text)
        canvas.drawText("HX 160", area.right - 14 * u, area.bottom + 3.4f * u, text)
    }

    private fun slide(canvas: Canvas, area: RectF, u: Float, date: LocalDate) {
        val r = 2 * u
        val corners = Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(area, Path.Direction.CW)
            addRoundRect(area, r, r, Path.Direction.CW)
        }
        canvas.drawPath(corners, fill(0xFFE6E0D2.toInt()))
        canvas.drawRoundRect(area, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.6f * u; color = 0x40000000
        })
        val ink = edgeText(u, 2.6f, 0xFFB23A2A.toInt())
        canvas.drawText("HALUVOX", 5 * u, 7.5f * u, ink)
        val stamp = edgeText(u, 2.3f, 0xFF5B5548.toInt()).apply { textAlign = Paint.Align.RIGHT }
        canvas.drawText("%02d.%04d".format(date.monthValue, date.year), canvas.width - 5 * u, canvas.height - 5 * u, stamp)
    }

    // Segmentos a..g de cada dígito, como nos visores de câmera.
    private val SEGMENTS = arrayOf("abcdef", "bc", "abged", "abgcd", "fgbc", "afgcd", "afgedc", "abc", "abcdefg", "abcdfg")

    private fun dateStamp(canvas: Canvas, area: RectF, u: Float, date: LocalDate, frame: FrameStyle) {
        val digitH = 3.4f * u
        val digitW = 1.8f * u
        val gap = 0.8f * u
        val text = "'%02d %d %d".format(date.year % 100, date.monthValue, date.dayOfMonth)
        fun advance(c: Char) = when (c) { ' ' -> digitW * 0.9f; '\'' -> digitW * 0.45f; else -> digitW + gap }
        val bar = if (frame == FrameStyle.CINEMA) cinemaBar(area.width(), area.height()) else 0f
        var x = area.right - 5 * u - text.sumOf { advance(it).toDouble() }.toFloat()
        val top = area.bottom - bar - 5 * u - digitH
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 0.42f * u; strokeCap = Paint.Cap.ROUND
            color = 0xFFFF9A3C.toInt()
            setShadowLayer(1.1f * u, 0f, 0f, 0xFFFF4A10.toInt())
        }
        for (c in text) {
            if (c == '\'') canvas.drawLine(x, top, x - 0.2f * u, top + digitH * 0.22f, paint)
            if (c.isDigit()) {
                val mid = top + digitH / 2
                val bottom = top + digitH
                val right = x + digitW
                val g = 0.3f * u
                for (s in SEGMENTS[c - '0']) when (s) {
                    'a' -> canvas.drawLine(x + g, top, right - g, top, paint)
                    'b' -> canvas.drawLine(right, top + g, right, mid - g, paint)
                    'c' -> canvas.drawLine(right, mid + g, right, bottom - g, paint)
                    'd' -> canvas.drawLine(x + g, bottom, right - g, bottom, paint)
                    'e' -> canvas.drawLine(x, mid + g, x, bottom - g, paint)
                    'f' -> canvas.drawLine(x, top + g, x, mid - g, paint)
                    'g' -> canvas.drawLine(x + g, mid, right - g, mid, paint)
                }
            }
            x += advance(c)
        }
    }
}
