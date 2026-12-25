#!/usr/bin/env python3
"""Corpo de cada filme de marca: grão, tamanho do grão, halação e brilho difuso (0 a 1), gravado em films.json.

Os valores são uma escala própria do app, ordenada pelo que se sabe de cada película: sensibilidade (ISO), tipo de
cristal (os grãos em T de T-Max e Delta são mais finos), formato (instantâneos não têm grão aparente) e base sem
camada anti-halo (infravermelho). Rode depois de build_luts.py.
"""
import json
from pathlib import Path

FILMS = Path(__file__).parent.parent / "app/src/main/assets/films.json"
LAB = {"Vintage", "Criativos", "PictureFX"}  # receitas de cor, sem filme por trás

BODIES = {
    # preto e branco
    "agfa_apx_100": (.15, .2, .05, 0), "agfa_apx_25": (.05, .1, .05, 0), "fujifilm_neopan_1600": (.46, .48, .1, 0),
    "fujifilm_neopan_acros_100": (.08, .14, .04, 0), "ilford_delta_100": (.08, .14, .04, 0), "ilford_delta_3200": (.58, .6, .12, .05),
    "ilford_delta_400": (.2, .28, .06, 0), "ilford_fp4_plus_125": (.14, .2, .05, 0), "ilford_hp5": (.3, .35, .08, 0),
    "ilford_hp5_plus_400": (.3, .35, .08, 0), "ilford_hps_800": (.42, .45, .1, 0), "ilford_pan_f_plus_50": (.06, .1, .05, 0),
    "ilford_xp2": (.14, .3, .06, 0), "kodak_bw_400_cn": (.13, .28, .06, 0), "kodak_hie_hs_infra": (.5, .5, .55, .35),
    "kodak_t_max_100": (.07, .12, .04, 0), "kodak_t_max_400": (.18, .26, .06, 0), "kodak_tmax_3200": (.62, .6, .12, .05),
    "kodak_tri_x_400": (.34, .38, .08, 0), "rollei_ir_400": (.3, .36, .3, .15), "rollei_ortho_25": (.04, .1, .06, 0),
    "rollei_retro_100_tonal": (.13, .2, .06, 0), "rollei_retro_80s": (.1, .18, .06, 0),
    # negativo colorido
    "agfa_ultra_color_100": (.12, .18, .07, 0), "agfa_vista_200": (.18, .25, .08, 0), "fujifilm_160c": (.09, .16, .05, 0),
    "fujifilm_400h": (.16, .25, .07, 0), "fujifilm_800z": (.26, .35, .1, 0), "fujifilm_superia_100": (.11, .18, .06, 0),
    "fujifilm_superia_1600": (.46, .5, .14, .05), "fujifilm_superia_200": (.17, .24, .07, 0), "fujifilm_superia_400": (.22, .3, .08, 0),
    "fujifilm_superia_800": (.32, .4, .11, 0), "fujifilm_superia_hg_1600": (.5, .52, .14, .05), "fujifilm_superia_reala_100": (.08, .15, .05, 0),
    "fujifilm_superia_x_tra_800": (.33, .4, .11, 0), "fujifilm_superia_200_xpro": (.24, .3, .1, 0), "kodak_ektar_100": (.06, .12, .05, 0),
    "kodak_elite_color_200": (.18, .25, .08, 0), "kodak_elite_color_400": (.24, .32, .09, 0), "kodak_elite_extracolor_100": (.12, .18, .07, 0),
    "kodak_portra_160": (.08, .16, .05, 0), "kodak_portra_160_nc": (.09, .17, .05, 0), "kodak_portra_160_vc": (.1, .18, .05, 0),
    "kodak_portra_400": (.15, .24, .07, 0), "kodak_portra_400_nc": (.17, .26, .07, 0), "kodak_portra_400_uc": (.18, .26, .07, 0),
    "kodak_portra_400_vc": (.18, .26, .07, 0), "kodak_portra_800": (.28, .36, .12, 0), "kodak_portra_800_hc": (.31, .38, .12, 0),
    "lomography_redscale_100": (.3, .35, .22, 0),
    # slide
    "agfa_precisa_100": (.08, .15, .04, 0), "fujifilm_astia_100_generic": (.05, .12, .03, 0), "fujifilm_astia_100f": (.05, .12, .03, 0),
    "fujifilm_provia_100_generic": (.06, .13, .03, 0), "fujifilm_provia_100f": (.05, .12, .03, 0), "fujifilm_provia_400f": (.16, .25, .05, 0),
    "fujifilm_provia_400x": (.14, .23, .05, 0), "fujifilm_sensia_100": (.07, .14, .04, 0), "fujifilm_velvia_100_generic": (.06, .13, .03, 0),
    "fujifilm_velvia_50": (.04, .1, .03, 0), "kodak_e_100_gx_ektachrome_100": (.06, .13, .03, 0), "kodak_ektachrome_100_vs": (.08, .15, .04, 0),
    "kodak_ektachrome_100_vs_generic": (.08, .15, .04, 0), "kodak_elite_100_xpro": (.14, .2, .06, 0), "kodak_elite_chrome_200": (.13, .2, .05, 0),
    "kodak_elite_chrome_400": (.24, .32, .06, 0), "kodak_kodachrome_200": (.2, .26, .05, 0), "kodak_kodachrome_25": (.04, .1, .03, 0),
    "kodak_kodachrome_64": (.07, .13, .04, 0), "kodak_kodachrome_64_generic": (.07, .13, .04, 0), "lomography_x_pro_slide_200": (.25, .3, .1, 0),
    # instantâneo: a imagem é de corante, quase sem grão e um pouco macia
    "fujifilm_fp_100c": (.03, .3, 0, .06), "fujifilm_fp_100c_cool": (.03, .3, 0, .06), "fujifilm_fp_100c_negative": (.06, .3, 0, .06),
    "fujifilm_fp_3000b": (.16, .35, 0, .08), "fujifilm_fp_3000b_hc": (.18, .35, 0, .08), "fujifilm_fp_3000b_negative": (.2, .35, 0, .08),
    "fujifilm_fp_3000b_negative_early": (.2, .35, 0, .08), "polaroid_664": (.05, .3, 0, .08), "polaroid_665": (.05, .3, 0, .08),
    "polaroid_665_negative": (.08, .3, 0, .08), "polaroid_665_negative_hc": (.08, .3, 0, .08), "polaroid_667": (.2, .36, 0, .1),
    "polaroid_669": (.05, .35, 0, .12), "polaroid_669_cold": (.05, .35, 0, .12), "polaroid_672": (.12, .33, 0, .1), "polaroid_690": (.05, .35, 0, .12),
    "polaroid_690_cold": (.05, .35, 0, .12), "polaroid_690_warm": (.05, .35, 0, .12), "polaroid_px_100uv_plus_cold": (.09, .4, 0, .18),
    "polaroid_px_100uv_plus_warm": (.09, .4, 0, .18), "polaroid_px_680": (.09, .4, 0, .18), "polaroid_px_680_cold": (.09, .4, 0, .18),
    "polaroid_px_680_warm": (.09, .4, 0, .18), "polaroid_px_70": (.09, .4, 0, .18), "polaroid_px_70_cold": (.09, .4, 0, .18),
    "polaroid_px_70_warm": (.09, .4, 0, .18), "polaroid_polachrome": (.3, .32, .05, .05), "polaroid_time_zero_expired": (.12, .42, 0, .22),
    "polaroid_time_zero_expired_cold": (.12, .42, 0, .22),
    # cópia de cinema: o grão é o do negativo de câmera
    "cinema_fujifilm_3510_print": (.14, .22, .1, 0), "cinema_fujifilm_3513_print": (.13, .22, .1, 0), "cinema_kodak_2383_print": (.14, .22, .1, 0),
    "cinema_kodak_2393_print": (.14, .22, .1, 0),
}

if __name__ == "__main__":
    films = json.loads(FILMS.read_text())
    for f in films:
        if f["brand"] in LAB:
            f["brand"] = "Laboratório"
        f.pop("body", None)
        if f["brand"] != "Laboratório":
            f["body"] = list(BODIES[f["id"]])
    films.sort(key=lambda f: (f["brand"], f["name"]))
    FILMS.write_text(json.dumps(films, ensure_ascii=False, indent=0) + "\n")
    print(sum("body" in f for f in films), "filmes com corpo")
