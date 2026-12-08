#!/usr/bin/env python3
"""Pixel comparison of two screenshots (PIL only): share of pixels where a channel differs by more than 0 / 8 / 32, where the
big differences are (sixths of the picture from the top), and an optional diff picture.
  shotdiff.py a.png b.png [diff.png]"""
import sys
from PIL import Image, ImageChops

a = Image.open(sys.argv[1]).convert("RGB")
b = Image.open(sys.argv[2]).convert("RGB")
assert a.size == b.size, (a.size, b.size)
w, h = a.size
d = ImageChops.difference(a, b)
r, g, bl = d.split()
m = ImageChops.lighter(ImageChops.lighter(r, g), bl)   # per pixel: largest channel difference
hist = m.histogram()
tot = w * h
share = lambda t: sum(hist[t + 1:]) / tot * 100
big = m.point(lambda v: 255 if v > 32 else 0)
rows = []
for i in range(6):
    part = big.crop((0, i * h // 6, w, (i + 1) * h // 6))
    rows.append(f"{part.histogram()[255] / (part.size[0] * part.size[1]) * 100:.2f}")
black = lambda im: im.convert("L").point(lambda v: 255 if v == 0 else 0).histogram()[255] / tot * 100
print(f"{sys.argv[1].split('/')[-1]} vs {sys.argv[2].split('/')[-1]}: {w}x{h}  >0: {share(0):.3f} %  >8: {share(8):.3f} %  >32: {share(32):.3f} %"
      f"  | >32 per sjettedel ovenfra: {' '.join(rows)}  | bbox >32: {big.getbbox()}  | helt svarte piksler a/b: {black(a):.3f} % / {black(b):.3f} %")
if len(sys.argv) > 3:
    m.point(lambda v: min(255, v * 4)).save(sys.argv[3])
