package com.littlerogger.haluvox.smart

import com.littlerogger.haluvox.model.Cameras
import com.littlerogger.haluvox.model.Film
import com.littlerogger.haluvox.model.FilmCatalog
import com.littlerogger.haluvox.model.Look
import com.littlerogger.haluvox.model.LutStats
import com.littlerogger.haluvox.model.Mood
import com.littlerogger.haluvox.model.Scene
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sqrt

class Suggestion(val id: String, private val name: () -> String, val look: Look) {
    val title get() = name()
}

/** O que a pessoa pediu: climas e cenas reconhecidos no texto ou nos botões. */
data class Wish(val moods: Set<Mood> = emptySet(), val scenes: Set<Scene> = emptySet(), val film: String? = null) {
    val isEmpty get() = moods.isEmpty() && scenes.isEmpty() && film == null
}

/**
 * Escolhe filmes e câmeras para a foto. Combina três coisas: indicações por tipo de cena (conhecimento de fotografia),
 * as medidas da foto e as medidas de cada LUT, para que todo o catálogo possa ser sugerido. O que a pessoa costuma salvar
 * ([Taste]) puxa um pouco para cima os filmes dela e os parecidos, sem calar a cena.
 */
class Recommender(private val catalog: FilmCatalog) {
    private val mean: LutStats
    private val deviation: LutStats

    init {
        val all = catalog.films.map { it.normal.stats }
        fun avg(f: (LutStats) -> Float) = all.map(f).average().toFloat()
        mean = LutStats(avg { it.warmth }, avg { it.contrast }, avg { it.saturation }, avg { it.fade }, avg { it.brightness })
        fun dev(m: Float, f: (LutStats) -> Float) = sqrt(avg { (f(it) - m) * (f(it) - m) }).coerceAtLeast(1e-3f)
        deviation = LutStats(
            dev(mean.warmth) { it.warmth }, dev(mean.contrast) { it.contrast }, dev(mean.saturation) { it.saturation },
            dev(mean.fade) { it.fade }, dev(mean.brightness) { it.brightness },
        )
    }

    fun suggest(photo: PhotoStats, detected: Map<Scene, Float>, wish: Wish = Wish(), limit: Int = 12, taste: Taste = Taste()): List<Suggestion> {
        val liked = taste.weights.keys.mapNotNull(catalog::byId).associateWith { taste.share(it.id) }
        // Preto e branco só sobe a pedido, a não ser para quem já revela muito assim.
        val greys = taste.weights.keys.filter { id -> catalog.byId(id)?.mono ?: Cameras.all.any { "camera_${it.id}" == id && Mood.MONO in it.moods } }
        val shy = (1 - 2 * greys.map(taste::share).sum()).coerceAtLeast(0f)
        // Quem pede um clima quer o clima; o costume só desempata.
        val pull = if (wish.isEmpty) 1f else 0.3f
        val scenes = HashMap(photo.scenes())
        detected.forEach { (s, w) -> scenes.merge(s, w, ::maxOf) }
        wish.scenes.forEach { scenes[it] = 1.5f }
        val scored = catalog.films.filter { it.id !in EXPERIMENTAL && it.brand != Film.CUSTOM }.map { film -> scoreFilm(film, photo, scenes, wish, shy).let { Scored(it.score + pull * bond(film, taste, liked), it.mono, it.family, it.suggestion) } } +
            Cameras.all.map { camera ->
                val scene = camera.scenes.filter { it in scenes }.maxByOrNull { scenes.getValue(it) }
                var score = 0.05f + (scene?.let { scenes.getValue(it) * 0.8f } ?: 0f)
                if (wish.moods.isNotEmpty()) score += 1.5f * wish.moods.count { it in camera.moods } / wish.moods.size - 0.6f
                if (wish.moods.isEmpty() && Mood.MONO in camera.moods) score -= 0.25f * shy
                score += pull * HABIT * taste.share("camera_${camera.id}").pow(0.75f)
                Scored(score, camera.moods.contains(Mood.MONO), "camera", Suggestion("camera_${camera.id}", camera::name, camera.look(catalog)))
            }
        return diversify(scored.sortedByDescending { it.score }, wish, limit)
    }

    private class Scored(val score: Float, val mono: Boolean, val family: String, val suggestion: Suggestion)

