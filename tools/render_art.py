#!/usr/bin/env python3
"""Draws Chloride's mod icon and README banner with Pillow. Original artwork, no external assets.

The emblem is a halite (rock salt, NaCl) hopper crystal: an isometric cube whose faces step inwards in square
terraces, the way real salt crystals grow. It is drawn at 8x and box-filtered down, so the edges stay crisp.

    python3 tools/render_art.py            # writes both files
    python3 tools/render_art.py --icon     # only src/main/resources/assets/chloride/icon.png (128x128)
    python3 tools/render_art.py --banner   # only docs/images/banner.png (1280x420)

Fonts: Lato (Black/Bold/Regular) if installed, otherwise DejaVu Sans; pass --font-dir to use another folder.
"""
import argparse
import math
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
ICON = ROOT / "src/main/resources/assets/chloride/icon.png"
BANNER = ROOT / "docs/images/banner.png"
FONT_DIRS = [Path("/usr/share/fonts/truetype/lato"), Path("/usr/share/fonts/truetype/dejavu"),
             Path("/usr/share/fonts/TTF"), Path("/Library/Fonts"), Path("C:/Windows/Fonts")]

# salt-crystal palette: pale mint tops, teal sides, a deep sea-green shade
TOP = [(214, 250, 238), (186, 241, 224), (160, 230, 210), (136, 218, 196)]
LEFT = [(116, 210, 186), (96, 192, 170), (78, 174, 156), (62, 156, 142)]
RIGHT = [(44, 128, 124), (36, 110, 110), (30, 94, 98), (24, 80, 88)]
EDGE = (236, 255, 248)
TILE_TOP = (22, 34, 52)
TILE_BOTTOM = (10, 15, 26)


def font(names, size, font_dir=None):
    dirs = ([Path(font_dir)] if font_dir else []) + FONT_DIRS
    for name in names:
        for d in dirs:
            path = d / name
            if path.exists():
                return ImageFont.truetype(str(path), size)
    raise SystemExit(f"none of {names} found; install Lato or DejaVu Sans, or pass --font-dir")


def vertical_gradient(size, top, bottom):
    w, h = size
    grad = Image.new("RGBA", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        grad.putpixel((0, y), tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)) + (255,))
    return grad.resize((w, h), Image.Resampling.NEAREST)


def lerp(p, q, t):
    return (p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)


def quad_inset(quad, t):
    """The quad shrunk towards its centre by the fraction t (a square terrace on an isometric face)."""
    cx = sum(p[0] for p in quad) / 4
    cy = sum(p[1] for p in quad) / 4
    return [lerp(p, (cx, cy), t) for p in quad]


def crystal(draw, cx, cy, s, steps=4, edge_width=1.0):
    """A hopper cube centred on its front vertex (cx, cy), edge length s. Returns its outline polygon."""
    k = math.cos(math.radians(30)) * s
    top = [(cx, cy - s), (cx + k, cy - s / 2), (cx, cy), (cx - k, cy - s / 2)]
    left = [(cx - k, cy - s / 2), (cx, cy), (cx, cy + s), (cx - k, cy + s / 2)]
    right = [(cx, cy), (cx + k, cy - s / 2), (cx + k, cy + s / 2), (cx, cy + s)]
    for face, ramp in ((top, TOP), (left, LEFT), (right, RIGHT)):
        for i in range(steps):
            draw.polygon(quad_inset(face, i * 0.19), fill=ramp[i])
        # terrace rims: a lighter line on the edge facing the light
        for i in range(1, steps):
            q = quad_inset(face, i * 0.19)
            rim = tuple(min(255, c + 22) for c in ramp[i - 1])
            draw.line([q[3], q[0], q[1]] if face is top else [q[0], q[3]] if face is left else [q[0], q[1]],
                      fill=rim, width=max(1, round(edge_width * 0.6)))
    outline = [top[0], top[1], right[2], left[2], left[3], top[3]]
    w = max(1, round(edge_width))
    draw.line([top[3], top[0], top[1]], fill=EDGE, width=w, joint="curve")
    draw.line([top[3], top[2], top[1]], fill=(200, 246, 230), width=max(1, w // 2 + 1))
    draw.line([top[2], left[2]], fill=(170, 236, 216), width=max(1, w // 2 + 1))
    return outline


def emblem(size, tile=True):
    """The icon at size x size: a dark rounded tile with a cluster of three salt crystals."""
    ss = 8
    n = size * ss
    img = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    if tile:
        mask = Image.new("L", (n, n), 0)
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, n - 1, n - 1), radius=round(n * 0.2), fill=255)
        bg = vertical_gradient((n, n), TILE_TOP, TILE_BOTTOM)
        glow = Image.new("RGBA", (n, n), (0, 0, 0, 0))
        ImageDraw.Draw(glow).ellipse((n * 0.12, n * 0.14, n * 0.88, n * 0.9), fill=(60, 200, 170, 95))
        bg.alpha_composite(glow.filter(ImageFilter.GaussianBlur(n * 0.12)))
        img.paste(bg, (0, 0), mask)
        rim = ImageDraw.Draw(img)
        rim.rounded_rectangle((ss, ss, n - 1 - ss, n - 1 - ss), radius=round(n * 0.2) - ss,
                              outline=(70, 110, 120, 255), width=ss)
    layer = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    u = n / 128
    ew = 2.2 * u
    # back-left small crystal, back-right medium, front large: painter's order back to front
    crystal(d, 94 * u, 62 * u, 22 * u, steps=3, edge_width=ew)
    crystal(d, 54 * u, 74 * u, 36 * u, steps=4, edge_width=ew * 1.2)
    crystal(d, 96 * u, 100 * u, 15 * u, steps=2, edge_width=ew)
    shadow = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).ellipse((18 * u, 100 * u, 114 * u, 120 * u), fill=(0, 0, 0, 120))
    img.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(4 * u)))
    img.alpha_composite(layer)
    return img.reduce(ss)


