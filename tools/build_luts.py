#!/usr/bin/env python3
"""Gera os LUTs do app a partir das coleções HaldCLUT livres (CC BY-SA 4.0).

Uso: build_luts.py <pasta HaldCLUT do RawTherapee> <clone de cyangraphics/clut> <app/src/main/assets>

Cada HaldCLUT é reamostrado para um cubo 33x33x33 e gravado como WebP sem perdas:
33 fatias de azul lado a lado (x = vermelho + 33*azul, y = verde).
"""
import json
import re
import sys
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import cv2
import numpy as np
from PIL import Image

N = 33


def load_hald(path):
    img = cv2.imread(str(path), cv2.IMREAD_UNCHANGED)
    if img is None:
        raise ValueError(f"não consegui ler {path}")
    if img.ndim == 2:
        img = np.repeat(img[:, :, None], 3, axis=2)
    img = img[:, :, 2::-1]  # BGR(A) -> RGB
    size = round((img.shape[0] * img.shape[1]) ** (1 / 3))
    if size**3 != img.shape[0] * img.shape[1]:
        raise ValueError(f"{path} não é um HaldCLUT")
    return img.reshape(size, size, size, 3)  # [b][g][r]


def resample(cube, n):
    scale = 65535.0 if cube.dtype == np.uint16 else 255.0
    for axis in range(3):
        pos = np.linspace(0, cube.shape[axis] - 1, n)
        lo = np.floor(pos).astype(int)
        hi = np.minimum(lo + 1, cube.shape[axis] - 1)
        shape = [1, 1, 1, 1]
        shape[axis] = n
        f = (pos - lo).reshape(shape).astype(np.float32)
        cube = np.take(cube, lo, axis) * (1 - f) + np.take(cube, hi, axis) * f
    return (cube / scale).astype(np.float32)


def slug(text):
    text = text.replace("+", " plus ").replace("'", "")
    return re.sub(r"[^a-z0-9]+", "_", text.lower()).strip("_")


# Sufixos do RawTherapee: "2", "3 +", "1 --", "4 Alt"... descrevem o quanto o filme foi puxado.
VARIANT = re.compile(r"^(?P<base>.+?) (?P<num>\d) ?(?P<push>[-+]{0,3}) ?(?P<alt>Alt)?$")
PUSH_LABEL = {"---": "−3", "--": "−2", "-": "−1", "": "Normal", "+": "+1", "++": "+2", "+++": "+3"}
PUSH_ORDER = {"---": -3, "--": -2, "-": -1, "": 0, "+": 1, "++": 2, "+++": 3}


def rawtherapee_entries(root):
    for path in sorted(root.glob("*/*/*.png")):
        kind, folder = path.parts[-3], path.parts[-2]
        bw = kind == "Black-and-White"
        name = path.stem
        push, alt = "", False
        m = VARIANT.match(name)
        if m and folder != "CreativePack-1":
            name, push, alt = m["base"], m["push"], bool(m["alt"])
        if folder == "CreativePack-1":
            brand = "Criativos"
            name = re.sub(r"(?<=[a-z])(?=[A-Z0-9])", " ", name)
        else:
            brand = {"Fuji": "Fujifilm"}.get(folder, folder)
            name = re.sub(rf"^{folder} ", "", name)
        yield dict(
            path=path, brand=brand, name=name, bw=bw,
            variant=PUSH_LABEL[push] + (" alt" if alt else ""),
            order=PUSH_ORDER[push] * 2 + (1 if alt else 0), source="rawtherapee",
        )


PRINTS = {"kodak2383": ("Kodak", "2383 Print"), "kodak2393": ("Kodak", "2393 Print"),
          "fuji3510": ("Fujifilm", "3510 Print"), "fuji3513": ("Fujifilm", "3513 Print")}
PRINT_VARIANTS = {"constlclip": ("Normal", 0), "constlmap": ("Suave", 1), "cuspclip": ("Rico", 2)}


