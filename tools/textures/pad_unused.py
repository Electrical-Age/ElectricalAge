#!/usr/bin/env python3
"""Fill the texels of a model's texture that no face uses with the nearest used texel's colour.

A pixel on the very edge of a face can sample the texel just outside it, so a loud fill colour there (magenta, black)
shows as stray pixels along the model's edges. No used texel changes, so the model looks the same otherwise.

    pad_unused.py MODEL.obj TEXTURE.png...     (needs Pillow; rewrites the textures)
"""
import sys

from PIL import Image

SUB = 16  # samples a side in each texel
MAGENTA = (255, 0, 255)  # never a model's own colour here: a fill even where a face touches it


def triangles(obj):
    uv, tris = [], []
    for line in open(obj, encoding="utf-8"):
        w = line.split()
        if not w:
            continue
        if w[0] == "vt":
            uv.append((float(w[1]), 1 - float(w[2])))
        elif w[0] == "f":
            p = [c.split("/") for c in w[1:]]
            if all(len(c) > 1 and c[1] for c in p):
                t = [uv[int(c[1]) - 1] for c in p]
                tris += [(t[0], t[i], t[i + 1]) for i in range(1, len(t) - 1)]
    return tris


def used(tris, w, h):
    """The texels with a sample inside a face (or on its edge)."""
    out = set()
    for t in tris:
        (ax, ay), (bx, by), (cx, cy) = [(u * w, v * h) for u, v in t]
        area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        if area == 0:
            continue
        for y in range(max(0, int(min(ay, by, cy))), min(h, int(max(ay, by, cy)) + 1)):
            for x in range(max(0, int(min(ax, bx, cx))), min(w, int(max(ax, bx, cx)) + 1)):
                if (x, y) not in out and any(
                        min(((bx - ax) * (py - ay) - (by - ay) * (px - ax)) / area,
                            ((cx - bx) * (py - by) - (cy - by) * (px - bx)) / area,
                            ((ax - cx) * (py - cy) - (ay - cy) * (px - cx)) / area) >= 0
                        for py in (y + (j + 0.5) / SUB for j in range(SUB))
                        for px in (x + (i + 0.5) / SUB for i in range(SUB))):
                    out.add((x, y))
    return out


def main():
    tris = triangles(sys.argv[1])
    for path in sys.argv[2:]:
        im = Image.open(path).convert("RGBA")
        w, h = im.size
        px = im.load()
        keep = sorted(t for t in used(tris, w, h) if px[t][3] == 0 or px[t][:3] != MAGENTA)
        if not keep:
            sys.exit(f"{path}: no face uses this texture")
        kept = set(keep)
        fill = {(x, y): px[min(keep, key=lambda k: (k[0] - x) ** 2 + (k[1] - y) ** 2)]
                for y in range(h) for x in range(w) if (x, y) not in kept}
        for t, c in fill.items():
            px[t] = c
        im.save(path, optimize=True)
        print(f"{path}: {len(keep)} texels used, {len(fill)} filled")


main()
