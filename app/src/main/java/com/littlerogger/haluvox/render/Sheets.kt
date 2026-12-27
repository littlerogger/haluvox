package com.littlerogger.haluvox.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.ui.geometry.Rect
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Onde uma foto entra na página. [turn] a deita em um quarto de volta; [whole] a mostra inteira em vez de encher o espaço. */
class Spot(val photo: Int, val box: Rect, val turn: Boolean = false, val whole: Boolean = false)

/** Página pronta para montar, medida em unidades livres: [width] x [height], com as fotos entre o fundo e o acabamento. */
class Sheet(val width: Float, val height: Float, val spots: List<Spot>, val under: (Canvas) -> Unit = {}, val over: (Canvas) -> Unit = {}) {
    /** Lado maior, em pixels, com que a foto de [spot] precisa ser aberta quando a página tem [wide] pixels de largura. */
    fun side(spot: Spot, ratio: Float, wide: Int): Int {
        val u = wide / width
        val r = if (spot.turn) 1 / ratio else ratio
        val scale = if (spot.whole) min(spot.box.width / r, spot.box.height) else max(spot.box.width / r, spot.box.height)
        return ceil(scale * max(r, 1f) * u).toInt()
    }

    fun draw(photos: Map<Int, Bitmap>, wide: Int): Bitmap {
        val u = wide / width
        val out = Bitmap.createBitmap(wide, (height * u).roundToInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(u, u)
        canvas.drawColor(Color.WHITE)
        under(canvas)
        val brush = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        for (spot in spots) {
            val photo = photos[spot.photo] ?: continue
            val w = if (spot.turn) photo.height else photo.width; val h = if (spot.turn) photo.width else photo.height
            val fill = max(spot.box.width / w, spot.box.height / h)
            val scale = if (spot.whole) min(spot.box.width / w, spot.box.height / h) else fill
            // Retratos cortados preferem manter a parte de cima, onde ficam os rostos.
            val high = if (spot.turn || spot.whole) 0.5f else 0.38f
            val at = Matrix().apply {
                postTranslate(-photo.width / 2f, -photo.height / 2f)
                if (spot.turn) postRotate(90f)
                postScale(scale, scale)
                postTranslate(spot.box.center.x, spot.box.top + h * scale / 2 - (h * scale - spot.box.height) * high)
            }
            canvas.save()
            canvas.clipRect(spot.box.left, spot.box.top, spot.box.right, spot.box.bottom)
            canvas.drawBitmap(photo, at, brush)
            canvas.restore()
        }
        over(canvas)
        out.setHasAlpha(false)
        return out
    }
}

/** A tira de filme que atravessa as páginas do carrossel. */
enum class Reel(private val word: Int) {
    /** As fotos vêm uma depois da outra e a borda da página corta onde cair, como ao puxar um filme. */
    FLOW(R.string.reel_flow),
    /** Uma foto inteira no meio de cada página; a tira continua por trás. */
    EACH(R.string.reel_each);

    val label get() = tr(word)
}

/** O que sai na folha de 10x15. */
enum class Print(private val word: Int) {
    MARGIN(R.string.print_margin), INSTANTS(R.string.print_instants), CONTACT(R.string.camera_contact_sheet);

    val label get() = tr(word)
}

object Sheets {
    /** Página do Instagram em pé, 4 por 5. */
    const val SLIDE = 1080
    /** O Instagram aceita até 20 páginas. */
    const val MOST_SLIDES = 20
    /** 10 cm em papel fotográfico, a 300 pontos por polegada. */
    const val PAPER = 1200
    const val DPI = 300

    private const val W = 28f
    private const val H = 35f
    /** O filme de 35 mm, em milímetros: a imagem tem 24 de altura e o resto é dos furos. */
    private const val FILM = 35f
    private const val IMAGE = 24f
    private const val GAP = 2f
    private const val PITCH = 4.75f