def clut_entries(root):
    for path in sorted((root / "print").glob("*.png")):
        stock, variant = path.stem.split("_")
        maker, name = PRINTS[stock]
        label, order = PRINT_VARIANTS[variant]
        yield dict(path=path, brand="Cinema", name=f"{maker} {name}", bw=False,
                   variant=label, order=order, source="melara")
    for path in sorted((root / "picturefx").glob("*.png")):
        name = path.stem.split("_", 1)[1].replace("_", " ").title().replace("B W", "B&W")
        yield dict(path=path, brand="PictureFX", name=name, bw=path.stem.startswith("zilver"),
                   variant="Normal", order=0, source="roovers")
    for path in sorted((root / "various").glob("*.png")):
        name = path.stem.replace("_", " ")
        name = (name[0].upper() + name[1:]).replace("fx", "FX")
        yield dict(path=path, brand="Vintage", name=name, bw=False,
                   variant="Normal", order=0, source="clut")


def main():
    rt, clut, assets = map(Path, sys.argv[1:4])
    out = assets / "luts"
    out.mkdir(parents=True, exist_ok=True)
    for old in out.glob("*.webp"):
        old.unlink()
    entries = list(rawtherapee_entries(rt)) + list(clut_entries(clut))
    luma = np.array([0.2126, 0.7152, 0.0722], np.float32)

    def convert(e):
        cube = resample(load_hald(e["path"]), N)
        # Descritores usados pelo recomendador (medidos no próprio LUT, não "no olho").
        grid = np.linspace(0, 1, N)
        gray = cube[range(N), range(N), range(N)]
        mids = gray[8:25].mean(axis=0)
        inner = cube[4:29:4, 4:29:4, 4:29:4].reshape(-1, 3)
        b, g, r = np.meshgrid(grid[4:29:4], grid[4:29:4], grid[4:29:4], indexing="ij")
        ref = np.stack([r, g, b], -1).reshape(-1, 3)
        chroma = lambda c: float((c.max(1) - c.min(1)).mean())
        gy = gray @ luma
        e["stats"] = [round(float(v), 3) for v in (
            mids[0] - mids[2],                       # calor
            gy[24] - gy[8] - (grid[24] - grid[8]),   # contraste
            chroma(inner) / chroma(ref),             # saturação
            gy[0],                                   # preto levantado (fade)
            gy[16] - 0.5,                            # brilho
        )]
        e["bw"] = e["bw"] or chroma(inner) < 0.02
        img = (np.clip(cube, 0, 1) * 255 + 0.5).astype(np.uint8)
        strip = img.transpose(1, 0, 2, 3).reshape(N, N * N, 3)  # [g][b*N + r]
        file = slug(f"{e['brand']} {e['path'].stem}")
        e["file"] = file
        Image.fromarray(strip).save(out / f"{file}.webp", lossless=True, quality=100, method=6)

    with ThreadPoolExecutor(4) as pool:
        list(pool.map(convert, entries))
    files = [e["file"] for e in entries]
    assert len(set(files)) == len(files), "nomes repetidos"

    films = {}
    for e in entries:
        film = films.setdefault((e["brand"], e["name"]), dict(
            id=slug(f"{e['brand']} {e['name']}"), brand=e["brand"], name=e["name"],
            bw=bool(e["bw"]), source=e["source"], variants=[]))
        film["variants"].append((e["order"], dict(label=e["variant"], lut=e["file"], stats=e["stats"])))
    for film in films.values():
        film["variants"] = [v for _, v in sorted(film["variants"], key=lambda x: x[0])]
    ids = [f["id"] for f in films.values()]
    assert len(set(ids)) == len(ids), "ids repetidos"
    catalog = sorted(films.values(), key=lambda f: (f["brand"], f["name"]))
    (assets / "films.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=0) + "\n")
    size = sum(p.stat().st_size for p in out.glob("*.webp"))
    print(f"{len(entries)} LUTs, {len(catalog)} filmes, {size / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
