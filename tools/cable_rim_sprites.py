#!/usr/bin/env python3
"""Writes the voxel cables' rimmed jacket sprites (textures/block/cable/rim/<base>_<width>.png). Needs Pillow (nix develop).

Usage: python3 -I tools/cable_rim_sprites.py src/main/resources/assets/eln/textures/block/cable

Baughn 2026-12-02 (the cable look, BONDED): a dark rim along every jacket's edges, so cables side by side or stacked read
as separate bodies. VoxelGeometry.cable maps a jacket's strip across the sprite's u: 1/32 a voxel across the top from
u = 0.25, then 1/16 a voxel of depth down each side. So a rim RIM voxels wide lands on the same texels only for one
width: one sprite per base and width (1..4 voxels). Each is its base scaled up to 128x64 (nearest; 4 texels a voxel on
the top), darkened to DARK where the strip is within RIM of a top edge or within RIM of depth below it.
Baughn 2026-12-03 (msg 1578005948591644854): every cable striped, so a crossing shows which way each runs. The plain
bases (STRIPED: cable, thermal) get black stripes along the cable, 80:20: a stripe STRIPE * PERIOD voxels wide every
PERIOD voxels of the jacket's girth (across the top, then on down the sides), PERIOD / 2 either side of the centre
line (a stripe on it would straddle two texels). VHV keeps its
own stripes and the 1 kV cable its twist.
CableRimSpriteTest checks the files against the same rule: change both together.
"""
import os, sys
from PIL import Image

BASES = ["cable", "cablevhv", "cable1kv", "thermal"]
W, H = 128, 64
RIM = 0.25
DARK = 0.45
STRIPED = ["cable", "thermal"]
PERIOD = 1.25
STRIPE = 0.2
BLACK = 0.2


def rim(u, half):
    """Is the strip's texel column at u (0..1) on the rim of a cable `half` voxels either side of its centre line?"""
    d = abs(u - 0.25) * 32
    return u < 0.5 and half - RIM < d < half + 2 * RIM


def stripe(u, half):
    """Is the strip's texel column at u (0..1) on a stripe of a cable `half` voxels either side of its centre line?"""
    d = abs(u - 0.25) * 32
    s = d if d <= half else half + (d - half) / 2   # (the girth: u runs 1/32 a voxel on top, 1/16 down the sides)
    return u < 0.5 and abs(s % PERIOD - PERIOD / 2) < STRIPE * PERIOD / 2


def main(folder):
    out = os.path.join(folder, "rim")
    os.makedirs(out, exist_ok=True)
    for base in BASES:
        src = Image.open(os.path.join(folder, base + ".png")).convert("RGBA").resize((W, H), Image.NEAREST)
        for width in range(1, 5):
            img = src.copy()
            px = img.load()
            for x in range(W):
                u = (x + 0.5) / W
                f = 1.0
                if base in STRIPED and stripe(u, width / 2):
                    f = BLACK
                elif rim(u, width / 2):
                    f = DARK
                if f == 1.0:
                    continue
                for y in range(H):
                    r, g, b, a = px[x, y]
                    px[x, y] = (int(r * f + 0.5), int(g * f + 0.5), int(b * f + 0.5), a)
            img.save(os.path.join(out, "%s_%d.png" % (base, width)))


if __name__ == "__main__":
    main(sys.argv[1])