    /** Carrossel com as fotos de proporção [ratios] (largura/altura), na ordem. */
    fun carousel(ratios: List<Float>, reel: Reel): List<Sheet> {
        // O fotograma acompanha a foto, para não cortar ninguém; só as muito compridas perdem as pontas.
        val wide = ratios.map { IMAGE * it.coerceIn(0.66f, 1.6f) }
        val slides: Int
        val scale: Float
        val lefts: List<Float>
        if (reel == Reel.EACH) {
            slides = ratios.size.coerceIn(2, MOST_SLIDES)
            scale = min(FULL, (W - 1.6f) / wide.max())
            lefts = wide.mapIndexed { i, w -> (i + 0.5f) * W - w * scale / 2 }
        } else {
            val total = wide.sum() + GAP * wide.size
            // A tira cresce ou encolhe um pouco para acabar junto com a última página; o que falta vira ponta de filme.
            fun fit(n: Int) = (n * W / total).coerceIn(TIGHT, FULL)
            fun rest(n: Int) = n * W - total * fit(n)
            slides = (2..MOST_SLIDES).filter { rest(it) >= -0.01f }.minByOrNull(::rest) ?: MOST_SLIDES
            scale = min(fit(slides), slides * W / total)
            var x = (GAP / 2 + rest(slides).coerceAtLeast(0f) / scale * 0.4f) * scale
            lefts = wide.map { w -> x.also { x += (w + GAP) * scale } }
        }
        val top = (H - FILM * scale) / 2
        val frames = lefts.mapIndexed { i, x -> Rect(x, top + (FILM - IMAGE) / 2 * scale, x + wide[i] * scale, top + (FILM + IMAGE) / 2 * scale) }
        return List(slides) { page ->
            val from = page * W
            val spots = frames.mapIndexedNotNull { i, box -> if (box.right > from && box.left < from + W) Spot(i, box.translate(-from, 0f)) else null }
            Sheet(W, H, spots, under = { canvas -> table(canvas); film(canvas, from, top, scale, frames) })
        }
    }

    /** Maior e menor tamanho da tira: com 1,11 ela encosta no alto e embaixo da página. */
    private const val FULL = 1f
    private const val TIGHT = 0.8f

    /** Folhas de 10x15 para as fotos de proporção [ratios]. */
    fun print(ratios: List<Float>, kind: Print): List<Sheet> = when (kind) {
        // A foto inteira, com papel em volta: quem imprime corta um pouco das bordas.
        Print.MARGIN -> ratios.mapIndexed { i, r ->
            val (w, h) = if (r > 1) TALL to NARROW else NARROW to TALL
            val room = Rect(MARGIN, MARGIN, w - MARGIN, h - MARGIN)
            Sheet(w, h, listOf(Spot(i, room, whole = true)))
        }
        // Folha cheia: se sobrar lugar, as primeiras fotos se repetem.
        Print.INSTANTS -> List(ceil(ratios.size / 4f).toInt()) { page ->
            val cards = List(4) { k ->
                val gapX = (NARROW - 2 * CARD_W) / 3; val gapY = (TALL - 2 * CARD_H) / 3
                val x = gapX + k % 2 * (CARD_W + gapX); val y = gapY + k / 2 * (CARD_H + gapY)
                Rect(x, y, x + CARD_W, y + CARD_H)
            }
            val spots = cards.mapIndexed { k, card ->
                val i = (page * 4 + k) % ratios.size
                val side = (CARD_W - SHOT_W) / 2
                Spot(i, Rect(card.left + side, card.top + side * 1.5f, card.left + side + SHOT_W, card.top + side * 1.5f + SHOT_H), turn = ratios[i] > 1.1f)
            }
            Sheet(NARROW, TALL, spots, under = { canvas -> cards.forEach { card(canvas, it) } })
        }
        Print.CONTACT -> listOf(contact(ratios))
    }

    private const val NARROW = 101.6f
    private const val TALL = 152.4f
    private const val MARGIN = 6f
    /** O cartão instantâneo pequeno, um pouco reduzido para caberem quatro na folha. */
    private const val CARD_W = 45f
    private const val CARD_H = 71f
    private const val SHOT_W = 38.4f
    private const val SHOT_H = 51.8f

