package com.littlerogger.lensphoto.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.littlerogger.lensphoto.R
import com.littlerogger.lensphoto.model.Mark
import com.littlerogger.lensphoto.model.MarkKind
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Textos e carimbos por cima da foto pronta. O mesmo desenho serve para a tela e para a exportação. */
class Marks(context: Context) {
    private val typewriter = context.resources.getFont(R.font.special_elite)
    private val hand = context.resources.getFont(R.font.reenie_beanie)
    private val mono = Typeface.create(context.resources.getFont(R.font.jetbrains_mono), Typeface.BOLD)
    private val sans = Typeface.create(context.resources.getFont(R.font.inter), Typeface.BOLD)

    fun draw(canvas: Canvas, marks: List<Mark>, width: Float, height: Float, date: LocalDate) {
        for (m in marks) {
            canvas.save()
            canvas.translate(m.x * width, m.y * height)
            canvas.rotate(m.angle)
            mark(canvas, m, m.size * max(width, height), date)
            canvas.restore()
        }
    }

    /** Metade da largura e da altura ocupadas pela marca, em fração do lado maior: serve para acertar o toque. */
    fun reach(m: Mark): Pair<Float, Float> {
        if (!m.kind.isText) return when (m.kind) {
            MarkKind.TAPE -> 2.2f to 0.6f
            MarkKind.POSTMARK -> 1.85f to 1.1f
            MarkKind.REC -> 1.5f to 0.6f
            else -> 1.1f to 1.1f
        }.let { (x, y) -> m.size * x to m.size * y }
        val p = textPaint(m, 100f)
        val lines = (if (m.kind == MarkKind.LABEL) m.text.uppercase() else m.text).lines() // a etiqueta sai em maiúsculas
        return m.size * (lines.maxOf { p.measureText(it) } / 200f + (if (m.kind == MarkKind.LABEL) 0.5f else 0.4f)) to m.size * (lines.size * 0.65f + 0.3f)
    }

