#!/usr/bin/env python3
"""Draws the ring shown around the crosshair while a can, a case or paint remover is held in use:

    python tools/ring.py

Writes common/src/main/resources/assets/taczspray/textures/gui/spray_ring.png: 11 by 11 cells of 23 by 23 pixels, row by
row. The first 61 are the ring with 0 to 60 of its 60 steps lit, clockwise from the top, the rest of it faint; the
other 60 are the ring let go of too early, with 0 to 59 lit and the rest of it clear. The size of the cells and their
order are UseRing's and SprayRing's.
"""
from math import atan2, hypot, pi
from pathlib import Path

from PIL import Image

OUT = Path(__file__).resolve().parents[1] / "common/src/main/resources/assets/taczspray/textures/gui/spray_ring.png"
STEPS, SIDE, ACROSS = 60, 23, 11
RADIUS = 9
LIT, LIT_EDGE = (255, 255, 255, 255), (0, 0, 0, 190)
FAINT = (160, 160, 160, 140), (0, 0, 0, 72)
CLEAR = (160, 160, 160, 215), (0, 0, 0, 115)


def cell(lit, rest):
    img = Image.new("RGBA", (SIDE, SIDE), (0, 0, 0, 0))
    c = SIDE // 2
    for y in range(SIDE):
        for x in range(SIDE):
            off = hypot(x - c, y - c) - RADIUS
            if not -1.5 <= off < 1.5:
                continue
            on = atan2(x - c, c - y) / (2 * pi) % 1 < lit / STEPS
            line, edge = (LIT, LIT_EDGE) if on else rest
            img.putpixel((x, y), line if -0.5 <= off < 0.5 else edge)
    return img


def main():
    cells = [cell(k, FAINT) for k in range(STEPS + 1)] + [cell(k, CLEAR) for k in range(STEPS)]
    sheet = Image.new("RGBA", (SIDE * ACROSS, SIDE * ACROSS), (0, 0, 0, 0))
    for i, img in enumerate(cells):
        sheet.paste(img, (i % ACROSS * SIDE, i // ACROSS * SIDE))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(OUT, optimize=True)
    print(f"wrote {OUT.name}: {len(cells)} cells, {len({c.tobytes() for c in cells})} of them different, "
          f"{OUT.stat().st_size} bytes")


if __name__ == "__main__":
    main()