    /** Tiras de filme lado a lado, do tamanho que melhor enche a folha. */
    private fun contact(ratios: List<Float>): Sheet {
        val n = ratios.size
        class Plan(val columns: Int, val w: Float, val h: Float) {
            val rows = ceil(n / columns.toFloat()).toInt()
            val wide = columns * (36f + GAP) + GAP
            val high = rows * (FILM + 1f) - 1f
            val scale = min((w - 2 * EDGE) / wide, (h - 2 * EDGE) / high)
        }
        val plan = (1..6).flatMap { c -> listOf(Plan(c, NARROW, TALL), Plan(c, TALL, NARROW)) }.maxBy { it.scale }
        val s = plan.scale
        val x0 = (plan.w - plan.wide * s) / 2; val y0 = (plan.h - plan.high * s) / 2
        val tops = List(plan.rows) { y0 + it * (FILM + 1f) * s }
        val frames = List(n) { i -> val x = x0 + (GAP + i % plan.columns * (36f + GAP)) * s; val y = tops[i / plan.columns] + (FILM - IMAGE) / 2 * s; Rect(x, y, x + 36f * s, y + IMAGE * s) }
        return Sheet(plan.w, plan.h, frames.mapIndexed { i, box -> Spot(i, box, whole = ratios[i] < 1.2f) }, under = { canvas ->
            canvas.drawColor(BASE)
            tops.forEachIndexed { row, y -> film(canvas, 0f, y, s, frames.drop(row * plan.columns).take(plan.columns), row * plan.columns, plan.w, bare = true) }
        })
    }

    private const val EDGE = 3f

    // region Desenho

    private const val BASE = 0xFF12100E.toInt()
    private const val INK = 0xFFE8963A.toInt()

    /** A mesa de luz por baixo do filme: igual de ponta a ponta, para as páginas se juntarem sem emenda. */
    private fun table(canvas: Canvas) = canvas.drawRect(0f, 0f, W, H, Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, H, intArrayOf(0xFFEDE9DF.toInt(), 0xFFFBF9F4.toInt(), 0xFFE9E4D9.toInt()), null, Shader.TileMode.CLAMP)
    })

    /**
     * O pedaço do filme que aparece a partir de [from], com os furos e as letras da borda no mesmo passo em todas as páginas.
     * [first] é o número do primeiro fotograma; [bare] pinta os furos em vez de deixar ver a mesa.
     */
    private fun film(canvas: Canvas, from: Float, top: Float, scale: Float, frames: List<Rect>, first: Int = 0, wide: Float = W, bare: Boolean = false) {
        canvas.save()
        canvas.translate(-from, top)
        canvas.scale(scale, scale)
        val left = from / scale; val right = (from + wide) / scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        val holes = generateSequence((left / PITCH).toInt() * PITCH - PITCH) { it + PITCH }.takeWhile { it < right }.flatMap { x ->
            listOf(RectF(x + 1.4f, 2f, x + 3.4f, 4.8f), RectF(x + 1.4f, FILM - 4.8f, x + 3.4f, FILM - 2f))
        }.toList()
        paint.color = BASE
        canvas.drawRect(left, 0f, right, FILM, paint)
        // Através do furo se vê a luz da mesa.
        paint.color = if (bare) 0xFFEDE8DC.toInt() else 0xFFFAF8F2.toInt()
        for (hole in holes) canvas.drawRoundRect(hole, 0.5f, 0.5f, paint)
        canvas.restore()
        frames.forEachIndexed { i, frame ->
            val x = frame.left / scale; val w = frame.width / scale
            if (x > right || x + w < left - 6f) return@forEachIndexed
            letters(canvas, "${first + i + 1}", x + 0.6f, 1.6f)
            letters(canvas, "HALUVOX 400", x + min(w * 0.42f, w - 11f).coerceAtLeast(3f), 1.6f)
            letters(canvas, "▸ ${first + i + 1}A", x + w * 0.5f, FILM - 0.4f)
        }
        canvas.restore()
    }

    /** O Android arredonda a largura das letras muito pequenas: desenha grande e reduz. */
    private fun letters(canvas: Canvas, text: String, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(1 / FINE, 1 / FINE)
        canvas.drawText(text, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK; textSize = 1.5f * FINE; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); letterSpacing = 0.06f; isSubpixelText = true
        })
        canvas.restore()
    }

    private const val FINE = 40f

    /** O cartão branco e as marcas de onde cortar. */
    private fun card(canvas: Canvas, card: Rect) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF8F5EE.toInt() }
        canvas.drawRect(card.left, card.top, card.right, card.bottom, paint)
        paint.color = 0xFF9A958C.toInt(); paint.strokeWidth = 0.15f
        for (x in listOf(card.left, card.right)) for ((y, d) in listOf(card.top to -1f, card.bottom to 1f)) canvas.drawLine(x, y + 0.4f * d, x, y + 2.2f * d, paint)
        for (y in listOf(card.top, card.bottom)) for ((x, d) in listOf(card.left to -1f, card.right to 1f)) canvas.drawLine(x + 0.4f * d, y, x + 2.2f * d, y, paint)
    }

    // endregion
}
