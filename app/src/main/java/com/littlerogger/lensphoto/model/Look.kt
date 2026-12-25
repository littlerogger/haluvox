package com.littlerogger.lensphoto.model

import org.json.JSONObject

enum class ParamGroup { ADJUST, EFFECT }

/** Todos os controles deslizantes do editor. O nome do enum é o que fica salvo nas receitas. */
enum class Param(
    val label: String,
    val group: ParamGroup,
    val min: Float = 0f,
    val default: Float = 0f,
) {
    EXPOSURE("Exposição", ParamGroup.ADJUST, min = -1f),
    CONTRAST("Contraste", ParamGroup.ADJUST, min = -1f),
    HIGHLIGHTS("Realces", ParamGroup.ADJUST, min = -1f),
    SHADOWS("Sombras", ParamGroup.ADJUST, min = -1f),
    TEMPERATURE("Temperatura", ParamGroup.ADJUST, min = -1f),
    TINT("Matiz", ParamGroup.ADJUST, min = -1f),
    SATURATION("Saturação", ParamGroup.ADJUST, min = -1f),
    VIBRANCE("Vibração", ParamGroup.ADJUST, min = -1f),
    CLARITY("Claridade", ParamGroup.ADJUST, min = -1f),
    SHARPNESS("Nitidez", ParamGroup.ADJUST, min = -1f),
    FADE("Desbotado", ParamGroup.ADJUST),

    GRAIN("Grão", ParamGroup.EFFECT),
    GRAIN_SIZE("Tamanho do grão", ParamGroup.EFFECT, default = 0.3f),
    HALATION("Halação", ParamGroup.EFFECT),
    BLOOM("Brilho difuso", ParamGroup.EFFECT),
    VIGNETTE("Vinheta", ParamGroup.EFFECT),
    LIGHT_LEAK("Vazamento de luz", ParamGroup.EFFECT),
    ABERRATION("Aberração", ParamGroup.EFFECT),
    DUST("Poeira e riscos", ParamGroup.EFFECT),
}

enum class FrameStyle(val label: String) {
    NONE("Sem moldura"),
    WHITE("Branca"),
    BLACK("Preta"),
    SQUARE("Quadrada"),
    INSTANT("Instantânea"),
    FILM_STRIP("Filme 35mm"),
    MEDIUM_FORMAT("Médio formato"),
    SLIDE("Slide"),
    CINEMA("Cinema"),
}

/** Aparência completa de uma edição: filme + ajustes + efeitos + moldura. Imutável. */
data class Look(
    val lut: String? = null,
    val strength: Float = 1f,
    val values: Map<Param, Float> = emptyMap(),
    val leakStyle: Int = 0,
    val frame: FrameStyle = FrameStyle.NONE,
    val dateStamp: Boolean = false,
) {
    operator fun get(p: Param): Float = values[p] ?: p.default

    fun with(p: Param, v: Float): Look {
        val clamped = v.coerceIn(p.min, 1f)
        return copy(values = if (clamped == p.default) values - p else values + (p to clamped))
    }

    /**
     * Troca o estilo [previous] por [style]. Os ajustes de luz e cor feitos pela pessoa são preservados:
     * o que o estilo anterior somou é descontado antes de somar o novo.
     */
    fun restyled(previous: Look, style: Look): Look {
        val own = Param.entries.filter { it.group == ParamGroup.ADJUST }
        return own.fold(style) { look, p ->
            val v = this[p] - previous[p] + style[p]
            look.with(p, Math.round(v * 1000) / 1000f)
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        lut?.let { put("lut", it) }
        put("strength", strength.toDouble())
        put("values", JSONObject().apply { values.forEach { (p, v) -> put(p.name, v.toDouble()) } })
        put("leak", leakStyle)
        put("frame", frame.name)
        put("date", dateStamp)
    }

    companion object {
        const val LEAK_STYLES = 5

        fun fromJson(o: JSONObject): Look {
            val v = o.optJSONObject("values") ?: JSONObject()
            val base = Look(
                lut = if (o.has("lut")) o.getString("lut") else null,
                strength = o.optDouble("strength", 1.0).toFloat().coerceIn(0f, 1f),
                leakStyle = o.optInt("leak").coerceIn(0, LEAK_STYLES - 1),
                frame = FrameStyle.entries.find { it.name == o.optString("frame") } ?: FrameStyle.NONE,
                dateStamp = o.optBoolean("date"),
            )
            return Param.entries.fold(base) { look, p ->
                if (v.has(p.name)) look.with(p, v.getDouble(p.name).toFloat()) else look
            }
        }
    }
}

/** Atalho para montar receitas: `look("kodak_x", GRAIN to .3f)`. */
fun look(
    lut: String?,
    vararg values: Pair<Param, Float>,
    strength: Float = 1f,
    leakStyle: Int = 0,
    frame: FrameStyle = FrameStyle.NONE,
    dateStamp: Boolean = false,
) = Look(lut, strength, values.toMap(), leakStyle, frame, dateStamp)

/** Recorte normalizado (0..1) sobre a foto já girada e endireitada. */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width get() = right - left
    val height get() = bottom - top

    companion object {
        val FULL = Crop()

        /** Maior recorte centralizado com a proporção [ratio] (largura/altura em pixels) numa foto [photoRatio]. */
        fun centered(ratio: Float, photoRatio: Float): Crop {
            val w = if (ratio >= photoRatio) 1f else ratio / photoRatio
            val h = if (ratio >= photoRatio) photoRatio / ratio else 1f
            return Crop((1 - w) / 2, (1 - h) / 2, (1 + w) / 2, (1 + h) / 2)
        }
    }
}

data class Geometry(
    val quarterTurns: Int = 0,
    val flip: Boolean = false,
    val straighten: Float = 0f,
    val crop: Crop = Crop.FULL,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("turns", quarterTurns); put("flip", flip); put("straighten", straighten.toDouble())
        put("l", crop.left.toDouble()); put("t", crop.top.toDouble())
        put("r", crop.right.toDouble()); put("b", crop.bottom.toDouble())
    }

    companion object {
        fun fromJson(o: JSONObject) = Geometry(
            o.optInt("turns"), o.optBoolean("flip"), o.optDouble("straighten", 0.0).toFloat(),
            Crop(
                o.optDouble("l", 0.0).toFloat(), o.optDouble("t", 0.0).toFloat(),
                o.optDouble("r", 1.0).toFloat(), o.optDouble("b", 1.0).toFloat(),
            ),
        )
    }
}

/** [style] é a receita aplicada por último; serve para trocá-la sem perder os ajustes da pessoa. */
data class EditState(val look: Look = Look(), val geometry: Geometry = Geometry(), val style: Look = Look()) {
    fun toJson(): JSONObject = JSONObject()
        .put("look", look.toJson()).put("geometry", geometry.toJson()).put("style", style.toJson())

    companion object {
        fun fromJson(o: JSONObject) = EditState(
            Look.fromJson(o.getJSONObject("look")), Geometry.fromJson(o.getJSONObject("geometry")), Look.fromJson(o.getJSONObject("style")),
        )
    }
}
