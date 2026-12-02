#!/usr/bin/env python3
"""Writes the voxel cables' rimmed jacket sprites (textures/block/cable/rim/<base>_<width>.png). Needs Pillow (nix develop).

Usage: python3 -I tools/cable_rim_sprites.py src/main/resources/assets/eln/textures/block/cable

Baughn 2026-12-02 (the cable look, BONDED): a dark rim along every jacket's edges, so cables side by side or stacked read
as separate bodies. VoxelGeometry.cable maps a jacket's strip across the sprite's u: 1/32 a voxel across the top from
u = 0.25, then 1/16 a voxel of depth down each side. So a rim RIM voxels wide lands on the same texels only for one
width: one sprite per base and width (1..4 voxels). Each is its base scaled up to 128x64 (nearest; 4 texels a voxel on
the top), darkened to DARK where the strip is within RIM of a top edge or within RIM of depth below it.
CableRimSpriteTest checks the files against the same rule: change both together.
"""
import os, sys
from PIL import Image

BASES = ["cable", "cablevhv", "cable1kv", "thermal"]
W, H = 128, 64
RIM = 0.25
DARK = 0.45


def rim(u, half):
    """Is the strip's texel column at u (0..1) on the rim of a cable `half` voxels either side of its centre line?"""
    d = abs(u - 0.25) * 32
    return u < 0.5 and half - RIM < d < half + 2 * RIM


def main(folder):
    out = os.path.join(folder, "rim")
    os.makedirs(out, exist_ok=True)
    for base in BASES:
        src = Image.open(os.path.join(folder, base + ".png")).convert("RGBA").resize((W, H), Image.NEAREST)
        for width in range(1, 5):
            img = src.copy()
            px = img.load()
            for x in range(W):
                if not rim((x + 0.5) / W, width / 2):
                    continue
                for y in range(H):
                    r, g, b, a = px[x, y]
                    px[x, y] = (int(r * DARK + 0.5), int(g * DARK + 0.5), int(b * DARK + 0.5), a)
            img.save(os.path.join(out, "%s_%d.png" % (base, width)))


if __name__ == "__main__":
    main(sys.argv[1])
