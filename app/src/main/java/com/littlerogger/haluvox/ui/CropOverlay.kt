package com.littlerogger.haluvox.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.model.Crop
import com.littlerogger.haluvox.model.Geometry
import com.littlerogger.haluvox.tr
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val MIN = 0.08f

/** Como coerceIn, mas tolera limites invertidos por erro de arredondamento (coerceIn lançaria exceção). */
private fun clamp(v: Float, low: Float, high: Float) = maxOf(low, minOf(v, high))

/**
 * Move ou redimensiona o recorte. [hx]/[hy] dizem qual borda está presa ao dedo (-1 esquerda/topo, 1 direita/base, 0 nenhuma);
 * ambos 0 movem o recorte inteiro. [ratio] é largura/altura em coordenadas normalizadas, ou null para livre.
 */
internal fun dragCrop(c: Crop, hx: Int, hy: Int, dx: Float, dy: Float, ratio: Float?): Crop {
    if (hx == 0 && hy == 0) {
        val x = clamp(dx, -c.left, 1 - c.right)
        val y = clamp(dy, -c.top, 1 - c.bottom)
        return Crop(c.left + x, c.top + y, c.right + x, c.bottom + y)
    }
    if (ratio == null) {
        return Crop(
            if (hx < 0) clamp(c.left + dx, 0f, c.right - MIN) else c.left,
            if (hy < 0) clamp(c.top + dy, 0f, c.bottom - MIN) else c.top,
            if (hx > 0) minOf(1f, clamp(c.right + dx, c.left + MIN, 1f)) else c.right,
            if (hy > 0) minOf(1f, clamp(c.bottom + dy, c.top + MIN, 1f)) else c.bottom,
        )
    }
    // Proporção travada: a largura comanda e o canto oposto fica parado.
    val sx = if (hx == 0) 1 else hx
    val sy = if (hy == 0) 1 else hy
    val wanted = if (hx != 0) c.width + dx * sx else (c.height + dy * sy) * ratio
    val roomX = if (sx > 0) 1 - c.left else c.right
    val roomY = if (sy > 0) 1 - c.top else c.bottom
    val largest = minOf(roomX, roomY * ratio)
    val w = wanted.coerceIn(minOf(MIN * maxOf(1f, ratio), largest), largest)
    val h = w / ratio
    val left = if (sx > 0) c.left else c.right - w
    val top = if (sy > 0) c.top else c.bottom - h
    return Crop(left, top, left + w, top + h)
}

/** Os cantos sugeridos quando não se sabe onde a folha está. */
internal val LOOSE_SHEET = listOf(0.12f, 0.12f, 0.88f, 0.12f, 0.88f, 0.88f, 0.12f, 0.88f)

/** Leva o canto [i] por [dx],[dy] sem sair da foto; se a figura fosse dobrar, ele fica onde estava. */
internal fun dragCorner(c: List<Float>, i: Int, dx: Float, dy: Float): List<Float> {
    val next = c.toMutableList()
    next[2 * i] = (c[2 * i] + dx).coerceIn(0f, 1f)
    next[2 * i + 1] = (c[2 * i + 1] + dy).coerceIn(0f, 1f)
    return if (Geometry.isSheet(next)) next else c
}

