#!/usr/bin/env python3
"""The quadcopter's 16x16 item icon (Baughn 2026-12-20), seen from the side and a little above: the blue frame with
its rotors in orange guard rings at either end, the red tank on the hub, and the swing hanging under it on two
chains. The 64x64 entity texture is painted in Java from the model's regions (mods.eln.quad.QuadTexture:
./gradlew quadTexture).

usage: icon.py ITEM_PNG
"""
import sys

from PIL import Image, ImageDraw


def item(path):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    frame, guard, seat, metal, dark, tank, blade = (52, 104, 188), (232, 120, 30), (192, 48, 40), (176, 182, 188), (58, 60, 64), (184, 48, 42), (28, 28, 30)
    for cx in (3, 12):   # the rotors in their guards, seen nearly edge-on: a flat ring, the blur of the blades inside
        d.line((cx - 2, 2, cx + 2, 2), fill=guard)
        d.line((cx - 2, 4, cx + 2, 4), fill=guard)
        d.point((cx - 3, 3), fill=guard)
        d.point((cx + 3, 3), fill=guard)
        d.line((cx - 2, 3, cx + 2, 3), fill=(120, 124, 130))
        d.point((cx, 5), fill=dark)          # the motor under it
    d.line((4, 6, 11, 6), fill=frame)       # the arms
    d.rectangle((6, 5, 9, 6), fill=frame)   # the hub
    d.line((7, 4, 8, 4), fill=tank)         # the tank on top
    d.line((7, 7, 8, 7), fill=dark)         # the engine under it
    d.point((5, 7), fill=frame)             # the legs
    d.point((10, 7), fill=frame)
    d.line((4, 8, 11, 8), fill=frame)       # the skids
    for x in (5, 10):                       # the chains, from the bar to the seat
        d.line((x, 9, x, 13), fill=metal)
    d.line((4, 14, 11, 14), fill=seat)      # the seat
    img.save(path)


if __name__ == "__main__":
    item(sys.argv[1])
