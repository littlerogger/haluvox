package com.littlerogger.haluvox.model

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** Canais da curva de tons. */
enum class Channel(private val word: Int) {
    ALL(R.string.channel_all), RED(R.string.channel_red), GREEN(R.string.channel_green), BLUE(R.string.channel_blue);

    val label get() = tr(word)
}

/** Curva em cinco pontos de posição fixa (sombras a realces); cada um só sobe ou desce. */
data class Curve(val y: List<Float> = FLAT) {
    /** Interpolação cúbica monótona: passa pelos pontos sem ondular entre eles. */
    fun at(x: Float): Float {
        val n = y.size - 1
        val t = x.coerceIn(0f, 1f) * n
        val i = t.toInt().coerceAtMost(n - 1)
        val f = t - i
        val m0 = slope(i)
        val m1 = slope(i + 1)
        val f2 = f * f
        val f3 = f2 * f
        return ((2 * f3 - 3 * f2 + 1) * y[i] + (f3 - 2 * f2 + f) * m0 + (3 * f2 - 2 * f3) * y[i + 1] + (f3 - f2) * m1).coerceIn(0f, 1f)
    }

    private fun slope(i: Int): Float {
        val before = if (i > 0) y[i] - y[i - 1] else y[1] - y[0]
        val after = if (i < y.size - 1) y[i + 1] - y[i] else before
        if (before * after <= 0f) return 0f
        return 2 * before * after / (before + after)
    }

    fun with(i: Int, v: Float) = Curve(y.mapIndexed { k, old -> if (k == i) v.coerceIn(0f, 1f) else old })

    companion object { val FLAT = listOf(0f, 0.25f, 0.5f, 0.75f, 1f) }
}

/** Famílias de cor; [center] em graus no círculo de matizes. */
enum class Hue(private val word: Int, val center: Float) {
    RED(R.string.hue_red, 0f), ORANGE(R.string.hue_orange, 28f), YELLOW(R.string.hue_yellow, 58f), GREEN(R.string.hue_green, 115f),
    CYAN(R.string.hue_cyan, 180f), BLUE(R.string.hue_blue, 220f), PURPLE(R.string.hue_purple, 268f), MAGENTA(R.string.hue_magenta, 315f);

    val label get() = tr(word)

    companion object {
        /** Peso de cada família em um matiz: as duas vizinhas se misturam e somam 1. */
        fun weights(hue: Float, out: FloatArray) {
            out.fill(0f)
            val all = entries
            for (i in all.indices) {
                val a = all[i].center
                val b = if (i + 1 < all.size) all[i + 1].center else 360f
                if (hue in a..b) {
                    val t = (hue - a) / (b - a)
                    val s = t * t * (3 - 2 * t)
                    out[i] = 1 - s
                    out[(i + 1) % all.size] = s
                    return
                }
            }
        }
    }
}

/** Mudança em uma família de cor, tudo em -1..1. */
data class Band(val hue: Float = 0f, val saturation: Float = 0f, val light: Float = 0f)

/** Curvas e cores separadas: a cor antes de chegar ao filme. */
data class Grade(val curves: Map<Channel, Curve> = emptyMap(), val bands: Map<Hue, Band> = emptyMap()) {
    val isFlat get() = curves.isEmpty() && bands.isEmpty()

    operator fun get(c: Channel) = curves[c] ?: Curve()
    operator fun get(h: Hue) = bands[h] ?: Band()
    fun with(c: Channel, curve: Curve): Grade {
        val flat = curve.y.indices.all { abs(curve.y[it] - Curve.FLAT[it]) < 0.004f }
        return copy(curves = if (flat) curves - c else curves + (c to curve))
    }
    fun with(h: Hue, band: Band) = copy(bands = if (band == Band()) bands - h else bands + (h to band))

    fun toJson(): JSONObject = JSONObject().apply {
        put("curves", JSONObject().apply { curves.forEach { (c, v) -> put(c.name, JSONArray(v.y.map { it.toDouble() })) } })
        put("bands", JSONObject().apply { bands.forEach { (h, b) -> put(h.name, JSONArray(listOf(b.hue.toDouble(), b.saturation.toDouble(), b.light.toDouble()))) } })
    }

    companion object {
        fun fromJson(o: JSONObject): Grade {
            fun list(from: JSONObject?, key: String, size: Int) =
                from?.optJSONArray(key)?.takeIf { it.length() == size }?.let { a -> List(size) { a.getDouble(it).toFloat().coerceIn(-1f, 1f) } }?.takeIf { v -> v.all { it.isFinite() } }
            val curves = o.optJSONObject("curves")
            val bands = o.optJSONObject("bands")
            return Grade(
                Channel.entries.mapNotNull { c -> list(curves, c.name, 5)?.let { c to Curve(it) } }.toMap(),
                Hue.entries.mapNotNull { h -> list(bands, h.name, 3)?.let { h to Band(it[0], it[1], it[2]) } }.toMap(),
            )
        }
    }
}