    private fun textPaint(m: Mark, size: Float) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size
        textAlign = Paint.Align.CENTER
        color = m.color
        typeface = when (m.kind) {
            MarkKind.HAND -> hand.also { textSize = size * 1.5f }
            MarkKind.TYPEWRITER -> typewriter
            MarkKind.SANS -> sans
            MarkKind.LABEL -> sans.also { letterSpacing = 0.16f }
            else -> mono
        }
    }

    /** [s] é o corpo da letra, ou o raio do carimbo, em pixels. */
    private fun mark(canvas: Canvas, m: Mark, s: Float, date: LocalDate) {
        if (m.kind.isText) return text(canvas, m, s)
        val pencil = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = m.color; style = Paint.Style.STROKE; strokeWidth = s * 0.11f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; alpha = 225
        }
        when (m.kind) {
            MarkKind.CIRCLE -> for (turn in 0..1) canvas.drawPath(loop(s, turn), pencil)
            MarkKind.CROSS -> {
                canvas.drawPath(sketch(-0.8f, -0.75f, 0.78f, 0.8f, 0.08f, s), pencil)
                canvas.drawPath(sketch(0.76f, -0.8f, -0.8f, 0.74f, -0.06f, s), pencil)
            }
            MarkKind.ARROW -> {
                canvas.drawPath(sketch(-1f, 0.35f, 0.9f, -0.1f, -0.28f, s), pencil)
                canvas.drawPath(sketch(0.9f, -0.1f, 0.42f, -0.52f, 0.02f, s), pencil)
                canvas.drawPath(sketch(0.9f, -0.1f, 0.48f, 0.34f, -0.02f, s), pencil)
            }
            MarkKind.TAPE -> tape(canvas, m, s)
            MarkKind.POSTMARK -> postmark(canvas, m, s, date)
            MarkKind.STAR -> canvas.drawPath(star(s), sticker(canvas, star(s), m, s))
            MarkKind.HEART -> canvas.drawPath(heart(s), sticker(canvas, heart(s), m, s))
            else -> {
                val p = textPaint(m.copy(color = Color.WHITE), s).apply { setShadowLayer(s * 0.08f, 0f, 0f, 0x99000000.toInt()); textAlign = Paint.Align.LEFT }
                canvas.drawCircle(-s * 0.95f, 0f, s * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color })
                canvas.drawText("REC", -s * 0.45f, s * 0.36f, p)
            }
        }
    }

    private fun text(canvas: Canvas, m: Mark, s: Float) {
        val lines = m.text.lines()
        val step = s * 1.25f
        val top = -step * (lines.size - 1) / 2
        val p = textPaint(m, s)
        lines.forEachIndexed { i, line ->
            val base = top + i * step
            if (m.kind == MarkKind.LABEL && line.isNotBlank()) {
                // Fita de rotuladora: plástico colorido com letras brancas em relevo
                val half = p.measureText(line.uppercase()) / 2 + s * 0.45f
                val box = RectF(-half, base - s * 0.72f, half, base + s * 0.62f)
                canvas.drawRoundRect(box, s * 0.06f, s * 0.06f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; setShadowLayer(s * 0.12f, 0f, s * 0.05f, 0x66000000) })
                canvas.drawRect(box.left, box.top, box.right, box.top + s * 0.07f, Paint().apply { color = 0x33FFFFFF })
                val letters = Paint(p).apply { color = 0xFFF7F4EC.toInt(); setShadowLayer(s * 0.03f, 0f, -s * 0.03f, 0x88000000.toInt()) }
                canvas.drawText(line.uppercase(), 0f, base + s * 0.33f, letters)
            } else canvas.drawText(line, 0f, base + s * 0.34f, p)
        }
    }

    private fun loop(s: Float, turn: Int) = Path().apply {
        val start = -1.9 + turn * 0.5
        for (i in 0..40) {
            val a = start + i / 40.0 * 2 * PI * 0.94
            val r = s * (1f + 0.035f * sin(a * 2 + turn * 1.7).toFloat() + turn * 0.05f - 0.03f * i / 40f)
            val x = (r * cos(a)).toFloat(); val y = (r * 0.92 * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
    }

    private fun sketch(x0: Float, y0: Float, x1: Float, y1: Float, bend: Float, s: Float) = Path().apply {
        moveTo(x0 * s, y0 * s)
        quadTo(((x0 + x1) / 2 - (y1 - y0) * bend) * s, ((y0 + y1) / 2 + (x1 - x0) * bend) * s, x1 * s, y1 * s)
    }

    private fun tape(canvas: Canvas, m: Mark, s: Float) {
        val random = Random(m.id.hashCode())
        val path = Path()
        val w = s * 2.1f; val h = s * 0.5f
        path.moveTo(-w, -h)
        path.lineTo(w, -h)
        for (i in 1..8) path.lineTo(w + (if (i % 2 == 1) s * 0.09f else 0f) * (0.5f + random.nextFloat()), -h + 2 * h * i / 8)
        path.lineTo(-w, h)
        for (i in 1..8) path.lineTo(-w - (if (i % 2 == 1) s * 0.09f else 0f) * (0.5f + random.nextFloat()), h - 2 * h * i / 8)
        path.close()
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; alpha = 205; setShadowLayer(s * 0.1f, 0f, s * 0.04f, 0x40000000) })
        canvas.save()
        canvas.clipPath(path)
        val fiber = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = s * 0.018f }
        repeat(46) {
            fiber.color = if (random.nextBoolean()) 0x1AFFFFFF else 0x12000000
            val x = -w + 2 * w * random.nextFloat()
            canvas.drawLine(x, -h, x + s * 0.05f, h, fiber)
        }
        canvas.restore()
    }

    private fun postmark(canvas: Canvas, m: Mark, s: Float, date: LocalDate) {
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; alpha = 215; style = Paint.Style.STROKE; strokeWidth = s * 0.05f }
        canvas.translate(-s * 0.775f, 0f) // as ondas ficam à direita: centraliza o conjunto
        canvas.drawCircle(0f, 0f, s, ink)
        canvas.drawCircle(0f, 0f, s * 0.62f, Paint(ink).apply { strokeWidth = s * 0.03f })
        val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color; alpha = 215; typeface = mono; textAlign = Paint.Align.CENTER; textSize = s * 0.25f; letterSpacing = 0.12f }
        val place = m.text.ifBlank { "HALUVOX" }.uppercase().take(16)
        canvas.drawTextOnPath(place, Path().apply { addArc(RectF(-s * 0.72f, -s * 0.72f, s * 0.72f, s * 0.72f), 180f, 180f) }, 0f, 0f, letters)
        canvas.drawText("%02d.%02d".format(date.dayOfMonth, date.monthValue), 0f, s * 0.02f, letters.apply { textSize = s * 0.32f; letterSpacing = 0f })
        canvas.drawText("${date.year}", 0f, s * 0.34f, letters)
        for (i in 0..3) {
            val y = (-0.45f + 0.3f * i) * s
            canvas.drawPath(Path().apply {
                moveTo(s * 1.05f, y)
                for (k in 1..24) lineTo(s * (1.05f + 1.5f * k / 24), y + s * 0.07f * sin(k / 24.0 * 4 * PI).toFloat())
            }, ink)
        }
    }

    /** Contorno branco e sombra de adesivo; devolve a tinta do miolo. */
    private fun sticker(canvas: Canvas, shape: Path, m: Mark, s: Float): Paint {
        canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFBF8F1.toInt(); style = Paint.Style.FILL_AND_STROKE; strokeWidth = s * 0.24f; strokeJoin = Paint.Join.ROUND
            setShadowLayer(s * 0.12f, 0f, s * 0.05f, 0x66000000)
        })
        return Paint(Paint.ANTI_ALIAS_FLAG).apply { color = m.color }
    }

    private fun star(s: Float) = Path().apply {
        for (i in 0 until 10) {
            val r = if (i % 2 == 0) s else s * 0.45f
            val a = -PI / 2 + i * PI / 5
            val x = (r * cos(a)).toFloat(); val y = (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun heart(s: Float) = Path().apply {
        moveTo(0f, s * 0.9f)
        cubicTo(-s * 1.5f, -s * 0.1f, -s * 0.8f, -s * 1.1f, 0f, -s * 0.35f)
        cubicTo(s * 0.8f, -s * 1.1f, s * 1.5f, -s * 0.1f, 0f, s * 0.9f)
        close()
    }

    companion object {
        /** Tintas oferecidas: papel, tinta preta, lápis de cera vermelho, âmbar, azul de carimbo e verde. */
        val INKS = listOf(0xFFF7F4EC, 0xFF1A1917, 0xFFC2362B, 0xFFE07A3A, 0xFF2F4E8C, 0xFF3F6B4F).map { it.toInt() }
        /** Papel sobre fundo escuro, tinta preta sobre fundo claro (moldura branca, céu). */
        fun contrast(photo: Bitmap, x: Float, y: Float): Int {
            var sum = 0f
            val spots = 9
            for (i in 0 until spots) {
                val px = ((x - 0.12f + 0.24f * i / (spots - 1)) * photo.width).toInt().coerceIn(0, photo.width - 1)
                sum += Color.luminance(photo.getPixel(px, (y * photo.height).toInt().coerceIn(0, photo.height - 1)))
            }
            return if (sum / spots > 0.35f) INKS[1] else INKS[0]
        }

        fun ink(kind: MarkKind) = when (kind) {
            MarkKind.CIRCLE, MarkKind.CROSS, MarkKind.ARROW, MarkKind.HEART, MarkKind.REC -> INKS[2]
            MarkKind.STAR -> INKS[3]
            MarkKind.POSTMARK -> INKS[4]
            MarkKind.TAPE -> 0xFFE3D3A5.toInt()
            MarkKind.LABEL -> INKS[1]
            else -> INKS[0]
        }
    }
}
