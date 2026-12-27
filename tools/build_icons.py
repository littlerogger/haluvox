"""Gera ui/kit/Icons.kt a partir dos SVGs do Lucide (licença ISC). Uso: build_icons.py pasta_dos_svgs saida.kt"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ICONS = {
    "Close": "x", "Back": "arrow-left", "Undo": "undo-2", "Redo": "redo-2", "Share": "share-2", "Images": "images", "Photo": "image",
    "Camera": "camera", "Sliders": "sliders-horizontal", "Film": "film", "Sparkles": "sparkles", "Crop": "crop", "Frame": "frame",
    "Text": "type", "Stamp": "stamp", "Eraser": "eraser", "Person": "user-round", "Trash": "trash-2", "Heart": "heart",
    "Check": "check", "Down": "chevron-down", "Right": "chevron-right", "Settings": "settings", "Info": "info", "Plus": "plus",
    "Search": "search", "Dice": "dices", "Palette": "palette", "Rotate": "rotate-cw", "Flip": "flip-vertical-2", "Flash": "zap",
    "FlashOff": "zap-off", "Timer": "timer", "Grid": "grid-3x3", "SwitchCamera": "switch-camera", "Video": "video", "Book": "book-open",
    "Compare": "columns-2", "Collage": "layout-grid", "Curve": "spline", "Drops": "droplets", "Mix": "blend", "Sun": "sun-medium",
    "Wand": "wand-sparkles", "Reset": "rotate-ccw", "Shuffle": "shuffle", "Copy": "copy", "Texture": "circle-dot", "Square": "square",
    "Play": "play", "Speaker": "volume-2", "SpeakerOff": "volume-x", "Mic": "mic", "MicOff": "mic-off", "Save": "bookmark", "Grid4": "grid-2x2", "Brush": "brush", "Layers": "layers",
    "Select": "square-check", "Move": "move", "Pack": "archive", "Download": "download", "Unpack": "archive-restore", "Globe": "globe",
}


def number(e, name, default=0.0):
    return float(e.get(name, default))


def n(v):
    return f"{v:.3f}".rstrip("0").rstrip(".")


def oval(cx, cy, rx, ry):
    return f"M{n(cx - rx)} {n(cy)}a{n(rx)} {n(ry)} 0 1 0 {n(2 * rx)} 0a{n(rx)} {n(ry)} 0 1 0 {n(-2 * rx)} 0z"


def absolute(d):
    """Os traços são unidos num só: o "m" que abre cada um precisa virar "M" para não partir do fim do anterior."""
    m = re.match(r"m\s*(-?(?:\d+\.?\d*|\.\d+))[\s,]*(-?(?:\d+\.?\d*|\.\d+))\s*(.*)", d, re.S)
    if not m:
        return d
    x, y, rest = m.groups()
    return f"M{x} {y}" + ("" if not rest or rest[0].isalpha() else "l") + rest


def path(e):
    tag = e.tag.split("}")[-1]
    if tag == "path":
        return absolute(e.get("d"))
    if tag == "line":
        return f"M{e.get('x1')} {e.get('y1')}L{e.get('x2')} {e.get('y2')}"
    if tag == "circle":
        r = number(e, "r")
        return oval(number(e, "cx"), number(e, "cy"), r, r)
    if tag == "ellipse":
        return oval(number(e, "cx"), number(e, "cy"), number(e, "rx"), number(e, "ry"))
    if tag in ("polyline", "polygon"):
        p = re.findall(r"-?[\d.]+", e.get("points"))
        return "M" + "L".join(f"{x} {y}" for x, y in zip(p[::2], p[1::2])) + ("z" if tag == "polygon" else "")
    if tag == "rect":
        x, y, w, h = (number(e, k) for k in ("x", "y", "width", "height"))
        r = number(e, "rx", e.get("ry", 0))
        if r == 0:
            return f"M{n(x)} {n(y)}h{n(w)}v{n(h)}h{n(-w)}z"
        a = f"a{n(r)} {n(r)} 0 0 1 "
        return (f"M{n(x + r)} {n(y)}h{n(w - 2 * r)}{a}{n(r)} {n(r)}v{n(h - 2 * r)}{a}{n(-r)} {n(r)}"
                f"h{n(2 * r - w)}{a}{n(-r)} {n(-r)}v{n(2 * r - h)}{a}{n(r)} {n(-r)}z")
    raise ValueError(tag)


def main(folder, out):
    lines = []
    for name, file in ICONS.items():
        root = ET.parse(Path(folder) / f"{file}.svg").getroot()
        lines.append(f'    val {name} = icon("{name}", "{" ".join(path(e) for e in root)}")')
    heart = path(ET.parse(Path(folder) / "heart.svg").getroot()[0])
    lines.append(f'    val HeartFull = icon("HeartFull", "{heart}", fill = true)')
    Path(out).write_text(
        "package com.littlerogger.haluvox.ui.kit\n\n"
        "import androidx.compose.ui.graphics.Color\nimport androidx.compose.ui.graphics.SolidColor\n"
        "import androidx.compose.ui.graphics.StrokeCap\nimport androidx.compose.ui.graphics.StrokeJoin\n"
        "import androidx.compose.ui.graphics.vector.ImageVector\nimport androidx.compose.ui.graphics.vector.addPathNodes\n"
        "import androidx.compose.ui.unit.dp\n\n"
        "/** Família única de ícones do app: Lucide (ISC), traço de 1,6. Gerado por tools/build_icons.py. */\n"
        "object Icons {\n"
        "    private fun icon(name: String, path: String, fill: Boolean = false) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(\n"
        "        addPathNodes(path), fill = if (fill) SolidColor(Color.Black) else null, stroke = SolidColor(Color.Black),\n"
        "        strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,\n"
        "    ).build()\n\n" + "\n".join(lines) + "\n}\n", encoding="utf-8")


main(*sys.argv[1:])
