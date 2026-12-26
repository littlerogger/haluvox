package com.littlerogger.haluvox.model

import com.littlerogger.haluvox.R
import com.littlerogger.haluvox.model.Param.*
import com.littlerogger.haluvox.tr

/** Clima que a pessoa pode pedir ("nostálgico", "cinema"...). */
enum class Mood(private val word: Int) {
    NOSTALGIC(R.string.mood_nostalgic),
    CINEMATIC(R.string.mood_cinematic),
    MODERN(R.string.mood_modern),
    VIBRANT(R.string.mood_vibrant),
    SOFT(R.string.mood_soft),
    WARM(R.string.mood_warm),
    COLD(R.string.mood_cold),
    AGED(R.string.mood_aged),
    DRAMATIC(R.string.mood_dramatic),
    MONO(R.string.mood_mono),
    NEON(R.string.mood_neon);

    val label get() = tr(word)
}

/** O que aparece na foto, combinando o detector de cena e a análise de cor. */
enum class Scene(private val word: Int) {
    PORTRAIT(R.string.scene_portrait),
    SUNSET(R.string.scene_sunset),
    BEACH(R.string.scene_beach),
    NATURE(R.string.scene_nature),
    FLOWERS(R.string.scene_flowers),
    SNOW(R.string.scene_snow),
    CITY(R.string.scene_city),
    NIGHT(R.string.scene_night),
    PARTY(R.string.scene_party),
    FOOD(R.string.scene_food),
    PET(R.string.scene_pet),
    INDOOR(R.string.scene_indoor);

    val label get() = tr(word)
}

/** Receita completa que imita um tipo de câmera: filme + lente + defeitos + moldura. */
data class CameraPreset(
    val id: String,
    /** Nome, como texto traduzido. */
    val title: Int,
    val film: String?,
    val variant: String,
    val template: Look,
    val moods: Set<Mood>,
    val scenes: Set<Scene>,
) {
    val name get() = tr(title)

    fun look(catalog: FilmCatalog): Look {
        val f = film?.let { catalog.byId(it) } ?: return template
        return template.copy(lut = (f.variants.find { it.label == variant } ?: f.normal).lut)
    }
}

object Cameras {
    private fun camera(
        id: String, title: Int, film: String?, template: Look,
        moods: Set<Mood>, scenes: Set<Scene> = emptySet(), variant: String = "Normal",
    ) = CameraPreset(id, title, film, variant, template, moods, scenes)