    private fun scoreFilm(film: Film, photo: PhotoStats, scenes: Map<Scene, Float>, wish: Wish, shy: Float): Scored {
        val s = normalized(film.normal.stats)
        var score = 0f
        for ((scene, weight) in scenes) {
            val rank = CURATED[scene]?.indexOf(film.id) ?: -1
            if (rank < 0) continue
            score += weight * (1.2f - 0.12f * rank)
        }
        val versatile = VERSATILE.indexOf(film.id)
        if (versatile >= 0) score += 0.55f - 0.04f * versatile
        // Estilos muito fortes só devem subir quando a cena ou a pessoa pedirem.
        score -= 0.06f * (abs(s.warmth) + abs(s.contrast) + abs(s.saturation) + abs(s.fade))
        // Equilíbrio com a foto: não saturar o que já grita, não escurecer o que já é escuro.
        if (photo.saturation > 0.5f) score -= 0.12f * s.saturation
        if (photo.saturation < 0.2f && !film.mono) score += 0.10f * s.saturation
        if (photo.lowKey) score += 0.12f * s.brightness - 0.08f * s.contrast
        if (photo.white - photo.black < 0.6f) score += 0.10f * s.contrast
        score -= 0.06f * s.warmth * (photo.warmth * 4).coerceIn(-1f, 1f)

        if (wish.moods.isNotEmpty()) {
            score = score * 0.5f + 1.6f * wish.moods.map { fit(it, film, s) }.average().toFloat()
        } else if (film.mono) {
            score -= 0.15f * shy
        }
        if (wish.film != null) score += if (matches(film, wish.film)) 4f else 0f
        return Scored(score, film.mono, film.brand, Suggestion(film.id, film::shortName, film.look()))
    }

    /** O quanto [film] é do gosto da pessoa: por ser um dos dela ou por se parecer com eles. */
    private fun bond(film: Film, taste: Taste, liked: Map<Film, Float>): Float {
        val s = normalized(film.normal.stats)
        fun far(a: Float, b: Float) = (a - b) * (a - b)
        val kin = liked.entries.filter { it.key.mono == film.mono }.sumOf { (other, share) ->
            val o = normalized(other.normal.stats)
            (share * exp(-(far(s.warmth, o.warmth) + far(s.contrast, o.contrast) + far(s.saturation, o.saturation) + far(s.fade, o.fade) + far(s.brightness, o.brightness)) / 2)).toDouble()
        }.toFloat()
        return HABIT * taste.share(film.id).pow(0.75f) + KIN * kin
    }

    private fun matches(film: Film, text: String): Boolean {
        val name = plain(film.fullName).filter { it.isLetterOrDigit() }
        return name.contains(text)
    }

    private fun normalized(s: LutStats) = LutStats(
        ((s.warmth - mean.warmth) / deviation.warmth).coerceIn(-2f, 2f),
        ((s.contrast - mean.contrast) / deviation.contrast).coerceIn(-2f, 2f),
        ((s.saturation - mean.saturation) / deviation.saturation).coerceIn(-2f, 2f),
        ((s.fade - mean.fade) / deviation.fade).coerceIn(-2f, 2f),
        ((s.brightness - mean.brightness) / deviation.brightness).coerceIn(-2f, 2f),
    )

    /** Quanto o filme combina com o clima, cerca de -1..1. */
    private fun fit(mood: Mood, film: Film, s: LutStats): Float {
        if (mood == Mood.MONO) return if (film.mono) 1f else -1f
        if (film.mono) return if (mood == Mood.DRAMATIC) 0.2f * s.contrast else -0.8f
        val value = when (mood) {
            Mood.NOSTALGIC -> 0.35f * s.warmth + 0.35f * s.fade - 0.15f * s.saturation
            Mood.CINEMATIC -> 0.25f * s.contrast - 0.2f * s.saturation - 0.15f * s.brightness
            Mood.MODERN -> -0.35f * s.fade - 0.15f * abs(s.warmth) - 0.1f * s.saturation + 0.2f
            Mood.VIBRANT -> 0.5f * s.saturation + 0.2f * s.contrast - 0.2f * s.fade
            Mood.SOFT -> -0.4f * s.contrast - 0.15f * s.saturation + 0.3f * s.brightness
            Mood.WARM -> 0.6f * s.warmth
            Mood.COLD, Mood.NEON -> -0.6f * s.warmth
            Mood.AGED -> 0.6f * s.fade - 0.25f * s.contrast + 0.1f * s.warmth
            Mood.DRAMATIC -> 0.5f * s.contrast - 0.25f * s.brightness
            Mood.MONO -> 0f
        }
        return (value + if (film.id in MOOD_FILMS[mood].orEmpty()) 0.6f else 0f).coerceIn(-1f, 1.4f)
    }