/** Número lido de um arquivo, sempre dentro do que o app usa: um envelope pode vir estragado ou de outro lugar. */
internal fun JSONObject.number(key: String, default: Float, range: ClosedFloatingPointRange<Float>): Float =
    optDouble(key, default.toDouble()).toFloat().let { if (it.isFinite()) it.coerceIn(range) else default }

/** Pontos em grupos de [group] números; o que sobrar no fim é ignorado. */
private fun JSONArray.numbers(group: Int): List<Float> =
    List(length() - length() % group) { i -> getDouble(i).toFloat().let { if (it.isFinite()) it.coerceIn(-4f, 4f) else 0f } }

/** O que fazer com o que está atrás da pessoa. A ordem é a usada pelo shader. */
enum class BackdropMode(private val word: Int) {
    NONE(R.string.backdrop_same), BLUR(R.string.backdrop_blur), MONO(R.string.group_mono), DARK(R.string.backdrop_dark), FILM(R.string.backdrop_film);

    val label get() = tr(word)
}

data class Backdrop(val mode: BackdropMode = BackdropMode.NONE, val amount: Float = 0.6f, val lut: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("mode", mode.name).put("amount", amount.toDouble()).apply { lut?.let { put("lut", it) } }

    companion object {
        fun fromJson(o: JSONObject) = Backdrop(
            BackdropMode.entries.find { it.name == o.optString("mode") } ?: BackdropMode.NONE,
            o.number("amount", 0.6f, 0f..1f), if (o.has("lut")) o.getString("lut") else null,
        )
    }
}

/** Passada do dedo sobre algo a apagar: pares x,y em 0..1 da foto original e raio em fração do lado maior. */
data class Stroke(val points: List<Float>, val radius: Float) {
    fun toJson(): JSONObject = JSONObject().put("p", JSONArray(points.map { Math.round(it * 10000) / 10000.0 })).put("r", radius.toDouble())

    companion object {
        fun fromJson(o: JSONObject) = Stroke(o.getJSONArray("p").numbers(2), o.number("r", 0.03f, 0.0005f..1f))
    }
}

/**
 * Uma passada de luz do ampliador: trios x, y (0..1 da foto original) e pontos de luz somados ali, negativos para
 * queimar (escurecer) e positivos para segurar (clarear). [radius] é fração do lado maior.
 */
data class Light(val dabs: List<Float>, val radius: Float) {
    fun toJson(): JSONObject = JSONObject().put("d", JSONArray(dabs.map { Math.round(it * 10000) / 10000.0 })).put("r", radius.toDouble())

    companion object {
        /** Até quanto a luz pode somar em um ponto, para cima ou para baixo. */
        const val LIMIT = 2f

        fun fromJson(o: JSONObject) = Light(o.getJSONArray("d").numbers(3), o.number("r", 0.12f, 0.0005f..1f))
    }
}

enum class MarkKind(private val word: Int?, val isText: Boolean) {
    TYPEWRITER(R.string.mark_typewriter, true), HAND(R.string.mark_hand, true), LABEL(R.string.mark_label, true), MONO(R.string.mark_mono, true), SANS(R.string.mark_sans, true),
    TAPE(R.string.mark_tape, false), POSTMARK(R.string.mark_postmark, false), CIRCLE(R.string.mark_circle, false), CROSS(R.string.mark_cross, false),
    ARROW(R.string.mark_arrow, false), STAR(R.string.mark_star, false), HEART(R.string.mark_heart, false), REC(null, false);

    val label get() = word?.let { tr(it) } ?: name
}

/** Texto ou carimbo. Centro em 0..1 da foto pronta, tamanho em fração do lado maior e ângulo em graus. */
data class Mark(
    val id: String, val kind: MarkKind, val text: String = "", val color: Int = 0, val x: Float = 0.5f, val y: Float = 0.5f,
    val size: Float = 0.06f, val angle: Float = 0f,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind.name).put("text", text).put("color", color)
        .put("x", x.toDouble()).put("y", y.toDouble()).put("size", size.toDouble()).put("angle", angle.toDouble())

    companion object {
        fun fromJson(o: JSONObject) = Mark(
            o.getString("id"), MarkKind.entries.find { it.name == o.optString("kind") } ?: MarkKind.SANS, o.optString("text"), o.optInt("color"),
            o.number("x", 0.5f, 0f..1f), o.number("y", 0.5f, 0f..1f), o.number("size", 0.06f, 0.005f..0.6f), o.number("angle", 0f, -36000f..36000f),
        )
    }
}