    val all = listOf(
        camera(
            "disposable", R.string.camera_disposable, "kodak_portra_800",
            look(null, EXPOSURE to .14f, CONTRAST to .25f, SATURATION to .1f, SHARPNESS to -.35f, GRAIN to .5f, GRAIN_SIZE to .5f,
                VIGNETTE to .45f, ABERRATION to .4f, HALATION to .2f, dateStamp = true),
            setOf(Mood.NOSTALGIC), setOf(Scene.PARTY, Scene.PORTRAIT, Scene.INDOOR, Scene.NIGHT),
        ),
        camera(
            "point_shoot", R.string.camera_point_shoot, "fujifilm_superia_400",
            look(null, CONTRAST to .1f, GRAIN to .3f, VIGNETTE to .2f, HALATION to .15f, SHARPNESS to .1f, dateStamp = true),
            setOf(Mood.NOSTALGIC, Mood.VIBRANT), setOf(Scene.PORTRAIT, Scene.BEACH, Scene.PET),
        ),
        camera(
            "instant_70", R.string.camera_instant_70, "polaroid_px_70",
            look(null, FADE to .25f, SHARPNESS to -.3f, BLOOM to .25f, VIGNETTE to .3f, GRAIN to .15f, frame = FrameStyle.INSTANT),
            setOf(Mood.NOSTALGIC, Mood.SOFT, Mood.AGED), setOf(Scene.PORTRAIT, Scene.PET, Scene.FLOWERS),
        ),
        camera(
            "instant_cold", R.string.camera_instant_cold, "polaroid_690_cold",
            look(null, FADE to .3f, BLOOM to .2f, VIGNETTE to .25f, GRAIN to .15f, frame = FrameStyle.INSTANT),
            setOf(Mood.COLD, Mood.SOFT), setOf(Scene.SNOW, Scene.CITY),
        ),
        camera(
            "instant_expired", R.string.camera_instant_expired, "polaroid_time_zero_expired",
            look(null, FADE to .3f, LIGHT_LEAK to .5f, DUST to .5f, VIGNETTE to .35f, GRAIN to .25f, leakStyle = 1, frame = FrameStyle.INSTANT, strength = .75f),
            setOf(Mood.AGED, Mood.NOSTALGIC),
        ),
        camera(
            "toy_lomo", R.string.camera_toy_lomo, "lomography_x_pro_slide_200",
            look(null, SATURATION to .15f, VIGNETTE to .85f, ABERRATION to .6f, GRAIN to .35f, LIGHT_LEAK to .25f, strength = .8f),
            setOf(Mood.VIBRANT, Mood.NOSTALGIC), setOf(Scene.CITY, Scene.PARTY),
        ),
        camera(
            "redscale", R.string.camera_redscale, "criativos_edgy_ember",
            look(null, TEMPERATURE to .25f, VIGNETTE to .4f, GRAIN to .35f, HALATION to .3f, strength = .85f),
            setOf(Mood.WARM, Mood.DRAMATIC), setOf(Scene.SUNSET),
        ),
        camera(
            "cine_night", R.string.camera_cine_night, "kodak_portra_800",
            look(null, TEMPERATURE to -.35f, TINT to .08f, SHADOWS to .15f, CONTRAST to .1f, HALATION to .9f, BLOOM to .3f, GRAIN to .35f),
            setOf(Mood.CINEMATIC, Mood.NEON, Mood.COLD, Mood.MODERN), setOf(Scene.NIGHT, Scene.CITY, Scene.PARTY),
        ),
        camera(
            "neon", R.string.camera_neon, "criativos_teal_magenta_gold",
            look(null, TEMPERATURE to -.25f, TINT to .3f, CONTRAST to .15f, SATURATION to .2f, BLOOM to .6f, HALATION to .5f, GRAIN to .2f, strength = .7f),
            setOf(Mood.NEON, Mood.MODERN, Mood.VIBRANT), setOf(Scene.NIGHT, Scene.PARTY),
        ),
        camera(
            "blockbuster", R.string.camera_blockbuster, "cinema_kodak_2383_print",
            look(null, CONTRAST to -.15f, VIGNETTE to .3f, GRAIN to .15f, HALATION to .15f, strength = .6f, frame = FrameStyle.CINEMA),
            setOf(Mood.CINEMATIC, Mood.DRAMATIC, Mood.MODERN), setOf(Scene.CITY, Scene.NATURE, Scene.SUNSET),
        ),
        camera(
            "indie", R.string.camera_indie, "cinema_fujifilm_3513_print",
            look(null, CONTRAST to -.3f, FADE to .35f, SATURATION to -.1f, GRAIN to .25f, BLOOM to .2f, strength = .5f, frame = FrameStyle.CINEMA),
            setOf(Mood.CINEMATIC, Mood.SOFT, Mood.MODERN), setOf(Scene.PORTRAIT, Scene.INDOOR), variant = "Suave",
        ),
        camera(
            "super8", R.string.camera_super8, "kodak_kodachrome_64_generic",
            look(null, TEMPERATURE to .2f, SHARPNESS to -.7f, GRAIN to .7f, GRAIN_SIZE to .8f, DUST to .7f, VIGNETTE to .6f, LIGHT_LEAK to .35f, FADE to .2f, leakStyle = 4),
            setOf(Mood.NOSTALGIC, Mood.AGED, Mood.WARM), setOf(Scene.BEACH, Scene.PET, Scene.PARTY),
        ),
        camera(
            "slide_60", R.string.camera_slide_60, "kodak_kodachrome_25",
            look(null, CONTRAST to .12f, SATURATION to .1f, GRAIN to .15f, VIGNETTE to .2f, DUST to .2f, frame = FrameStyle.SLIDE),
            setOf(Mood.NOSTALGIC, Mood.VIBRANT), setOf(Scene.BEACH, Scene.NATURE, Scene.CITY),
        ),
        camera(
            "landscape", R.string.camera_landscape, "fujifilm_velvia_50",
            look(null, CLARITY to .25f, SHARPNESS to .25f, VIBRANCE to .15f, VIGNETTE to .15f, GRAIN to .08f),
            setOf(Mood.VIBRANT, Mood.DRAMATIC), setOf(Scene.NATURE, Scene.SUNSET, Scene.BEACH, Scene.FLOWERS),
        ),
        camera(
            "medium_format", R.string.camera_medium_format, "kodak_portra_160",
            look(null, HIGHLIGHTS to -.2f, SHADOWS to .15f, SHARPNESS to .15f, GRAIN to .1f, BLOOM to .1f, frame = FrameStyle.MEDIUM_FORMAT),
            setOf(Mood.SOFT, Mood.MODERN), setOf(Scene.PORTRAIT, Scene.FLOWERS),
        ),
        camera(
            "wedding", R.string.camera_wedding, "fujifilm_400h",
            look(null, EXPOSURE to .16f, HIGHLIGHTS to -.3f, SHADOWS to .3f, BLOOM to .25f, GRAIN to .12f, FADE to .1f),
            setOf(Mood.SOFT, Mood.MODERN), setOf(Scene.PORTRAIT, Scene.FLOWERS, Scene.INDOOR, Scene.FOOD), variant = "+1",
        ),
        camera(
            "golden_hour", R.string.camera_golden_hour, "kodak_portra_400_vc",
            look(null, TEMPERATURE to .3f, BLOOM to .45f, HALATION to .25f, LIGHT_LEAK to .4f, GRAIN to .2f, FADE to .1f),
            setOf(Mood.WARM, Mood.NOSTALGIC, Mood.SOFT), setOf(Scene.SUNSET, Scene.PORTRAIT, Scene.BEACH),
        ),
        camera(
            "street_bw", R.string.camera_street_bw, "kodak_tri_x_400",
            look(null, CONTRAST to .3f, CLARITY to .3f, GRAIN to .55f, GRAIN_SIZE to .4f, VIGNETTE to .3f),
            setOf(Mood.MONO, Mood.DRAMATIC), setOf(Scene.CITY, Scene.PORTRAIT), variant = "+1",
        ),
        camera(
            "noir", R.string.camera_noir, "ilford_delta_3200",
            look(null, CONTRAST to .5f, SHADOWS to -.25f, BLOOM to .35f, GRAIN to .6f, GRAIN_SIZE to .5f, VIGNETTE to .7f),
            setOf(Mood.MONO, Mood.DRAMATIC, Mood.CINEMATIC), setOf(Scene.NIGHT, Scene.INDOOR), variant = "+1",
        ),
        camera(
            "fine_art_bw", R.string.camera_fine_art_bw, "fujifilm_neopan_acros_100",
            look(null, EXPOSURE to .1f, CLARITY to .2f, SHARPNESS to .2f, GRAIN to .12f),
            setOf(Mood.MONO, Mood.MODERN), setOf(Scene.NATURE, Scene.SNOW, Scene.FLOWERS),
        ),
        camera(
            "contact_sheet", R.string.camera_contact_sheet, "ilford_hp5",
            look(null, CONTRAST to .1f, GRAIN to .4f, DUST to .25f, frame = FrameStyle.FILM_STRIP),
            setOf(Mood.MONO, Mood.NOSTALGIC), setOf(Scene.PORTRAIT, Scene.CITY),
        ),
        camera(
            "anno_1900", R.string.camera_anno_1900, "picturefx_sepia_color",
            look(null, SATURATION to -1f, SHARPNESS to -.4f, VIGNETTE to .9f, DUST to .8f, FADE to .35f, GRAIN to .3f, GRAIN_SIZE to .7f, strength = .5f),
            setOf(Mood.AGED), setOf(Scene.PORTRAIT),
        ),
        camera(
            "digicam", R.string.camera_digicam, null,
            look(null, EXPOSURE to .12f, CONTRAST to .3f, SATURATION to .2f, TEMPERATURE to -.12f, SHARPNESS to .8f, BLOOM to .2f, ABERRATION to .35f, dateStamp = true),
            setOf(Mood.MODERN, Mood.COLD, Mood.NOSTALGIC), setOf(Scene.PARTY, Scene.PORTRAIT, Scene.NIGHT, Scene.FOOD),
        ),
        camera(
            "clean_chrome", R.string.camera_clean_chrome, "vintage_smooth_cromeish",
            look(null, SATURATION to -.22f, CONTRAST to .15f, HIGHLIGHTS to -.2f, CLARITY to .15f, GRAIN to .12f),
            setOf(Mood.MODERN, Mood.DRAMATIC), setOf(Scene.CITY, Scene.FOOD, Scene.INDOOR),
        ),
    )
}
