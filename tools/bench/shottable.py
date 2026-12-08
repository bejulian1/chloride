#!/usr/bin/env python3
"""Markdown table of the control pictures: share of pixels where a channel differs by more than 32 (and > 8) from vanilla s1,
per view, for every config that has a picture.  Also the share of completely black pixels (holes show up as such)."""
import os, sys
from PIL import Image, ImageChops
S = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out", "shots")
views = [(s, rd, v) for s in "AB" for rd in (12, 20) for v in ("shot", "shot2")]
cols = [("vanilla-s2", "Vanilje mot vanilje (ny start)"), ("chloride-nograss-s1", "Chloride F2.5, Better Grass av"), ("chloride-s1", "Chloride F2.5 (standard, Better Grass Fin)"),
        ("chloride-stack-s1", "Chloride F2.5 + AI-stakk"), ("sodium-s1", "Sodium")]
def diff(a, b):
    a = Image.open(a).convert("RGB"); b = Image.open(b).convert("RGB")
    d = ImageChops.difference(a, b); r, g, bl = d.split()
    h = ImageChops.lighter(ImageChops.lighter(r, g), bl).histogram(); tot = a.size[0] * a.size[1]
    return sum(h[33:]) / tot * 100, sum(h[9:]) / tot * 100
f = lambda v: f"{v:.3f}".replace(".", ",")
have = [c for c in cols if os.path.exists(os.path.join(S, f"{c[0]}-A_rd12_shot.png"))]
print("**Kontrollbilder mot vanilje (andel piksler der en fargekanal avviker mer enn 32 av 255; i parentes: mer enn 8)**\n")
print("| Scene | RD | Utsnitt | " + " | ".join(c[1] for c in have) + " |")
print("|---|--:|---|" + "--:|" * len(have))
worst = {c[0]: 0.0 for c in have}
for s, rd, v in views:
    row = []
    for c, _ in have:
        p = os.path.join(S, f"{c}-{s}_rd{rd}_{v}.png")
        if not os.path.exists(p): row.append("–"); continue
        a, b = diff(os.path.join(S, f"vanilla-s1-{s}_rd{rd}_{v}.png"), p)
        worst[c] = max(worst[c], a)
        row.append(f"{f(a)} % ({f(b)} %)")
    print(f"| {s} | {rd} | {'kameraet i scenen' if v == 'shot' else 'snudd 135°, ned 28°'} | " + " | ".join(row) + " |")
print("| | | **Størst** | " + " | ".join(f"**{f(worst[c])} %**" for c, _ in have) + " |")
