package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

enum class CollageLayout(private val word: Int, val min: Int, val max: Int) {
    CONTACT(R.string.camera_contact_sheet, 2, 24), BOOTH(R.string.collage_booth, 2, 6), DIPTYCH(R.string.collage_diptych, 2, 3), ALBUM(R.string.collage_album, 1, 6), GRID(R.string.grid, 2, 12);

    val label get() = tr(word)
}

/** Página pronta para montar: [width] x [height] em unidades livres e onde vai cada foto. */
class CollagePage(val width: Float, val height: Float, val cells: List<Cell>) {
    class Cell(val box: RectF, val angle: Float = 0f)
}

object Collages {
    private const val FINE = 32f

    /** [ratios] são largura/altura das fotos, na ordem. */
    fun plan(layout: CollageLayout, ratios: List<Float>): CollagePage {
        val n = ratios.size
        return when (layout) {
            CollageLayout.CONTACT -> {
                val columns = if (n <= 4) 2 else if (n <= 9) 3 else 4
                val rows = ceil(n / columns.toFloat()).toInt()
                val w = 36f; val h = 24f; val gap = 2f; val band = 12f
                val width = 6f + columns * w + (columns - 1) * gap
                CollagePage(width, 6f + rows * (h + band), List(n) { i ->
                    val x = 3f + i % columns * (w + gap); val y = 3f + i / columns * (h + band) + band / 2
                    CollagePage.Cell(RectF(x, y, x + w, y + h))
                })
            }
            CollageLayout.BOOTH -> {
                val w = 40f; val h = 32f; val m = 4f
                CollagePage(w + 2 * m, n * (h + m) + m + 9f, List(n) { i -> CollagePage.Cell(RectF(m, m + i * (h + m), m + w, m + i * (h + m) + h)) })
            }
            CollageLayout.DIPTYCH -> {
                // Todas com a mesma altura, sem cortar nada
                val h = 60f; val m = 5f; val gap = 1.6f
                var x = m
                val cells = ratios.map { r -> CollagePage.Cell(RectF(x, m, x + h * r, m + h)).also { x += h * r + gap } }
                CollagePage(x - gap + m, h + 2 * m, cells)
            }
            CollageLayout.ALBUM -> {
                val spots = when (n) {
                    1 -> listOf(floatArrayOf(50f, 62f, 74f))
                    2 -> listOf(floatArrayOf(40f, 38f, 58f), floatArrayOf(60f, 98f, 58f))
                    3 -> listOf(floatArrayOf(33f, 34f, 48f), floatArrayOf(66f, 68f, 50f), floatArrayOf(35f, 104f, 46f))
                    4 -> listOf(floatArrayOf(29f, 36f, 42f), floatArrayOf(71f, 42f, 42f), floatArrayOf(30f, 93f, 42f), floatArrayOf(71f, 99f, 42f))
                    5 -> listOf(floatArrayOf(28f, 28f, 38f), floatArrayOf(71f, 34f, 38f), floatArrayOf(49f, 68f, 38f), floatArrayOf(27f, 106f, 38f), floatArrayOf(72f, 108f, 38f))
                    else -> listOf(floatArrayOf(28f, 26f, 36f), floatArrayOf(71f, 30f, 36f), floatArrayOf(29f, 67f, 36f), floatArrayOf(71f, 72f, 36f), floatArrayOf(28f, 109f, 36f), floatArrayOf(72f, 112f, 36f))
                }
                val tilt = floatArrayOf(-3.2f, 2.4f, 1.6f, -2.1f, -1.4f, 2.8f)
                CollagePage(100f, 136f, spots.take(n).mapIndexed { i, (cx, cy, size) ->
                    val r = ratios[i].coerceIn(0.66f, 1.5f)
                    val w = if (r >= 1) size else size * sqrt(r); val h = if (r >= 1) size / r else size / sqrt(r)
                    CollagePage.Cell(RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), tilt[i])
                })
            }
            CollageLayout.GRID -> {
                val columns = if (n <= 4) 2 else 3
                val gap = 1.2f; val m = 3f; val side = 30f
                val width = 2 * m + columns * side + (columns - 1) * gap
                val rows = ceil(n / columns.toFloat()).toInt()
                CollagePage(width, 2 * m + rows * side + (rows - 1) * gap, List(n) { i ->
                    val row = i / columns
                    val inRow = if (row == rows - 1) n - row * columns else columns
                    // A última linha estica para não deixar buraco
                    val w = (width - 2 * m - (inRow - 1) * gap) / inRow
                    val x = m + i % columns * (w + gap); val y = m + row * (side + gap)
                    CollagePage.Cell(RectF(x, y, x + w, y + side))
                })
            }
        }
    }

    fun render(layout: CollageLayout, photos: List<Bitmap>, side: Int): Bitmap {
        val page = plan(layout, photos.map { it.width / it.height.toFloat() })
        val u = side / max(page.width, page.height)
        val out = Bitmap.createBitmap((page.width * u).roundToInt(), (page.height * u).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(u, u)
        canvas.drawColor(when (layout) { CollageLayout.CONTACT -> 0xFF0B0A09.toInt(); CollageLayout.ALBUM -> 0xFFD8CCB4.toInt(); else -> 0xFFF7F4EC.toInt() })
        if (layout == CollageLayout.ALBUM) paper(canvas, page)
        if (layout == CollageLayout.CONTACT) strips(canvas, page)
        page.cells.zip(photos).forEachIndexed { i, (cell, photo) ->
            canvas.save()
            canvas.rotate(cell.angle, cell.box.centerX(), cell.box.centerY())
            if (layout == CollageLayout.ALBUM) print(canvas, cell.box)
            place(canvas, photo, cell.box)
            if (layout == CollageLayout.ALBUM) corners(canvas, cell.box)
            canvas.restore()
            if (layout == CollageLayout.CONTACT) label(canvas, "${i + 1}", cell.box.left + 1, cell.box.bottom + 5.4f, edge())
        }
        if (layout == CollageLayout.BOOTH) label(canvas, "HALUVOX", page.width / 2, page.height - 4.4f, edge(0xFF8D877C.toInt()).apply { textAlign = Paint.Align.CENTER; letterSpacing = 0.3f })
        out.setHasAlpha(false)
        return out
    }

    private fun place(canvas: Canvas, photo: Bitmap, box: RectF) {
        val scale = max(box.width() / photo.width, box.height() / photo.height)
        val m = Matrix().apply {
            postScale(scale, scale)
            // Retratos cortados preferem manter a parte de cima, onde ficam os rostos
            postTranslate(box.centerX() - photo.width * scale / 2, box.top - (photo.height * scale - box.height()) * 0.38f)
        }
        canvas.save()
        canvas.clipRect(box)
        canvas.drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        canvas.restore()
    }

    /** O Android arredonda a largura das letras muito pequenas: desenha grande e reduz. */
    private fun label(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(1 / FINE, 1 / FINE)
        canvas.drawText(text, 0f, 0f, paint)
        canvas.restore()
    }

    private fun edge(ink: Int = 0xFFE8963A.toInt()) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink; textSize = 2.4f * FINE; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.08f; isSubpixelText = true
    }

    private fun strips(canvas: Canvas, page: CollagePage) {
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDE8DC.toInt() }
        for (row in page.cells.groupBy { it.box.top }.keys) {
            for (y in listOf(row - 3.2f, row + 24f + 1.1f)) {
                var x = 1.5f
                while (x < page.width - 1.5f) { canvas.drawRoundRect(x, y, x + 1.9f, y + 2.1f, 0.45f, 0.45f, hole); x += 4.74f }
            }
            label(canvas, "HALUVOX 400", page.width - 21f, row + 29.4f, edge())
        }
    }

    private fun paper(canvas: Canvas, page: CollagePage) {
        val random = Random(3)
        val fiber = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.12f }
        repeat(900) {
            fiber.color = if (random.nextBoolean()) 0x16FFFFFF else 0x10502F10
            val x = random.nextFloat() * page.width; val y = random.nextFloat() * page.height
            canvas.drawLine(x, y, x + random.nextFloat() * 3 - 1.5f, y + random.nextFloat() * 1.2f - 0.6f, fiber)
        }
    }

    private fun print(canvas: Canvas, box: RectF) = canvas.drawRect(
        box.left - 1.6f, box.top - 1.6f, box.right + 1.6f, box.bottom + 1.6f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFAF7F0.toInt(); setShadowLayer(1.6f, 0.2f, 0.7f, 0x66000000) },
    )

    /** Cantoneiras de papel que seguram a foto na página. */
    private fun corners(canvas: Canvas, box: RectF) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0x2B, 0x26, 0x20) }
        val a = 4.6f; val o = 2f
        for ((x, sx) in listOf(box.left - o to 1f, box.right + o to -1f)) for ((y, sy) in listOf(box.top - o to 1f, box.bottom + o to -1f)) {
            canvas.drawPath(Path().apply { moveTo(x, y); lineTo(x + a * sx, y); lineTo(x, y + a * sy); close() }, p)
        }
    }
}
