"""Make EA's burnt-device ash overlay: python3 ash_texture.py OUT.png [size]. Tileable RGBA: translucent char with
lighter ash flecks and see-through cracks, drawn alpha-blended over a burnt device (GlFrame soot pass)."""
import math, random, sys
from PIL import Image

def noise(n, cells, seed):
    rnd = random.Random(seed)
    g = [[rnd.random() for _ in range(cells)] for _ in range(cells)]
    def f(x, y):
        fx, fy = x * cells / n, y * cells / n
        x0, y0 = int(fx) % cells, int(fy) % cells
        x1, y1 = (x0 + 1) % cells, (y0 + 1) % cells
        tx, ty = fx - int(fx), fy - int(fy)
        sx, sy = tx * tx * (3 - 2 * tx), ty * ty * (3 - 2 * ty)
        a = g[y0][x0] + (g[y0][x1] - g[y0][x0]) * sx
        b = g[y1][x0] + (g[y1][x1] - g[y1][x0]) * sx
        return a + (b - a) * sy
    return f

def fbm(n, seed, octaves, base=4):
    fs = [(noise(n, base * 2 ** o, seed + o), 0.5 ** o) for o in range(octaves)]
    tot = sum(w for _, w in fs)
    return lambda x, y: sum(f(x, y) * w for f, w in fs) / tot

out = sys.argv[1]
n = int(sys.argv[2]) if len(sys.argv) > 2 else 128
char, ash, crack = fbm(n, 11, 5), fbm(n, 47, 3, 8), fbm(n, 91, 3)
rnd = random.Random(5)
img = Image.new("RGBA", (n, n))
for y in range(n):
    for x in range(n):
        c, a, k = char(x, y), ash(x, y), crack(x, y)
        grain = rnd.uniform(-0.04, 0.04)
        if a > 0.6:      # light grey ash flecks
            t = min(1, (a - 0.6) / 0.1)
            v = 0.45 + 0.25 * t + grain
            rgb, al = (v, v * 0.97, v * 0.93), 0.55 + 0.3 * t
        else:             # char: dark, thicker where c is high
            v = 0.06 + 0.06 * c + grain
            rgb, al = (v * 1.1, v, v * 0.9), 0.3 + 0.4 * c
        if abs(k - 0.5) < 0.025:   # thin cracks where the device shows through
            al *= 0.35
        img.putpixel((x, y), tuple(max(0, min(255, int(255 * q))) for q in (*rgb, al)))
img.save(out)