    /** Evita uma lista só de uma marca e garante uma opção em P&B quando a pessoa não pediu um clima. */
    private fun diversify(sorted: List<Scored>, wish: Wish, limit: Int): List<Suggestion> {
        val perFamily = if (wish.film != null) limit else 4
        val count = HashMap<String, Int>()
        val picked = ArrayList<Scored>()
        for (s in sorted) {
            if (picked.size == limit) break
            if ((count[s.family] ?: 0) >= perFamily) continue
            count.merge(s.family, 1, Int::plus)
            picked += s
        }
        if (wish.isEmpty && picked.none { it.mono }) {
            sorted.firstOrNull { it.mono }?.let { picked[picked.lastIndex] = it }
        }
        return picked.map { it.suggestion }
    }

    companion object {
        /** Peso do costume e dos parecidos; uma cena bem reconhecida vale até 1,2. */
        private const val HABIT = 0.9f
        private const val KIN = 0.4f

        /** Filmes clássicos para cada situação, do mais ao menos indicado. */
        val CURATED: Map<Scene, List<String>> = mapOf(
            Scene.PORTRAIT to listOf("kodak_portra_400", "fujifilm_400h", "kodak_portra_160_nc", "fujifilm_160c", "fujifilm_astia_100f", "kodak_portra_800", "ilford_hp5", "polaroid_690"),
            Scene.SUNSET to listOf("fujifilm_velvia_50", "kodak_ektar_100", "kodak_portra_400_uc", "kodak_kodachrome_64_generic", "criativos_late_sunset", "vintage_golden"),
            Scene.BEACH to listOf("kodak_ektar_100", "fujifilm_superia_400", "kodak_kodachrome_64", "fujifilm_velvia_100_generic", "picturefx_summer_heat", "kodak_portra_400_vc"),
            Scene.NATURE to listOf("fujifilm_velvia_50", "fujifilm_provia_100f", "kodak_ektachrome_100_vs", "agfa_ultra_color_100", "fujifilm_superia_reala_100", "criativos_fall_colors"),
            Scene.FLOWERS to listOf("fujifilm_provia_100f", "fujifilm_astia_100f", "kodak_portra_400_vc", "fujifilm_velvia_50", "polaroid_px_70"),
            Scene.SNOW to listOf("kodak_e_100_gx_ektachrome_100", "criativos_crisp_winter", "fujifilm_provia_100f", "fujifilm_neopan_acros_100", "ilford_pan_f_plus_50"),
            Scene.CITY to listOf("kodak_kodachrome_64", "kodak_tri_x_400", "agfa_vista_200", "fujifilm_superia_400", "kodak_portra_400_nc", "criativos_teal_orange", "ilford_hp5_plus_400"),
            Scene.NIGHT to listOf("kodak_portra_800", "fujifilm_superia_1600", "fujifilm_800z", "kodak_tmax_3200", "ilford_delta_3200", "fujifilm_superia_800"),
            Scene.PARTY to listOf("fujifilm_superia_800", "kodak_portra_800", "kodak_elite_color_400", "agfa_ultra_color_100", "fujifilm_superia_x_tra_800", "polaroid_690_warm"),
            Scene.FOOD to listOf("kodak_portra_400_vc", "fujifilm_160c", "kodak_ektar_100", "fujifilm_sensia_100", "kodak_portra_160_vc", "vintage_smooth_cromeish"),
            Scene.PET to listOf("kodak_portra_400", "fujifilm_superia_400", "kodak_elite_color_200", "fujifilm_400h", "ilford_hp5"),
            Scene.INDOOR to listOf("fujifilm_800z", "kodak_portra_800", "fujifilm_400h", "ilford_hp5", "criativos_candle_light"),
        )

        /** Funcionam bem em quase tudo; garantem boas sugestões quando nenhuma cena é reconhecida. */
        val VERSATILE = listOf(
            "kodak_portra_400", "fujifilm_superia_400", "kodak_kodachrome_64_generic", "fujifilm_provia_100f", "fujifilm_400h", "kodak_ektar_100",
            "cinema_kodak_2383_print", "ilford_hp5",
        )

        val MOOD_FILMS: Map<Mood, Set<String>> = mapOf(
            Mood.NOSTALGIC to setOf("kodak_kodachrome_64_generic", "polaroid_px_70_warm", "polaroid_669", "vintage_nostalgic", "agfa_vista_200", "vintage_faded_analog"),
            Mood.CINEMATIC to setOf("cinema_kodak_2383_print", "cinema_fujifilm_3513_print", "cinema_kodak_2393_print", "cinema_fujifilm_3510_print", "criativos_teal_orange", "criativos_teal_orange_1", "criativos_bleach_bypass_4"),
            Mood.MODERN to setOf("vintage_smooth_cromeish", "kodak_portra_400", "fujifilm_400h", "fujifilm_provia_100f", "kodak_portra_160"),
            Mood.VIBRANT to setOf("fujifilm_velvia_50", "kodak_ektar_100", "agfa_ultra_color_100", "kodak_ektachrome_100_vs_generic", "vintage_vibrant"),
            Mood.SOFT to setOf("fujifilm_400h", "fujifilm_160c", "kodak_portra_160_nc", "fujifilm_astia_100f", "vintage_soft_fade", "vintage_smooth_fade"),
            Mood.WARM to setOf("vintage_golden", "picturefx_summer_heat", "criativos_crisp_warm", "polaroid_690_warm", "vintage_warm_highlight"),
            Mood.COLD to setOf("criativos_crisp_winter", "polaroid_690_cold", "criativos_moonlight", "fujifilm_fp_100c_cool", "kodak_e_100_gx_ektachrome_100"),
            Mood.AGED to setOf("polaroid_time_zero_expired", "vintage_expired_fade", "vintage_retro", "vintage_60s_faded_alt", "vintage_faded_analog"),
            Mood.DRAMATIC to setOf("criativos_bleach_bypass_2", "criativos_smokey", "kodak_tri_x_400", "criativos_edgy_ember"),
            Mood.MONO to setOf("kodak_tri_x_400", "ilford_hp5", "fujifilm_neopan_acros_100", "ilford_delta_100"),
            Mood.NEON to setOf("fujifilm_superia_200_xpro", "criativos_teal_magenta_gold", "criativos_horror_blue", "vintage_purple"),
        )

        /** Efeitos extremos: ficam no catálogo, mas não são sugeridos sozinhos. */
        val EXPERIMENTAL = setOf(
            "criativos_color_negative", "criativos_bleach_bypass_1", "criativos_night_from_day", "vintage_alien_green", "vintage_vibrant_alien",
            "vintage_blue_mono", "vintage_green_mono", "vintage_orange_tone", "vintage_solarized_color", "vintage_solarized_color2", "vintage_extreme",
            "vintage_rotate_muted", "vintage_rotate_vibrant", "vintage_faded_extreme", "vintage_bleach_bypass", "vintage_60s", "vintage_faux_infrared",
            "picturefx_infrared", "picturefx_sepia_color", "fujifilm_fp_100c_negative", "fujifilm_fp_3000b_negative", "fujifilm_fp_3000b_negative_early",
            "polaroid_665_negative", "polaroid_665_negative_hc", "kodak_hie_hs_infra", "kodak_elite_100_xpro",
        )

        // Em português, inglês e espanhol, sempre juntos: ninguém escreve o pedido pensando no idioma do app.
        private val MOOD_WORDS: Map<Mood, List<String>> = mapOf(
            Mood.NOSTALGIC to listOf(
                "nostalg", "retro", "vintage", "antig", "saudade", "analog", "infancia", "album", "anos 60", "anos 70", "anos 80", "anos 90", "60s", "70s", "80s", "90s",
                "memories", "memory", "childhood", "recuerdo",
            ),
            Mood.CINEMATIC to listOf("cinema", "filme de", "hollywood", "cinematograf", "blockbuster", "teal", "movie", "cine"),
            Mood.MODERN to listOf("modern", "clean", "limpo", "atual", "minimal", "instagram", "urban", "limpio", "actual"),
            Mood.VIBRANT to listOf("vibrant", "colorid", "satura", "viva", "vivo", "forte", "alegre", "intens", "colorful", "colourful", "vivid", "bright", "bold", "cheerful", "fuerte", "llamativ"),
            Mood.SOFT to listOf(
                "suave", "delicad", "pastel", "leve", "clarinh", "aereo", "romantic", "casamento", "sonho", "calm",
                "soft", "gentle", "delicate", "airy", "wedding", "dream", "dreamy", "boda", "sueno", "etereo",
            ),
            Mood.WARM to listOf(
                "quente", "dourad", "calor", "verao", "amarel", "laranja", "aconcheg", "outono",
                "warm", "golden", "summer", "yellow", "orange", "autumn", "cozy", "cosy", "calid", "calido", "calida", "dorad", "verano", "amarill", "naranja", "otono",
            ),
            Mood.COLD to listOf("frio", "fria", "azul", "gelad", "inverno", "cold", "cool", "blue", "frozen", "winter", "frost", "helad", "invierno"),
            Mood.AGED to listOf("envelhec", "desbot", "vencid", "gasto", "velh", "lavad", "apagad", "faded", "expired", "aged", "worn", "washed", "envejec", "desvaid", "gastad", "viejo", "vieja"),
            Mood.DRAMATIC to listOf("dramatic", "sombri", "escur", "contrast", "misterio", "tens", "terror", "dark", "moody", "myster", "horror", "tense", "gloom", "oscur"),
            Mood.MONO to listOf("preto e branco", "p&b", "pb", "monocrom", "noir", "cinza", "sem cor", "black and white", "b&w", "bw", "monochrom", "blanco y negro", "b n", "byn", "sin color"),
            Mood.NEON to listOf("neon", "cyberpunk", "balada", "futurist", "tokyo", "toquio", "nightclub", "tokio"),
        )

        private val SCENE_WORDS: Map<Scene, List<String>> = mapOf(
            Scene.PORTRAIT to listOf(
                "retrato", "pessoa", "rosto", "selfie", "pele", "modelo", "casamento", "familia",
                "portrait", "people", "person", "face", "skin", "model", "wedding", "family", "baby", "rostro", "piel", "boda", "bebe",
            ),
            Scene.SUNSET to listOf("por do sol", "entardecer", "crepuscul", "nascer do sol", "sunset", "sunrise", "dusk", "golden hour", "atardecer", "amanecer", "puesta de sol"),
            Scene.BEACH to listOf("praia", "mar", "piscina", "areia", "beach", "sea", "ocean", "pool", "sand", "playa", "arena"),
            Scene.NATURE to listOf(
                "natureza", "paisagem", "floresta", "montanha", "mato", "campo", "cachoeira",
                "nature", "landscape", "forest", "mountain", "woods", "field", "waterfall", "lake", "naturaleza", "paisaje", "bosque", "montana", "cascada", "lago",
            ),
            Scene.FLOWERS to listOf("flor", "flores", "jardim", "flower", "garden", "jardin"),
            Scene.SNOW to listOf("neve", "snow", "snowy", "nieve"),
            Scene.CITY to listOf("cidade", "rua", "predio", "arquitetura", "urban", "city", "street", "building", "architect", "ciudad", "calle", "edificio", "arquitectura"),
            Scene.NIGHT to listOf("noite", "noturn", "balada", "neon", "night", "noche", "nocturn"),
            Scene.PARTY to listOf("festa", "show", "balada", "aniversario", "party", "concert", "birthday", "fiesta", "concierto", "cumpleanos"),
            Scene.FOOD to listOf("comida", "prato", "bolo", "restaurante", "cafe", "food", "dish", "cake", "restaurant", "coffee", "meal", "plato", "tarta"),
            Scene.PET to listOf("cachorr", "gato", "bicho", "pet", "dog", "dogs", "cat", "cats", "puppy", "kitten", "perro", "perrito", "mascota"),
            Scene.INDOOR to listOf("dentro de casa", "interior", "quarto", "sala", "indoor", "inside", "room", "bedroom", "living room", "habitacion", "cuarto"),
        )

        private val FILM_WORDS = listOf(
            "portra", "ektar", "kodachrome", "ektachrome", "trix", "tmax", "velvia", "provia", "astia", "superia", "neopan", "acros", "sensia",
            "polaroid", "lomo", "agfa", "ilford", "hp5", "delta", "rollei", "kodak", "fujifilm", "fuji", "redscale", "400h", "vista",
        )

        internal fun plain(text: String): String =
            Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

        /** Entende pedidos livres como "praia anos 70 com cores quentes". */
        fun understand(text: String): Wish {
            val t = " " + plain(text).replace(Regex("[^a-z0-9& ]+"), " ").replace(Regex(" +"), " ").trim() + " "
            // Palavras curtas precisam bater inteiras ("mar" não é "marrom"); as longas são radicais no início da palavra.
            fun has(word: String) = if (word.length <= 4) t.contains(" $word ") else t.contains(" $word")
            val joined = t.replace("tri x", "trix").replace("t max", "tmax").replace("hp 5", "hp5")
            return Wish(
                moods = MOOD_WORDS.filterValues { words -> words.any(::has) }.keys,
                scenes = SCENE_WORDS.filterValues { words -> words.any(::has) }.keys,
                film = FILM_WORDS.firstOrNull { joined.contains(it) },
            )
        }
    }
}
