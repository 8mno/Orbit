#!/usr/bin/env python3
"""Draws the Orbit mark (see branding/orbit-mark.svg) as a multi-size Windows .ico."""

import sys

from PIL import Image, ImageDraw


def draw(size):
    scale = 8
    big = size * scale
    unit = big / 108.0
    image = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw_ = ImageDraw.Draw(image)
    draw_.rounded_rectangle((0, 0, big - 1, big - 1), radius=int(24 * unit), fill="#07060D")
    centre = 54 * unit
    ring = 19 * unit
    draw_.ellipse((centre - ring, centre - ring, centre + ring, centre + ring), outline="#8B5CF6", width=max(1, int(6 * unit)))
    # The tilted orbit: a flat ellipse drawn on its own layer and turned 25 degrees.
    layer = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    layer_draw = ImageDraw.Draw(layer)
    rx, ry = 31 * unit, 6.5 * unit
    layer_draw.ellipse((centre - rx - 2 * unit, centre - ry - 2 * unit, centre + rx + 2 * unit, centre + ry + 2 * unit), fill="#07060D")
    layer_draw.ellipse((centre - rx, centre - ry, centre + rx, centre + ry), fill="#B794FA")
    layer = layer.rotate(25, resample=Image.BICUBIC, center=(centre, centre))
    image.alpha_composite(layer)
    star = 4 * unit
    sx, sy = 52 * unit, 42 * unit
    draw_.polygon([(sx, sy - star), (sx + star * 0.3, sy - star * 0.3), (sx + star, sy), (sx + star * 0.3, sy + star * 0.3),
                   (sx, sy + star), (sx - star * 0.3, sy + star * 0.3), (sx - star, sy), (sx - star * 0.3, sy - star * 0.3)], fill="#8B5CF6")
    return image.resize((size, size), Image.LANCZOS)


def main():
    target = sys.argv[1]
    sizes = [16, 24, 32, 48, 64, 128, 256]
    draw(256).save(target, format="ICO", sizes=[(s, s) for s in sizes])
    print("wrote", target)


if __name__ == "__main__":
    main()
