package com.littlerogger.haluvox.model

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.tr
import org.json.JSONArray
import org.json.JSONObject
import kotlin.random.Random
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/** FILM: como o filme age na foto; não é ajuste nem defeito, e fica quando eles são zerados. */
enum class ParamGroup { ADJUST, EFFECT, FILM }

/** Todos os controles deslizantes do editor. O nome do enum é o que fica salvo nas receitas. */
enum class Param(
    private val word: Int,
    val group: ParamGroup,
    val min: Float = 0f,
    val default: Float = 0f,
) {
    EXPOSURE(R.string.param_exposure, ParamGroup.ADJUST, min = -1f),
    CONTRAST(R.string.param_contrast, ParamGroup.ADJUST, min = -1f),
    HIGHLIGHTS(R.string.param_highlights, ParamGroup.ADJUST, min = -1f),
    SHADOWS(R.string.param_shadows, ParamGroup.ADJUST, min = -1f),
    TEMPERATURE(R.string.param_temperature, ParamGroup.ADJUST, min = -1f),
    TINT(R.string.param_tint, ParamGroup.ADJUST, min = -1f),
    SATURATION(R.string.param_saturation, ParamGroup.ADJUST, min = -1f),
    VIBRANCE(R.string.param_vibrance, ParamGroup.ADJUST, min = -1f),
    CLARITY(R.string.param_clarity, ParamGroup.ADJUST, min = -1f),
    SHARPNESS(R.string.param_sharpness, ParamGroup.ADJUST, min = -1f),
    FADE(R.string.param_fade, ParamGroup.ADJUST),

    GRAIN(R.string.param_grain, ParamGroup.EFFECT),
    GRAIN_SIZE(R.string.param_grain_size, ParamGroup.EFFECT, default = 0.3f),
    HALATION(R.string.param_halation, ParamGroup.EFFECT),
    BLOOM(R.string.param_bloom, ParamGroup.EFFECT),
    VIGNETTE(R.string.param_vignette, ParamGroup.EFFECT),
    LIGHT_LEAK(R.string.param_light_leak, ParamGroup.EFFECT),
    ABERRATION(R.string.param_aberration, ParamGroup.EFFECT),
    DUST(R.string.param_dust, ParamGroup.EFFECT),
    EXPIRED(R.string.param_expired, ParamGroup.EFFECT),
    BURN(R.string.param_burn, ParamGroup.EFFECT),
    PAPER(R.string.param_paper, ParamGroup.EFFECT),
    VHS(R.string.param_vhs, ParamGroup.EFFECT),

    /** Quanto a pele fica protegida do filme. */
    SKIN(R.string.param_skin, ParamGroup.FILM);

    val label get() = tr(word)
}

/** Desenhos de vazamento de luz, na ordem usada pelo shader. */
val LEAKS = listOf(R.string.leak_side, R.string.leak_corner, R.string.leak_bottom, R.string.leak_band, R.string.leak_double, R.string.leak_end, R.string.leak_prism, R.string.leak_flash, R.string.leak_haze)

enum class FrameStyle(private val word: Int) {
    NONE(R.string.frame_none),
    WHITE(R.string.frame_white),
    BLACK(R.string.frame_black),
    SQUARE(R.string.frame_square),
    INSTANT(R.string.frame_instant),
    FILM_STRIP(R.string.frame_strip),
    MEDIUM_FORMAT(R.string.frame_medium),
    SLIDE(R.string.frame_slide),
    CINEMA(R.string.frame_cinema);

    val label get() = tr(word)
}

/**
 * Filtro colorido rosqueado na lente, só para filme preto e branco. Os pesos dizem quanto cada cor da cena clareia o
 * negativo e somam 1: um cinza continua no mesmo tom. O azul negativo do vermelho e do laranja compensa as cores do
 * sRGB, menos puras que as da cena.
 */
