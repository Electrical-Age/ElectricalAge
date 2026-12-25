#!/usr/bin/env python3
"""The opaque poured liquids' texture (latex, heavy oil, residue; tinted in ElnClient): crude's animation in greys, its mean
at 230 so that a tint comes out as nearly its own colour. Usage: pour_grey.py IN.png OUT.png [CONTRAST=1.0]"""
import sys
from PIL import Image

i = Image.open(sys.argv[1]).convert('RGB').convert('F')
contrast = float(sys.argv[3]) if len(sys.argv) > 3 else 1.0
d = list(i.getdata())
mean = sum(d) / len(d)
o = Image.new('L', i.size)
o.putdata([max(0, min(255, round(230 * (1 + contrast * (v / mean - 1))))) for v in d])
print(min(d), mean, max(d), '->', o.getextrema())
o.convert('RGB').save(sys.argv[2])
