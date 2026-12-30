#!/usr/bin/env python3
"""The 16x16 item icons of the quad bike and its modules (Baughn 2026-12-30): the bike from the side, the floodlight,
the folding crafting table, the second seat. The 128x80 entity texture is painted in Java from the model's regions
(mods.eln.quadbike.QuadBikeTexture: ./gradlew quadBikeTexture).

usage: icon.py ITEM_TEXTURE_DIR
"""
import os
import sys

from PIL import Image, ImageDraw

BODY, FENDER, SEAT, BOX, LID = (52, 104, 188), (84, 88, 94), (58, 52, 48), (108, 118, 128), (134, 144, 154)
METAL, DARK, TYRE, LAMP, WOOD, GRAIN = (176, 182, 188), (58, 60, 64), (30, 30, 34), (255, 240, 190), (168, 124, 72), (110, 76, 40)


def new():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    return img, ImageDraw.Draw(img)


def bike():
    img, d = new()
    d.rectangle((3, 8, 12, 11), fill=DARK)       # chassis and engine
    d.line((5, 10, 10, 10), fill=(90, 92, 96))
    d.rectangle((1, 7, 5, 8), fill=BODY)         # the nose, the tail
    d.rectangle((10, 7, 14, 8), fill=BODY)
    d.line((0, 7, 4, 7), fill=FENDER)
    d.line((11, 7, 15, 7), fill=FENDER)
    d.point((0, 8), fill=LAMP)
    d.line((6, 7, 9, 7), fill=SEAT)              # the saddle
    d.line((5, 4, 5, 6), fill=METAL)             # stem and bars
    d.line((4, 4, 6, 4), fill=TYRE)
    d.rectangle((11, 3, 15, 6), fill=BOX)        # the cargo box
    d.line((11, 3, 15, 3), fill=LID)
    for x in (3, 12):                            # the wheels
        d.rectangle((x - 2, 10, x + 2, 14), fill=TYRE)
        d.line((x - 1, 9, x + 1, 9), fill=TYRE)
        d.line((x - 1, 15, x + 1, 15), fill=TYRE)
        d.rectangle((x - 1, 11, x + 1, 13), fill=METAL)
        d.point((x, 12), fill=DARK)
    return img


def floodlight():
    img, d = new()
    d.rectangle((2, 2, 13, 9), fill=DARK)
    d.rectangle((3, 3, 12, 8), fill=LAMP)
    d.line((4, 4, 6, 4), fill=(255, 255, 240))
    d.rectangle((7, 10, 8, 13), fill=METAL)
    d.rectangle((5, 14, 10, 14), fill=METAL)
    return img


def table():
    img, d = new()
    d.rectangle((2, 2, 13, 10), fill=WOOD)
    for x in (5, 10):
        d.line((x, 2, x, 10), fill=GRAIN)
    for y in (4, 8):
        d.line((2, y, 13, y), fill=GRAIN)
    d.line((3, 11, 7, 15), fill=METAL)           # the folding legs, crossed
    d.line((12, 11, 8, 15), fill=METAL)
    return img


def seat():
    img, d = new()
    d.rectangle((2, 7, 13, 10), fill=SEAT)
    d.line((3, 6, 12, 6), fill=(84, 76, 70))
    d.line((6, 7, 6, 10), fill=(40, 36, 34))
    d.line((10, 7, 10, 10), fill=(40, 36, 34))
    d.rectangle((3, 11, 12, 11), fill=METAL)
    for x in (4, 11):
        d.line((x, 12, x, 13), fill=METAL)
    return img


if __name__ == "__main__":
    for name, img in {"quad_bike": bike(), "quad_bike_floodlight": floodlight(), "quad_bike_table": table(), "quad_bike_seat": seat()}.items():
        img.save(os.path.join(sys.argv[1], name + ".png"))