def render_icon():
    icon = emblem(128)
    ICON.parent.mkdir(parents=True, exist_ok=True)
    icon.save(ICON, optimize=True)
    print(f"wrote {ICON.relative_to(ROOT)} {icon.size}")


def render_banner(font_dir=None):
    W, H, S = 1280, 420, 2
    img = Image.new("RGBA", (W * S, H * S), (10, 14, 24, 255))

    def b(x1, y1, x2, y2):
        return tuple(round(v * S) for v in (x1, y1, x2, y2))

    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    g = ImageDraw.Draw(glow)
    g.ellipse(b(-60, 10, 420, 470), fill=(40, 170, 150, 80))
    g.ellipse(b(820, -200, 1400, 260), fill=(30, 90, 140, 70))
    g.ellipse(b(1000, 220, 1420, 560), fill=(60, 160, 120, 45))
    img.alpha_composite(glow.filter(ImageFilter.GaussianBlur(80 * S)))

    # faint isometric lattice on the right: chunk sections, the unit Chloride's visibility graph walks
    lat = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ld = ImageDraw.Draw(lat)
    step = 46
    k = math.tan(math.radians(30))
    for i in range(-30, 40):
        x0 = 700 + i * step
        ld.line([(x0 * S, 0), ((x0 + H / k) * S, H * S)], fill=(120, 200, 190, 22), width=S)
        ld.line([(x0 * S, 0), ((x0 - H / k) * S, H * S)], fill=(120, 200, 190, 22), width=S)
    fade = Image.linear_gradient("L").rotate(90).resize(img.size)  # 0 on the left edge, 255 on the right
    fade = fade.point(lambda v: max(0, min(255, int(v * 1.9 - 200))))
    lat.putalpha(Image.composite(lat.getchannel("A"), Image.new("L", img.size, 0), fade))
    img.alpha_composite(lat)

    em = emblem(272)
    img.alpha_composite(em.resize((272 * S, 272 * S), Image.Resampling.LANCZOS), dest=(56 * S, 74 * S))

    d = ImageDraw.Draw(img)
    d.line([(372 * S, 60 * S), (372 * S, 360 * S)], fill=(40, 56, 74, 255), width=S)

    hero = font(["Lato-Black.ttf", "DejaVuSans-Bold.ttf"], 92 * S, font_dir)
    sub = font(["Lato-Regular.ttf", "DejaVuSans.ttf"], 25 * S, font_dir)
    chip = font(["Lato-Bold.ttf", "DejaVuSans-Bold.ttf"], 15 * S, font_dir)
    num = font(["Lato-Black.ttf", "DejaVuSans-Bold.ttf"], 30 * S, font_dir)
    cap = font(["Lato-Regular.ttf", "DejaVuSans.ttf"], 14 * S, font_dir)

    def text(x, y, s, f, fill):
        d.text((x * S, y * S), s, font=f, fill=fill, anchor="lt")

    text(418, 58, "Chloride", hero, (244, 252, 249))
    d.rounded_rectangle(b(420, 166, 456, 170), radius=2 * S, fill=(120, 230, 200))
    d.rounded_rectangle(b(462, 166, 478, 170), radius=2 * S, fill=(90, 170, 220))
    text(418, 186, "Clean-room terrain renderer for Minecraft 26.3", sub, (196, 214, 222))

    x = 418
    for label, color in (("v0.1.0+26.3", (120, 230, 200)), ("Fabric", (219, 208, 180)), ("Vulkan", (160, 200, 255)),
                         ("MIT", (130, 225, 150))):
        w = d.textlength(label, font=chip) / S + 22
        d.rounded_rectangle(b(x, 226, x + w, 252), radius=13 * S, outline=color + (255,), width=S,
                            fill=(16, 24, 36, 255))
        text(x + 11, 231, label, chip, color)
        x += w + 10

    metrics = (("+27 %", "Forest pan, RD 32, vs Sodium", (150, 240, 210)),
               ("½ CPU", "of Sodium\u2019s while flying, RD 20", (170, 210, 255)),
               ("200×", "less fade-in upload (Fade Lane)", (236, 226, 170)))
    for i, (value, label, color) in enumerate(metrics):
        x0 = 418 + i * 262
        d.rounded_rectangle(b(x0, 280, x0 + 246, 354), radius=10 * S, fill=(17, 26, 40, 255),
                            outline=(44, 62, 82, 255), width=S)
        text(x0 + 16, 290, value, num, color)
        text(x0 + 16, 330, label, cap, (176, 194, 206))

    d.rectangle(b(0, 0, W - 0.5, H - 0.5), outline=(36, 50, 68, 255), width=S)
    out = img.reduce(S).convert("RGB")
    BANNER.parent.mkdir(parents=True, exist_ok=True)
    out.save(BANNER, optimize=True)
    print(f"wrote {BANNER.relative_to(ROOT)} {out.size}")


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--icon", action="store_true")
    ap.add_argument("--banner", action="store_true")
    ap.add_argument("--font-dir")
    a = ap.parse_args()
    both = not a.icon and not a.banner
    if a.icon or both:
        render_icon()
    if a.banner or both:
        render_banner(a.font_dir)


if __name__ == "__main__":
    main()
