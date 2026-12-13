#!/usr/bin/env python3
"""agentic·os splash: klein plate + deterministic wordmark lockup.

Plates come from klein (never text). The lockup is typeset here so spelling,
tracking and the coral middle dot are exact and repeatable:

    agentic·os
    OTSONIP | GENERATIVE UI · DETERMINISTIC

Run: py brand/compose_lockup.py
"""
from __future__ import annotations

import os
import pathlib
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = pathlib.Path(__file__).resolve().parent
RAW = ROOT / "raw"
OUT = ROOT / "out"

FONT_LIGHT = str(Path(__file__).resolve().parent / "fonts" / "Inter.ttf")
FONT_REG = str(Path(__file__).resolve().parent / "fonts" / "Inter.ttf")

CREDIT_TAG = True    # OTSONIP · GENERATIVE UI · DETERMINISTIC on the maker line
PAIR_ON_CREDIT = True  # the pair marks the credit line, not the wordmark

IVORY = (242, 238, 231)
CORAL = (255, 111, 145)
MUTED = (139, 144, 176)

LANCZOS = Image.Resampling.LANCZOS

# (plate, output name, target size, lockup x/y as fraction of w/h, scale)
JOBS = [
    ("plate-1.png", "splash-1-graph-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-2.png", "splash-2-glass-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-3.png", "splash-3-contour-21x9", (2560, 1080), (0.055, 0.895), 1.00),
    ("plate-4.png", "splash-4-monolith-1x1", (1080, 1080), (0.075, 0.895), 1.35),
    ("plate-5.png", "splash-5-shafts-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-6.png", "splash-6-dust-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-7.png", "splash-7-arcs-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-8.png", "splash-8-corridor-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-9.png", "splash-9-ripple-21x9", (2560, 1080), (0.055, 0.895), 1.00),
    ("plate-10.png", "splash-10-wireframe-3x2", (1920, 1280), (0.065, 0.900), 1.00),
    ("plate-11.png", "splash-11-monolith-flat-16x9", (1920, 1080), (0.068, 0.905), 1.00),
    ("plate-12.png", "splash-12-monolith-twins-4x5", (1080, 1350), (0.080, 0.900), 1.30, True),
    ("plate-13.png", "splash-13-monolith-slit-16x9", (1920, 1080), (0.068, 0.905), 1.00, True),
    ("plate-13.png", "splash-13b-monolith-slit-lower", (1920, 1080), (0.068, 0.905), 1.00, False),
    ("plate-14.png", "splash-14-monolith-water-16x9", (1920, 1080), (0.068, 0.905), 1.00, True),
    ("plate-15.png", "splash-15-monolith-lowangle-4x5", (1080, 1350), (0.080, 0.900), 1.30, True),
    ("plate-16.png", "splash-16-monolith-three-21x9", (2560, 1080), (0.055, 0.895), 1.00, True),
    # --- dust × monolith·water mix -------------------------------------------
    ("plate-14.png", "splash-d1-water-motes-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (1101, 320, 0.7, 2.2, 80, 0.8)),
    ("plate-14.png", "splash-d2-water-bokeh-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (1202, 90, 5.0, 22.0, 34, 4.5)),
    ("plate-17.png", "splash-d3-single-motes-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (1303, 220, 0.8, 2.6, 85, 0.9)),
    ("plate-18.png", "splash-d4-twins-motes-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (1404, 260, 0.8, 2.6, 85, 0.9)),
    ("plate-19.png", "splash-d5-water-motes-21x9", (2560, 1080), (0.055, 0.895), 1.00, True,
     (1505, 420, 0.8, 3.0, 85, 0.9)),
    ("plate-14.png", "splash-d6-square-motes-1x1", (1080, 1080), (0.075, 0.895), 1.30, True,
     (1606, 120, 1.0, 3.0, 80, 1.0)),
    # --- monolith dissolving into dust ---------------------------------------
    ("plate-20.png", "splash-e1-dissolve-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (2101, 200, 0.8, 2.4, 80, 0.8)),
    ("plate-21.png", "splash-e2-dissolve-plume-4x5", (1080, 1350), (0.080, 0.900), 1.30, True,
     (2102, 160, 0.9, 2.6, 80, 0.9)),
    ("plate-22.png", "splash-e3-erosion-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (2103, 260, 0.8, 2.8, 85, 0.9)),
    ("plate-23.png", "splash-e4-ghost-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (2104, 220, 0.8, 2.6, 85, 0.9)),
    ("plate-24.png", "splash-e5-vortex-16x9", (1920, 1080), (0.068, 0.905), 1.00, True,
     (2105, 140, 4.0, 16.0, 30, 3.5)),
    ("plate-25.png", "splash-e6-residue-21x9", (2560, 1080), (0.055, 0.895), 1.00, True,
     (2106, 360, 0.8, 3.0, 85, 0.9)),
    # --- wireframe grid × dissolving monolith --------------------------------
    ("plate-m1.png", "splash-m1-grid-dissolve-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (3101, 180, 0.8, 2.4, 80, 0.85)),
    ("plate-m1b.png", "splash-m1b-grid-dissolve-shift16x9", (1920, 1080), (0.068, 0.905),
     1.00, True, (3111, 180, 0.8, 2.4, 80, 0.85)),
    ("plate-m2.png", "splash-m2-grid-dissolve-small-16x9", (1920, 1080), (0.068, 0.905),
     1.00, True, (3102, 220, 0.8, 2.6, 85, 0.9)),
    ("plate-m3.png", "splash-m3-grid-bright-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (3103, 320, 0.7, 2.2, 75, 0.8)),
    ("plate-m4.png", "splash-m4-grid-ghost-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (3104, 200, 0.8, 2.6, 80, 0.9)),
    ("plate-m5.png", "splash-m5-grid-dissolve-4x5", (1080, 1350), (0.080, 0.900), 1.30,
     True, (3105, 200, 0.9, 2.8, 85, 0.9)),
    ("plate-m6.png", "splash-m6-grid-dissolve-21x9", (2560, 1080), (0.055, 0.895), 1.00,
     True, (3106, 300, 0.8, 2.8, 85, 0.9)),
    # --- klein generated the grid and the dissolve in one shot ----------------
    ("plate-26.png", "splash-n1-grid-dissolve-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (4101, 160, 0.8, 2.4, 75, 0.85)),
    ("plate-27.png", "splash-n2-grid-small-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (4102, 150, 0.8, 2.4, 75, 0.85)),
    ("plate-28.png", "splash-n3-grid-crumble-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (4103, 180, 0.7, 2.2, 70, 0.8)),
    ("plate-29.png", "splash-n4-grid-ghost-16x9", (1920, 1080), (0.068, 0.905), 1.00,
     True, (4104, 160, 0.8, 2.4, 75, 0.85), 195),
    ("plate-30.png", "splash-n5-grid-closeup-4x5", (1080, 1350), (0.080, 0.900), 1.30,
     True, (4105, 180, 0.9, 2.6, 80, 0.9), 185),
    ("plate-31.png", "splash-n6-grid-wide-21x9", (2560, 1080), (0.055, 0.895), 1.00,
     True, (4106, 240, 0.8, 2.6, 80, 0.9), 205),
]


def fit(im: Image.Image, size: tuple[int, int]) -> Image.Image:
    w, h = size
    scale = max(w / im.width, h / im.height)
    im = im.resize((round(im.width * scale), round(im.height * scale)), LANCZOS)
    left, top = (im.width - w) // 2, (im.height - h) // 2
    return im.crop((left, top, left + w, top + h))


def tracked(text: str, size: int, tracking: float, fill, path: str = FONT_LIGHT,
            upper: bool = False):
    """Letter-spaced text as a tight RGBA bitmap."""
    text = text.upper() if upper else text
    font = ImageFont.truetype(path, size)
    pad = int(size * 0.6)
    widths = [font.getlength(ch) for ch in text]
    total = int(sum(widths) + tracking * (len(text) - 1))
    img = Image.new("RGBA", (total + 2 * pad, int(size * 3.4)), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    x = pad
    for ch, w in zip(text, widths):
        d.text((x, pad), ch, font=font, fill=fill)
        x += w + tracking
    box = img.getbbox()
    return img.crop(box) if box else img


def wordmark(size: int, color=IVORY, with_mark: bool = True) -> Image.Image:
    """The one signature: eye-pair · agentic·os.

    The letters and the dot are **path data** from `mark/wordmark.svg`, rasterised by the browser
    (`vector_mark.py`); only the eye-pair is drawn here, as two ellipses. It used to be typeset with
    Inter, which meant the shipped signature depended on a font file being present and licensed. A
    path does not.

    The "os" sits in an upper register and the dot rides with it — both are in the SVG, where the
    last two glyphs carry `translate(…, -14)`, so this function no longer has to know the rule.
    """
    import sys
    sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
    import vector_mark

    ink = max(8, int(size))
    letters = vector_mark.scaled(round(ink * 4.95), "#%02x%02x%02x" % tuple(color[:3]))

    pr = ink * 0.115
    mark_w = (pr * 4 + pr * 1.15 + ink * 0.26) if with_mark else 0
    pad = int(ink * 0.25)
    W = int(pad * 2 + mark_w + letters.width)
    H = max(letters.height + int(ink * 0.5), int(ink * 2.1))
    img = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    dr = ImageDraw.Draw(img)

    x = pad
    if with_mark:
        cy = H / 2
        for k, alpha in ((0, 255), (1, 150)):
            cx = x + pr + k * (pr * 2 + pr * 1.15)
            dr.ellipse((cx - pr, cy - pr, cx + pr, cy + pr), fill=(*CORAL, alpha))
        x += mark_w

    img.alpha_composite(letters, (int(x), int((H - letters.height) / 2)))
    return img.crop(img.getbbox())


def dust_layer(size: tuple[int, int], seed: int, count: int, rmin: float, rmax: float,
               amax: int, blur: float) -> Image.Image:
    """Deterministic floating dust: seeded, corner-biased, never a starfield.

    Small bright cores with faint halos; `blur` controls whether it reads as
    sharp motes (0.7) or soft bokeh (4.0).
    """
    import random

    w, h = size
    rng = random.Random(seed)
    layer = Image.new("RGBA", size, (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    palette = [(123, 134, 214), (123, 134, 214), (123, 134, 214),
               (255, 111, 145), (232, 226, 240)]
    placed = 0
    guard = 0
    while placed < count and guard < count * 60:
        guard += 1
        x, y = rng.uniform(0, w), rng.uniform(0, h)
        # bias towards the corners, keep the optical centre clean
        dx, dy = (x / w - 0.5) * 2, (y / h - 0.5) * 2
        dist = min(1.0, (dx * dx + dy * dy) ** 0.5 / 1.414)
        if rng.random() > dist ** 1.4 + 0.05:
            continue
        r = rng.uniform(rmin, rmax)
        a = int(rng.uniform(0.25, 1.0) * amax)
        col = palette[rng.randrange(len(palette))]
        d.ellipse((x - r * 3.0, y - r * 3.0, x + r * 3.0, y + r * 3.0),
                  fill=(*col, max(2, a // 6)))
        d.ellipse((x - r, y - r, x + r, y + r), fill=(*col, a))
        placed += 1
    return layer.filter(ImageFilter.GaussianBlur(blur))


def pair_mark(height: int) -> Image.Image:
    """The eye-pair on its own, sized to the credit line's cap height."""
    r = max(2.0, height * 0.16)
    gap = r * 0.95
    w = int(r * 4 + gap + 2)
    img = Image.new("RGBA", (w, height), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    cy = height / 2
    for k, alpha in ((0, 255), (1, 150)):
        cx = r + 1 + k * (r * 2 + gap)
        d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=(*CORAL, alpha))
    return img


def build(plate: str, out_name: str, size: tuple[int, int],
          anchor: tuple[float, float], scale: float, caps: bool = True,
          dust: tuple | None = None, scrim_alpha: int = 150) -> pathlib.Path:
    w, h = size
    canvas = fit(Image.open(RAW / plate).convert("RGB"), size).convert("RGBA")
    if dust:
        canvas = Image.alpha_composite(canvas, dust_layer(size, *dust))

    unit = w * 0.0105 * scale          # base type unit
    main = wordmark(int(unit * 5.4), with_mark=not PAIR_ON_CREDIT)
    pair = pair_mark(int(unit * 1.35)) if PAIR_ON_CREDIT else None

    # bottom line: •• OTSONIP · GENERATIVE UI · DETERMINISTIC
    studio = tracked("otsonip", int(unit * 1.35), unit * 0.62, MUTED, upper=caps)
    tag = None
    if CREDIT_TAG:
        tag = tracked("generative ui · deterministic", int(unit * 0.95), unit * 0.42,
                      MUTED, upper=caps)
    sep_w = max(1, int(unit * 0.055))
    pad = int(unit * 1.15)
    pair_w = (pair.width + pad) if pair else 0
    row_w = pair_w + studio.width + (pad * 2 + sep_w + pad * 2 + tag.width if tag else 0)
    row_h = max(studio.height, tag.height if tag else 0, pair.height if pair else 0)

    block_w = max(main.width, row_w)
    block_h = main.height + int(unit * 1.05) + row_h

    x = int(w * anchor[0])
    y_bottom = int(h * anchor[1])
    y_top = y_bottom - block_h

    # soft scrim so the lockup keeps contrast on every plate
    scrim = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(scrim).ellipse(
        (x - block_w * 0.12, y_top - block_h * 0.45,
         x + block_w * 1.10, y_bottom + block_h * 0.55),
        fill=(3, 4, 9, scrim_alpha))
    scrim = scrim.filter(ImageFilter.GaussianBlur(int(unit * 3.4)))
    canvas = Image.alpha_composite(canvas, scrim)

    canvas.alpha_composite(main, (x, y_top))

    ly = y_top + main.height + int(unit * 1.05)
    if pair is not None:
        canvas.alpha_composite(pair, (x, ly + (row_h - pair.height) // 2))
    tx = x + pair_w
    canvas.alpha_composite(studio, (tx, ly + (row_h - studio.height) // 2))

    sx = tx + studio.width + pad
    d = ImageDraw.Draw(canvas)
    if tag is not None:
        # a muted dot, not a coral bar: the pair is the only coral mark on this line
        mid_y = ly + row_h // 2
        d.ellipse((sx, mid_y - 2, sx + 3, mid_y + 1), fill=(*MUTED, 210))
        canvas.alpha_composite(tag, (sx + sep_w + pad, ly + (row_h - tag.height) // 2))

    out = OUT / f"{out_name}.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    # write via temp + atomic replace: Windows occasionally refuses a direct
    # rewrite of a file another process has just mapped (indexer / previewer)
    tmp = out.with_name(out.stem + ".tmp.png")
    canvas.convert("RGB").save(tmp, optimize=True)
    os.replace(tmp, out)
    return out


def main() -> int:
    for job in JOBS:
        print(build(*job))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