enum class Glass(private val word: Int, val red: Float, val green: Float, val blue: Float, val color: Long) {
    NONE(R.string.glass_none, 0f, 0f, 0f, 0),
    YELLOW(R.string.glass_yellow, 0.36f, 0.62f, 0.02f, 0xFFE8C22E),
    ORANGE(R.string.glass_orange, 0.68f, 0.40f, -0.08f, 0xFFE8842A),
    RED(R.string.glass_red, 1.06f, 0.08f, -0.14f, 0xFFD0342C),
    GREEN(R.string.glass_green, 0.10f, 0.86f, 0.04f, 0xFF4E9A4A);

    val label get() = tr(word)
}

/** Aparência completa de uma edição: filme + ajustes + efeitos + moldura. Imutável. */
data class Look(
    val lut: String? = null,
    val strength: Float = 1f,
    val values: Map<Param, Float> = emptyMap(),
    val leakStyle: Int = 0,
    val frame: FrameStyle = FrameStyle.NONE,
    val dateStamp: Boolean = false,
    /** Segundo filme e quanto dele entra na mistura (0..1). */
    val lut2: String? = null,
    val mix: Float = 0.5f,
    val grade: Grade = Grade(),
    val backdrop: Backdrop = Backdrop(),
    val glass: Glass = Glass.NONE,
) {
    operator fun get(p: Param): Float = values[p] ?: p.default

    /** Só há do que proteger a pele com um filme na câmera. */
    val guardsSkin get() = lut != null && this[Param.SKIN] > 0f

    /** O visual depende de saber quem está na foto. */
    val seeksPeople get() = backdrop.mode != BackdropMode.NONE || guardsSkin

    /** A pele entra protegida junto com o primeiro filme, se [on]; daí em diante vale o que a pessoa deixar. */
    fun shielded(before: Look, on: Boolean): Look = when {
        lut == null -> with(Param.SKIN, 0f)
        on && before.lut == null && this[Param.SKIN] == 0f -> with(Param.SKIN, SHIELD)
        else -> this
    }

    fun with(p: Param, v: Float): Look {
        val clamped = v.coerceIn(p.min, 1f)
        return copy(values = if (clamped == p.default) values - p else values + (p to clamped))
    }

    /**
     * Põe [film] na câmera com o corpo dele. [before] é o corpo do filme que estava: o que a pessoa mudou à mão
     * (ou veio de uma câmera pronta) continua como está.
     */
    fun loaded(film: Film?, variant: Variant?, before: Map<Param, Float>): Look {
        val chosen = variant ?: film?.normal
        val body = if (film == null || chosen == null) emptyMap() else film.body(chosen)
        val next = copy(lut = chosen?.lut, strength = film?.defaultStrength ?: 1f, lut2 = null).onLens(film)
        return Film.BODY.fold(next) { l, p -> if (this[p] == (before[p] ?: p.default)) l.with(p, body[p] ?: p.default) else l }
    }

    /** O vidro só existe para filme preto e branco: com outro [film] ele sai da lente, em vez de voltar mais tarde sem aviso. */
    fun onLens(film: Film?): Look = if (glass == Glass.NONE || film?.mono == true) this else copy(glass = Glass.NONE)

    /**
     * Troca o estilo [previous] por [style]. Os ajustes de luz e cor feitos pela pessoa são preservados:
     * o que o estilo anterior somou é descontado antes de somar o novo. O que ela zerou não leva nada adiante.
     */
    fun restyled(previous: Look, style: Look): Look {
        val own = Param.entries.filter { it.group == ParamGroup.ADJUST }
        val base = style.copy(
            grade = if (grade != previous.grade && !grade.isFlat) grade else style.grade,
            backdrop = if (backdrop != previous.backdrop && backdrop.mode != BackdropMode.NONE) backdrop else style.backdrop,
            glass = if (glass != previous.glass && glass != Glass.NONE) glass else style.glass,
        ).with(Param.SKIN, if (this[Param.SKIN] != previous[Param.SKIN]) this[Param.SKIN] else style[Param.SKIN])
        return own.fold(base) { look, p ->
            val v = if (this[p] == p.default) style[p] else this[p] - previous[p] + style[p]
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
        lut2?.let { put("lut2", it); put("mix", mix.toDouble()) }
        if (grade != Grade()) put("grade", grade.toJson())
        if (backdrop != Backdrop()) put("backdrop", backdrop.toJson())
        if (glass != Glass.NONE) put("glass", glass.name)
    }

    companion object {
        val LEAK_STYLES = LEAKS.size
        /** Proteção da pele quando ela liga sozinha: sobra um pouco da cor do filme. */
        const val SHIELD = 0.85f

        fun fromJson(o: JSONObject): Look {
            val v = o.optJSONObject("values") ?: JSONObject()
            val base = Look(
                lut = if (o.has("lut")) o.getString("lut") else null,
                strength = o.number("strength", 1f, 0f..1f),
                leakStyle = o.optInt("leak").coerceIn(0, LEAK_STYLES - 1),
                frame = FrameStyle.entries.find { it.name == o.optString("frame") } ?: FrameStyle.NONE,
                dateStamp = o.optBoolean("date"),
                lut2 = if (o.has("lut2")) o.getString("lut2") else null,
                mix = o.number("mix", 0.5f, 0f..1f),
                grade = o.optJSONObject("grade")?.let(Grade::fromJson) ?: Grade(),
                backdrop = o.optJSONObject("backdrop")?.let(Backdrop::fromJson) ?: Backdrop(),
                glass = Glass.entries.find { it.name == o.optString("glass") } ?: Glass.NONE,
            )
            return Param.entries.fold(base) { look, p ->
                if (v.has(p.name)) look.with(p, v.number(p.name, p.default, p.min..1f)) else look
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
        /** Menos que isto não é um corte, é um arquivo estragado. */
        const val SMALLEST = 0.005f

        /** Maior recorte centralizado com a proporção [ratio] (largura/altura em pixels) numa foto [photoRatio]. */
        fun centered(ratio: Float, photoRatio: Float): Crop {
            val w = if (ratio >= photoRatio) 1f else ratio / photoRatio
            val h = if (ratio >= photoRatio) photoRatio / ratio else 1f
            return Crop((1 - w) / 2, (1 - h) / 2, (1 + w) / 2, (1 + h) / 2)
        }
    }
}

/** [sheet]: os cantos de uma foto de papel que foi fotografada, em pares x,y de 0 a 1, no sentido do relógio a partir do alto à esquerda. */
data class Geometry(
    val quarterTurns: Int = 0,
    val flip: Boolean = false,
    val straighten: Float = 0f,
    val crop: Crop = Crop.FULL,
    val sheet: List<Float>? = null,
) {
    /** Tamanho de uma foto [w] x [h] antes de girar e cortar: o da folha já endireitada, se houver uma. */
    fun base(w: Int, h: Int): Pair<Int, Int> {
        val s = sheet ?: return w to h
        fun side(a: Int, b: Int) = hypot((s[2 * a] - s[2 * b]) * w, (s[2 * a + 1] - s[2 * b + 1]) * h)
        return max(side(0, 1), side(3, 2)).roundToInt().coerceAtLeast(1) to max(side(0, 3), side(1, 2)).roundToInt().coerceAtLeast(1)
    }

    fun toJson(): JSONObject = JSONObject().apply {
        sheet?.let { put("sheet", JSONArray(it.map(Float::toDouble))) }
        put("turns", quarterTurns); put("flip", flip); put("straighten", straighten.toDouble())
        put("l", crop.left.toDouble()); put("t", crop.top.toDouble())
        put("r", crop.right.toDouble()); put("b", crop.bottom.toDouble())
    }

    companion object {
        /** Quatro cantos dentro da foto que formam uma figura sem dobras e com alguma área. */
        fun isSheet(c: List<Float>): Boolean {
            if (c.size != 8 || c.any { it !in 0f..1f }) return false
            return (0..3).all { i ->
                val (x, y) = c[2 * i] to c[2 * i + 1]; val (u, v) = c[2 * ((i + 1) % 4)] to c[2 * ((i + 1) % 4) + 1]; val (p, q) = c[2 * ((i + 2) % 4)] to c[2 * ((i + 2) % 4) + 1]
                (u - x) * (q - v) - (v - y) * (p - u) > 0.002f
            }
        }

        fun fromJson(o: JSONObject): Geometry {
            val crop = Crop(o.number("l", 0f, 0f..1f), o.number("t", 0f, 0f..1f), o.number("r", 1f, 0f..1f), o.number("b", 1f, 0f..1f))
            return Geometry(
                o.optInt("turns").mod(4), o.optBoolean("flip"), o.number("straighten", 0f, -45f..45f),
                if (crop.width >= Crop.SMALLEST && crop.height >= Crop.SMALLEST) crop else Crop.FULL,
                o.optJSONArray("sheet")?.let { a -> List(a.length()) { a.optDouble(it, -1.0).toFloat() } }?.takeIf(::isSheet),
            )
        }
    }
}

/**
 * O acaso de cada negativo: onde caem a poeira, a luz que vaza, as manchas e os vincos. [turns] conta quantas vezes a
 * pessoa pediu outro desenho de um efeito. Base zero é o desenho fixo das edições feitas até a versão 3.0.
 */
data class Chance(val base: Int = 0, val turns: Map<Param, Int> = emptyMap()) {
    fun seed(p: Param) = base + 1009 * (turns[p] ?: 0)
    fun turned(p: Param) = copy(turns = turns + (p to (turns[p] ?: 0) + 1))

    fun toJson(): JSONObject = JSONObject().put("base", base).put("turns", JSONObject().apply { turns.forEach { (p, n) -> put(p.name, n) } })

    companion object {
        /** Efeitos com desenho próprio, que dá para sortear de novo. */
        val DRAWN = setOf(Param.LIGHT_LEAK, Param.DUST, Param.EXPIRED, Param.BURN, Param.PAPER)
        fun random() = Chance(Random.nextInt(1, 9000))
        fun fromJson(o: JSONObject): Chance {
            val t = o.optJSONObject("turns") ?: JSONObject()
            return Chance(o.optInt("base"), Param.entries.filter { t.has(it.name) }.associateWith { t.getInt(it.name) })
        }
    }
}

/**
 * [style] é a receita aplicada por último; serve para trocá-la sem perder os ajustes da pessoa.
 * [erased] e [lights] ficam nas coordenadas da foto original e [marks] nas da foto pronta, já com moldura.
 */
data class EditState(
    val look: Look = Look(), val geometry: Geometry = Geometry(), val style: Look = Look(),
    val erased: List<Stroke> = emptyList(), val marks: List<Mark> = emptyList(),
    val lights: List<Light> = emptyList(), val chance: Chance = Chance(), val restored: Restored? = null, val lens: Lens? = null,
) {
    /** O nome da foto [path] para o apagador: o fundo imaginado muda se os riscos em volta foram consertados. */
    fun negative(path: String) = if (restored?.mend == true) "$path#consertada" else path

    /** Nada foi feito nesta foto. */
    val isBlank get() = copy(chance = Chance()) == EditState()

    fun toJson(): JSONObject = JSONObject()
        .put("look", look.toJson()).put("geometry", geometry.toJson()).put("style", style.toJson())
        .put("erased", JSONArray(erased.map { it.toJson() })).put("marks", JSONArray(marks.map { it.toJson() }))
        .put("lights", JSONArray(lights.map { it.toJson() })).put("chance", chance.toJson())
        .apply { restored?.let { put("restored", it.toJson()) }; lens?.let { put("lens", it.toJson()) } }

    companion object {
        fun fromJson(o: JSONObject) = EditState(
            Look.fromJson(o.getJSONObject("look")), Geometry.fromJson(o.getJSONObject("geometry")), Look.fromJson(o.getJSONObject("style")),
            o.optJSONArray("erased").objects(Stroke::fromJson), o.optJSONArray("marks").objects(Mark::fromJson),
            o.optJSONArray("lights").objects(Light::fromJson), o.optJSONObject("chance")?.let(Chance::fromJson) ?: Chance(),
            o.optJSONObject("restored")?.let(Restored::fromJson), o.optJSONObject("lens")?.let(Lens::fromJson),
        )
    }
}

internal fun <T> JSONArray?.objects(parse: (JSONObject) -> T): List<T> = if (this == null) emptyList() else List(length()) { parse(getJSONObject(it)) }
