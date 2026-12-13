"""Rasterise the brand's own vector — no font, no SVG library.

The wordmark in `brand/mark/wordmark.svg` is path data: the letters were converted from outlines once,
and this module is what makes the PNG splashes use that vector instead of typesetting the letters again
with a font file. The difference matters at the edges: a font render depends on the font being present
and licensed; a path render depends on the path.

Chrome does the rasterising because it is already the browser this project measures its pages with, and
because a transparent screenshot of an inline SVG is exactly what a headless browser is good at.
"""
from __future__ import annotations

import functools
import re
import subprocess
import tempfile
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
SVG = HERE / "mark" / "wordmark.svg"
CHROME = Path("C:/Program Files/Google/Chrome/Application/chrome.exe")

# The exported SVG paints with one ivory; a plate may need another colour.
FILL = re.compile(r'fill="#[0-9a-fA-F]{3,8}"')


def available() -> bool:
    return CHROME.is_file() and SVG.is_file()


@functools.lru_cache(maxsize=32)
def raster(width: int, colour: str = "#f2f2f6") -> Image.Image:
    """The wordmark at `width` px, cropped to its ink, with transparency kept.

    The cache is keyed by size and colour: a splash at 1920 and a favicon at 32 are two different
    rasters of the same paths, and neither should be produced twice per run.
    """
    if not available():
        raise FileNotFoundError(f"need {CHROME} and {SVG}")
    svg = SVG.read_text(encoding="utf-8")
    svg = FILL.sub(f'fill="{colour}"', svg, count=1)
    view = re.search(r'viewBox="([^"]+)"', svg)
    _, _, vb_w, vb_h = (float(v) for v in view.group(1).split())
    height = max(1, round(width * vb_h / vb_w))

    with tempfile.TemporaryDirectory() as tmp:
        html = Path(tmp) / "mark.html"
        png = Path(tmp) / "mark.png"
        html.write_text(
            "<!doctype html><meta charset=utf-8>"
            "<style>html,body{margin:0;background:transparent}"
            f"svg{{display:block;width:{width}px;height:{height}px}}</style>" + svg,
            encoding="utf-8")
        # A window taller than the mark: the crop comes from the alpha channel, not the window.
        subprocess.run([str(CHROME), "--headless=new", "--disable-gpu", "--hide-scrollbars",
                        "--default-background-color=00000000",
                        f"--window-size={width},{height + 40}",
                        f"--screenshot={png}", html.as_uri()],
                       check=True, capture_output=True)
        img = Image.open(png).convert("RGBA")
    box = img.getbbox()
    if box is None:
        raise RuntimeError("the vector rendered as nothing")
    return img.crop(box)


def scaled(width: int, colour: str = "#f2f2f6") -> Image.Image:
    """The raster at exactly `width`, resampled only when the ink is not already that wide."""
    img = raster(width, colour)
    if img.width == width:
        return img
    height = max(1, round(img.height * width / img.width))
    return img.resize((width, height), Image.LANCZOS)
