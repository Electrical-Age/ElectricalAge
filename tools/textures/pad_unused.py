#!/usr/bin/env python3
"""Fill the loud unused texels of a model's texture with the nearest used texel's colour.

A pixel on the very edge of a face can sample the texel just outside it, so a loud fill colour there (magenta, black)
shows as stray pixels along the model's edges. Only texels of the fill colour that no face uses change, and no transparent one.

    pad_unused.py FILL TEXTURE.png MODEL.obj...     (needs Pillow; rewrites the texture)

FILL is a hex colour, e.g. ff00ff. Give every OBJ that uses the texture: a texel only a missing one uses counts as unused.
"""
import sys

from PIL import Image

SUB = 16  # samples a side in each texel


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
    """The texels with a sample inside a face (or on its edge), and those a flat (zero-area) one's corners touch; UVs wrap."""
    out = set()
    for t in tris:
        (ax, ay), (bx, by), (cx, cy) = [(u * w, v * h) for u, v in t]
        area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
        if abs(area) < 1e-9:
            out.update((int(x // 1) % w, int(y // 1) % h) for x, y in ((ax, ay), (bx, by), (cx, cy)))
            continue
        for y in range(int(min(ay, by, cy) // 1), int(max(ay, by, cy) // 1) + 1):
            for x in range(int(min(ax, bx, cx) // 1), int(max(ax, bx, cx) // 1) + 1):
                if (x % w, y % h) not in out and any(
                        min(((bx - ax) * (py - ay) - (by - ay) * (px - ax)) / area,
                            ((cx - bx) * (py - by) - (cy - by) * (px - bx)) / area,
                            ((ax - cx) * (py - cy) - (ay - cy) * (px - cx)) / area) >= 0
                        for py in (y + (j + 0.5) / SUB for j in range(SUB))
                        for px in (x + (i + 0.5) / SUB for i in range(SUB))):
                    out.add((x % w, y % h))
    return out


def main():
    loud = tuple(bytes.fromhex(sys.argv[1]))
    path = sys.argv[2]
    im = Image.open(path).convert("RGBA")
    w, h = im.size
    px = im.load()
    keep = used([t for obj in sys.argv[3:] for t in triangles(obj)], w, h)
    if not keep:
        sys.exit(f"{path}: no face uses this texture")
    fill = {(x, y): px[min(sorted(keep), key=lambda k: (k[0] - x) ** 2 + (k[1] - y) ** 2)]
            for y in range(h) for x in range(w) if (x, y) not in keep and px[x, y][:3] == loud and px[x, y][3] > 0}
    for t, c in fill.items():
        px[t] = c
    if fill:
        im.save(path, optimize=True)
    print(f"{path}: {len(keep)} texels used, {len(fill)} filled")


main()
