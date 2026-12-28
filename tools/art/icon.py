#!/usr/bin/env python3
"""Draws the launcher icon, its adaptive layers and the 320x180 Android TV banner."""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

RES = Path(__file__).resolve().parents[2] / "app/src/main/res"
S = 4  # supersampling


def field(w, h):
    y, x = np.mgrid[0:h, 0:w]
    x, y = x / w, y / h
    acc, total = np.zeros((h, w, 3)), np.full((h, w), 1e-3)
    for cx, cy, r, c in ((0.05, 0.0, 0.55, (255, 120, 105)), (0.95, 0.05, 0.6, (255, 178, 92)), (0.0, 1.0, 0.6, (110, 44, 160)), (1.0, 1.0, 0.6, (214, 58, 120))):
        k = np.exp(-(((x - cx) ** 2 + (y - cy) ** 2) / r**2))
        acc += k[..., None] * (np.array(c) / 255) ** 2.2
        total += k
    return Image.fromarray(((acc / total[..., None]) ** (1 / 2.2) * 255).astype(np.uint8)).convert("RGBA")


def mark(size, cx, cy, r):
    """An orchard seen from above: a ring of eight fruits around one."""
    layer = Image.new("RGBA", size)
    d = ImageDraw.Draw(layer)
    for i in range(8):
        a = i * np.pi / 4 + np.pi / 8
        x, y, q = cx + np.cos(a) * r, cy + np.sin(a) * r, r * 0.27
        d.ellipse((x - q, y - q, x + q, y + q), fill=(255, 255, 255, 236))
    q = r * 0.40
    d.ellipse((cx - q, cy - q, cx + q, cy + q), fill=(255, 255, 255, 255))
    shadow = Image.new("RGBA", size, (70, 10, 60, 0))
    shadow.putalpha(layer.getchannel("A").filter(ImageFilter.GaussianBlur(r * 0.10)).point(lambda v: v * 0.42))
    out = Image.new("RGBA", size)
    out.alpha_composite(shadow, (0, int(r * 0.07)))
    out.alpha_composite(layer)
    return out


def save(im, path, size, **kw):
    path.parent.mkdir(parents=True, exist_ok=True)
    im.resize(size, Image.LANCZOS).save(path, **kw)


n = 432 * 2
save(field(n, n), RES / "drawable-nodpi/ic_launcher_background.webp", (432, 432), quality=92)
save(mark((n, n), n / 2, n / 2, n * 0.185), RES / "drawable-nodpi/ic_launcher_foreground.webp", (432, 432), quality=92)

w, h = 640 * 2, 360 * 2
banner = field(w, h)
banner.alpha_composite(mark((w, h), w * 0.235, h * 0.5, h * 0.20))
font = ImageFont.truetype(str(RES / "font/inter_variable.ttf"), int(h * 0.235))
font.set_variation_by_axes([32, 680])
ImageDraw.Draw(banner).text((w * 0.40, h * 0.49), "Orchard", font=font, fill="white", anchor="lm")
save(banner.convert("RGB"), RES / "drawable-xhdpi/banner.webp", (640, 360), quality=92)