/** Os quatro cantos de uma folha, para arrastar. Uma lupa mostra o que o dedo esconde. */
@Composable
fun SheetOverlay(image: Bitmap, corners: List<Float>, modifier: Modifier, onChange: (List<Float>) -> Unit, onDone: () -> Unit) {
    val current by rememberUpdatedState(corners)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    var held by remember { mutableIntStateOf(-1) }
    val picture = remember(image) { image.asImageBitmap() }
    val colors = Tokens.colors
    Canvas(
        modifier.semantics { contentDescription = tr(R.string.sheet_area) }.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { p ->
                    // Vale o canto mais perto, mesmo que o dedo caia longe: só há quatro.
                    held = (0..3).minBy { i -> hypot(current[2 * i] * size.width - p.x, current[2 * i + 1] * size.height - p.y) }
                },
                onDragEnd = { held = -1; done() },
                onDragCancel = { held = -1; done() },
            ) { event, d ->
                event.consume()
                if (held >= 0) change(dragCorner(current, held, d.x / size.width, d.y / size.height))
            }
        },
    ) {
        val points = List(4) { Offset(corners[2 * it] * size.width, corners[2 * it + 1] * size.height) }
        val shape = Path().apply { points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }
        clipPath(shape, ClipOp.Difference) { drawRect(Color.Black.copy(alpha = 0.6f)) }
        drawPath(shape, Color.White, style = Stroke(1.dp.toPx(), join = StrokeJoin.Round))
        points.forEachIndexed { i, p ->
            drawCircle(colors.accent, (if (i == held) 5 else 9).dp.toPx(), p)
            drawCircle(Color.White, (if (i == held) 5 else 9).dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
        }
        val p = points.getOrNull(held) ?: return@Canvas
        val r = 52.dp.toPx()
        val at = Offset(if (p.x < size.width / 2) size.width - r - 8.dp.toPx() else r + 8.dp.toPx(), r + 8.dp.toPx())
        val span = r / 2.5f
        clipPath(Path().apply { addOval(Rect(at, r)) }) {
            drawRect(Color.Black, at - Offset(r, r), Size(2 * r, 2 * r))
            translate(at.x - p.x * r / span, at.y - p.y * r / span) { scale(r / span, r / span, Offset.Zero) {
                drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                drawPath(shape, colors.accent, style = Stroke(1.dp.toPx() * span / r * 1.5f))
            } }
        }
        drawCircle(Color.White, r, at, style = Stroke(1.5.dp.toPx()))
    }
}

@Composable
fun CropOverlay(crop: Crop, ratio: Float?, modifier: Modifier, onChange: (Crop) -> Unit, onDone: () -> Unit) {
    val current by rememberUpdatedState(crop)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val colors = Tokens.colors
    Canvas(
        modifier.pointerInput(ratio) {
            var hx = 0
            var hy = 0
            var active = false
            detectDragGestures(
                onDragStart = { p ->
                    val reach = 32.dp.toPx()
                    val c = current
                    val l = c.left * size.width; val r = c.right * size.width
                    val t = c.top * size.height; val b = c.bottom * size.height
                    val inX = p.x in l - reach..r + reach
                    val inY = p.y in t - reach..b + reach
                    active = inX && inY
                    hx = if (abs(p.x - l) < reach) -1 else if (abs(p.x - r) < reach) 1 else 0
                    hy = if (abs(p.y - t) < reach) -1 else if (abs(p.y - b) < reach) 1 else 0
                },
                onDragEnd = { if (active) done() },
                onDragCancel = { if (active) done() },
            ) { event, d ->
                event.consume()
                if (active) change(dragCrop(current, hx, hy, d.x / size.width, d.y / size.height, ratio))
            }
        },
    ) {
        val l = crop.left * size.width; val r = crop.right * size.width
        val t = crop.top * size.height; val b = crop.bottom * size.height
        val shade = Color.Black.copy(alpha = 0.6f)
        drawRect(shade, Offset.Zero, Size(size.width, t))
        drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
        drawRect(shade, Offset(0f, t), Size(l, b - t))
        drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        val thin = 1.dp.toPx()
        for (i in 1..2) {
            val x = l + (r - l) * i / 3
            val y = t + (b - t) * i / 3
            drawLine(Color.White.copy(alpha = 0.4f), Offset(x, t), Offset(x, b), thin)
            drawLine(Color.White.copy(alpha = 0.4f), Offset(l, y), Offset(r, y), thin)
        }
        drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(thin))
        val arm = 20.dp.toPx()
        val thick = 2.5.dp.toPx()
        for ((x, sx) in listOf(l to 1f, r to -1f)) for ((y, sy) in listOf(t to 1f, b to -1f)) {
            drawLine(colors.accent, Offset(x, y), Offset(x + arm * sx, y), thick)
            drawLine(colors.accent, Offset(x, y), Offset(x, y + arm * sy), thick)
        }
    }
}
