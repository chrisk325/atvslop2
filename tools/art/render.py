#!/usr/bin/env python3
"""Paints Orchard's wallpapers and the demo artwork used by the UI tests. Needs numpy and pillow.

    python3 tools/art/render.py            # everything
    python3 tools/art/render.py dusk neon  # only these

All of it is synthesised here: no photographs, no third-party material.
"""
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
WALLPAPERS = ROOT / "app/src/main/res/drawable-nodpi"
DEMO = ROOT / "app/src/test/resources/art"
W, H = 1920, 1080


def rgb(hexes):
    return np.array([[int(h[i : i + 2], 16) / 255 for i in (0, 2, 4)] for h in hexes])


def ramp(t, stops, colors):
    """Colour gradient along t, interpolated in linear light so mid-tones stay clean."""
    c = rgb(colors) ** 2.2
    return np.stack([np.interp(t, stops, c[:, k]) for k in range(3)], -1)


def noise1d(x, rng, octaves=6, roughness=0.5):
    """Fractal value noise with smooth interpolation."""
    out = np.zeros_like(x)
    amp, freq, total = 1.0, 1.0, 0.0
    for _ in range(octaves):
        knots = rng.random(int(np.ceil(x.max() * freq)) + 3)
        p = x * freq
        i = p.astype(int)
        f = p - i
        f = f * f * (3 - 2 * f)
        out += amp * (knots[i] * (1 - f) + knots[i + 1] * f)
        total += amp
        amp *= roughness
        freq *= 2.03
    return out / total


def noise2d(shape, scale, rng, octaves=5, stretch=1.0):
    out = np.zeros(shape)
    amp, total = 1.0, 0.0
    for o in range(octaves):
        s = max(1.0, scale / 2**o)
        small = rng.random((int(shape[0] / s) + 3, int(shape[1] / (s * stretch)) + 3))
        layer = np.asarray(Image.fromarray((small * 65535).astype(np.uint16)).resize((shape[1], shape[0]), Image.BICUBIC), float)
        out += amp * layer / 65535
        total += amp
        amp *= 0.5
    return out / total


def grid():
    y, x = np.mgrid[0:H, 0:W]
    return x / W, y / H


def glow(img, cx, cy, radius, color, strength):
    x, y = grid()
    d = np.hypot((x - cx) * W / H, y - cy) / radius
    img += (np.exp(-(d**2) * 2.2) * strength)[..., None] * (rgb([color])[0] ** 2.2)


def disc(img, cx, cy, radius, color, soft=0.004):
    x, y = grid()
    d = np.hypot((x - cx) * W / H, y - cy)
    a = np.clip((radius - d) / soft + 0.5, 0, 1)[..., None]
    img[:] = img * (1 - a) + (rgb([color])[0] ** 2.2) * 2.6 * a


def stars(img, rng, count, floor=0.6, power=1.0):
    ys = (rng.random(count) ** 1.6 * floor * H).astype(int)
    xs = rng.integers(0, W, count)
    b = rng.random(count) ** 5 * power + 0.06
    layer = np.zeros((H, W))
    np.maximum.at(layer, (ys, xs), b)
    im = Image.fromarray((np.clip(layer, 0, 1) * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(0.9))
    img += (np.asarray(im, float) / 255 * 3.2)[..., None]


def ridge(img, rng, base, height, color, haze, freq, octaves=7, roughness=0.5, lit=None, sharp=1.0):
    """One mountain layer; `haze` tints its foot, `lit` rims slopes that face the light."""
    n = noise1d(np.linspace(0, freq, W), rng, octaves, roughness)
    if sharp != 1.0:
        n = 1 - np.abs(2 * n - 1) ** sharp
    crest = base - height * (n - 0.35)
    _, y = grid()
    depth = y - crest[None, :]
    mask = np.clip(depth * H + 0.5, 0, 1)[..., None]
    fall = np.clip(depth / 0.32, 0, 1)[..., None]
    body = (rgb([color])[0] ** 2.2) * (1 - fall) + (rgb([haze])[0] ** 2.2) * fall
    body = np.broadcast_to(body, img.shape).copy()
    if lit:
        # Light runs down diagonal spurs: read each pixel's slope from further along the crest the deeper it lies.
        slope = np.gradient(np.convolve(np.pad(crest, 4, "edge"), np.ones(9) / 9, "valid")) * W
        x = np.arange(W)[None, :]
        run = depth * H
        spur = noise1d(np.linspace(0, freq * 9, W), rng, 5, 0.6) - 0.5
        near = np.clip(x + run * 0.75, 0, W - 1).astype(int)
        far = np.clip(x - run * 0.45, 0, W - 1).astype(int)
        face = np.clip(-0.75 * slope[near] + 3.2 * spur[far] * np.clip(run / 60, 0, 1), -1, 1)
        fade = np.exp(-np.clip(depth, 0, 1) * 9)
        body += (np.clip(face, 0, 1) * fade)[..., None] * (rgb([lit])[0] ** 2.2) * 0.42
        body *= 1 - (np.clip(-face, 0, 1) * fade)[..., None] * 0.38
    img[:] = img * (1 - mask) + body * mask


def clouds(img, rng, y0, spread, color, strength, stretch=5, scale=150):
    _, y = grid()
    n = noise2d((H, W), scale, rng, 6, stretch)
    n = np.clip((n - 0.47) * 4.2, 0, 1)
    band = np.exp(-(((y - y0) / spread) ** 2))
    img += (n * band * strength)[..., None] * (rgb([color])[0] ** 2.2)


def finish(img, vignette=0.22, grain=0.006, seed=0):
    x, y = grid()
    img = img * (1 - vignette * np.clip(((x - 0.5) ** 2 * 1.5 + (y - 0.5) ** 2 * 1.7) * 2, 0, 1))[..., None]
    img = np.clip(img, 0, None)
    img = img / (1 + 0.18 * img)  # soft shoulder
    out = np.clip(img, 0, 1) ** (1 / 2.2)
    # Fine grain doubles as dither, so gradients never band on 8-bit panels.
    out += np.random.default_rng(seed).normal(0, grain, (H, W, 1))
    return Image.fromarray((np.clip(out, 0, 1) * 255).round().astype(np.uint8))


# --- scenes -----------------------------------------------------------------

def dusk(rng):
    _, y = grid()
    im = ramp(y, [0, 0.3, 0.5, 0.62, 1], ["141536", "4a3a78", "b9607f", "ffb37a", "ffb37a"])
    stars(im, rng, 500, 0.35)
    glow(im, 0.70, 0.55, 0.55, "ff9d5c", 0.9)
    disc(im, 0.70, 0.545, 0.043, "fff1d6")
    clouds(im, rng, 0.38, 0.10, "ff9a86", 0.35)
    ridge(im, rng, 0.64, 0.20, "7d5a86", "c98a92", 5, lit="ffc69a")
    ridge(im, rng, 0.73, 0.22, "4d3d6b", "85597f", 4, lit="ff9d7a")
    ridge(im, rng, 0.86, 0.22, "29244a", "3d2f58", 3.4)
    ridge(im, rng, 1.00, 0.24, "121229", "0c0c1d", 3)
    return im


def ocean(rng):
    x, y = grid()
    im = ramp(y, [0, 0.34, 0.52, 1], ["0b2a4a", "2f7fa8", "bfe6ea", "bfe6ea"])
    glow(im, 0.34, 0.47, 0.5, "fff2d0", 0.55)
    clouds(im, rng, 0.24, 0.13, "ffffff", 0.45, 4, 190)
    sea = np.clip((y - 0.52) / 0.48, 0, 1)
    water = ramp(sea, [0, 0.12, 0.5, 1], ["8fd0d8", "3d9db5", "0f5877", "05263d"])
    persp = 1 / (sea + 0.05)
    waves = np.sin(persp * 34 + 5 * noise2d((H, W), 240, rng, 4, 3)) * noise2d((H, W), 60, rng, 4, 6)
    glint = np.exp(-(((x - 0.34) / (0.05 + sea * 0.22)) ** 2)) * np.clip(waves * 1.7, 0, 1) * (1 - sea) ** 1.2
    water += (waves * 0.035 * sea)[..., None] + (glint * 1.0)[..., None] * (rgb(["fff3d8"])[0] ** 2.2)
    m = np.clip((y - 0.52) * H, 0, 1)[..., None]
    im = im * (1 - m) + water * m
    ridge_mask = im.copy()
    ridge(ridge_mask, rng, 0.545, 0.09, "3a7690", "7fbccb", 2.2)
    m2 = (y < 0.52)[..., None]
    return np.where(m2, ridge_mask, im)


def aurora(rng):
    x, y = grid()
    im = ramp(y, [0, 0.45, 0.75, 1], ["040a1c", "0a2340", "15506a", "15506a"])
    stars(im, rng, 1500, 0.7, 1.2)
    for color, y0, amp, power in (("38f2a6", 0.30, 0.16, 0.95), ("36c9e8", 0.24, 0.12, 0.55), ("b06bff", 0.16, 0.10, 0.5)):
        path = y0 + amp * (noise1d(np.linspace(0, 3.2, W), rng, 4) - 0.5) * 2
        d = y - path[None, :]
        curtain = np.where(d > 0, np.exp(-d / 0.045), np.exp(d / 0.21))
        rays = 0.45 + 0.9 * noise1d(np.linspace(0, 46, W), rng, 4, 0.7) ** 1.6
        env = np.clip(noise1d(np.linspace(0, 2.6, W), rng, 2) * 1.8 - 0.35, 0.05, 1)
        im += (curtain * (rays * env)[None, :] * power)[..., None] * (rgb([color])[0] ** 2.2)
    ridge(im, rng, 0.77, 0.20, "0d2c40", "1c5468", 5, lit="7ff0cf")
    ridge(im, rng, 0.88, 0.20, "081a2a", "0c2a3a", 4)
    ridge(im, rng, 1.0, 0.16, "030a14", "030a14", 7, roughness=0.62)
    return im


def dunes(rng):
    x, y = grid()
    im = ramp(y, [0, 0.4, 0.6, 1], ["3c6ea0", "a9c3cf", "f6dcb4", "f6dcb4"])
    glow(im, 0.2, 0.42, 0.6, "fff0cf", 0.6)
    for i, (base, h, hi, lo) in enumerate(((0.58, 0.06, "e3b382", "d9a06c"), (0.68, 0.10, "df9d63", "a9633a"), (0.82, 0.16, "cf7f45", "7d3f25"), (1.0, 0.24, "a85a30", "45201a"))):
        t = np.linspace(0, 1, W)
        crest = base - h * (0.5 + 0.5 * np.sin(t * (3.1 + i * 0.9) * 2 + rng.random() * 6)) ** 1.5 - 0.02 * noise1d(t * 3, rng, 2)
        depth = y - crest[None, :]
        mask = np.clip(depth * H * 0.8 + 0.5, 0, 1)[..., None]
        # The wind-carved ridge line splits every dune into a lit and a shaded face.
        side = np.clip((np.gradient(crest) * W * 1.4)[None, :] + depth * 3.0 + 0.15, 0, 1)
        ripples = 1 + 0.035 * np.sin(depth * 420 + 9 * np.sin(x * 9 + i)) * np.exp(-depth * 5) * (i > 0)
        body = (rgb([hi])[0] ** 2.2) * (1 - side[..., None]) + (rgb([lo])[0] ** 2.2) * side[..., None]
        im = im * (1 - mask) + body * ripples[..., None] * mask
    return im


def mesh(points, base):
    def paint(rng):
        x, y = grid()
        im = np.broadcast_to(rgb([base])[0] ** 2.2, (H, W, 3)).copy()
        wx = x + 0.13 * (noise2d((H, W), 700, rng, 2) - 0.5)
        wy = y + 0.13 * (noise2d((H, W), 700, rng, 2) - 0.5)
        total = np.full((H, W), 0.35)
        acc = im * 0.35
        for cx, cy, r, c, s in points:
            w = np.exp(-(((wx - cx) * 1.5) ** 2 + (wy - cy) ** 2) / r**2) * s
            acc += w[..., None] * (rgb([c])[0] ** 2.2)
            total += w
        return acc / total[..., None]

    return paint


graphite = mesh([(0.15, 0.1, 0.5, "4a4d57", 1), (0.85, 0.2, 0.5, "23252c", 1.2), (0.6, 0.95, 0.6, "3a3438", 1), (0.1, 0.9, 0.4, "15161a", 1.2)], "1b1c21")
bloom = mesh([(0.1, 0.2, 0.45, "ff5f8f", 1), (0.5, 0.0, 0.45, "8a4bff", 1.1), (0.95, 0.3, 0.5, "2f6bff", 1), (0.75, 1.0, 0.5, "ff9a5c", 1), (0.2, 1.0, 0.45, "3a1c71", 1.3)], "3a1c71")


def peaks(sky, sun, tones, lit, seedy=0, moon=False, snow=False):
    def paint(rng):
        _, y = grid()
        im = ramp(y, [0, 0.35, 0.62, 1], sky)
        if moon:
            stars(im, rng, 320, 0.45)
        glow(im, *sun[:2], 0.5, sun[2], 0.7)
        disc(im, sun[0], sun[1], sun[3], sun[4])
        clouds(im, rng, 0.45, 0.12, lit, 0.28)
        for i, (c, haze) in enumerate(tones):
            ridge(im, rng, 0.62 + i * 0.13, 0.30 - i * 0.02, c, haze, 4.6 - i * 0.6, 8, 0.52, lit=lit if i < 2 else None, sharp=1.25 if i < 2 else 1.0)
        if snow:
            for size, count, power in ((1.1, 90, 0.35), (2.4, 30, 0.5)):
                layer = np.zeros((H, W))
                layer[rng.integers(0, H, count), rng.integers(0, W, count)] = 255
                flakes = np.asarray(Image.fromarray(layer.astype(np.uint8)).filter(ImageFilter.GaussianBlur(size)), float) / 255
                im += (flakes * size**2 * power)[..., None]
        return im

    return paint


def city(sky, lights, horizon, reflect=True):
    """A skyline over water at night, lit windows and all."""
    def paint(rng):
        x, y = grid()
        im = ramp(y, [0, 0.4, 0.66, 1], sky)
        glow(im, 0.55, 0.66, 0.6, horizon, 0.7)
        shore = 0.68
        for layer, (tone, height, count) in enumerate(((0.11, 0.30, 46), (0.05, 0.40, 34))):
            edges = np.sort(rng.random(count) * W).astype(int)
            for a, b in zip(edges[:-1], edges[1:]):
                bw = min(b - a, 120)
                if bw < 14:
                    continue
                middle = np.exp(-(((a / W - 0.55) / 0.3) ** 2))
                top = int((shore - height * (0.2 + 0.8 * rng.random() * (0.35 + 0.65 * middle))) * H)
                bottom = int(shore * H)
                shade = (rgb([horizon])[0] ** 2.2) * tone + 0.004
                im[top:bottom, a : a + bw] = shade
                cols, rows = max(1, bw // 9), max(1, (bottom - top) // 13)
                lit = rng.random((rows, cols)) < 0.34
                tint = rgb([lights[rng.integers(len(lights))]])[0] ** 2.2
                for r, c in zip(*np.nonzero(lit)):
                    yy, xx = top + 5 + r * 13, a + 3 + c * 9
                    im[yy : yy + 5, xx : min(xx + 4, a + bw - 2)] = tint * (0.25 + rng.random() * 0.75)
        if reflect:
            n = int((1 - shore) * H)
            s = int(shore * H)
            mirror = im[s - n : s][::-1].copy()
            for r in range(n):
                mirror[r] = np.roll(mirror[r], int(6 * np.sin(r * 0.6) * (r / n) * 4 + rng.normal(0, 1.5)), 0)
            soft = Image.fromarray((np.clip(mirror, 0, 1) * 255).astype(np.uint8)).filter(ImageFilter.BoxBlur(2))
            fade = np.linspace(0.62, 0.12, n)[:, None, None]
            im[s : s + n] = np.asarray(soft, float) / 255 * fade + (rgb([sky[0]])[0] ** 2.2) * (1 - fade)
        bloomed = Image.fromarray((np.clip(im, 0, 1) * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(14))
        return im + np.asarray(bloomed, float) / 255 * 0.55

    return paint


def planet(sky, body, ring=None):
    def paint(rng):
        x, y = grid()
        im = ramp(y, [0, 1], sky)
        neb = np.clip(noise2d((H, W), 520, rng, 6) - 0.42, 0, 1) * 1.6
        im += neb[..., None] * (rgb([body[1]])[0] ** 2.2) * 0.5
        stars(im, rng, 2600, 1.0, 1.3)
        cx, cy, r = 0.72, 0.52, 0.36
        px, py = (x - cx) * W / H / r, (y - cy) / r
        rr = px**2 + py**2
        pz = np.sqrt(np.clip(1 - rr, 0, 1))
        light = np.clip(-0.62 * px - 0.45 * py + 0.64 * pz, 0, 1) ** 0.9
        lat = py * 0.96 + 0.28 * px
        knots = noise1d(np.linspace(0, 16, 4096), rng, 5, 0.6)
        band = np.interp(np.clip((lat + 1.3) / 2.6, 0, 1), np.linspace(0, 1, 4096), knots) + 0.10 * (noise2d((H, W), 120, rng, 5, 3) - 0.5)
        surf = ramp(np.clip((band - 0.25) * 2, 0, 1), [0, 0.5, 1], body)
        ball = surf * light[..., None] * 1.25 + 0.004
        m = np.clip((1 - np.sqrt(rr)) * r * H, 0, 1)[..., None]
        atmo = np.exp(-np.abs(np.sqrt(rr) - 1) * 16) * np.clip(-0.62 * px - 0.45 * py + 0.35, 0, 1)
        im = im * (1 - m) + ball * m + atmo[..., None] * (rgb([body[2]])[0] ** 2.2) * 0.5
        if ring:
            u, v = px * 0.96 - py * 0.28, px * 0.28 + py * 0.96
            q = np.hypot(u, v / 0.24)
            tex = np.interp(q, np.linspace(1.25, 2.3, 1500), noise1d(np.linspace(0, 60, 1500), rng, 4, 0.7), left=0, right=0)
            a = np.clip((q - 1.25) * 40, 0, 1) * np.clip((2.3 - q) * 12, 0, 1) * np.clip(tex * 1.5 - 0.25, 0, 0.9)
            a = np.where((v < 0) & (rr < 1), 0, a)
            im = im * (1 - a[..., None]) + a[..., None] * (rgb([ring])[0] ** 2.2)
        return im

    return paint


def lanterns(rng):
    x, y = grid()
    im = ramp(y, [0, 0.5, 0.7, 1], ["0e1030", "39275e", "b4577a", "2a1838"])
    ridge(im, rng, 0.72, 0.12, "2a1c45", "4a2b57", 4)
    n = int(0.3 * H)
    im[-n:] = im[H - 2 * n : H - n][::-1] * 0.55
    for _ in range(46):
        d = rng.random() ** 1.7
        cx, cy, s = rng.random(), 0.08 + rng.random() * 0.60, 0.006 + 0.034 * d
        gx, gy = (x - cx) * W / H / s, (y - cy) / (s * 1.35)
        shape = np.clip((1 - (np.abs(gx) ** 3 + np.abs(gy) ** 3)) * s * 160, 0, 1)
        core = ramp(np.clip((gy + 1) / 2, 0, 1), [0, 1], ["d9531e", "ffe2a0"])
        im = im * (1 - shape[..., None]) + core * shape[..., None] * (0.55 + 0.45 * d)
        im += (np.exp(-(gx**2 + gy**2) / 7) * 0.32 * (0.3 + d))[..., None] * (rgb(["ff8b3d"])[0] ** 2.2)
    return im


def orchard(rng):
    x, y = grid()
    im = ramp(y, [0, 0.35, 0.55, 1], ["7fb4d6", "cfe3dc", "ffe9b8", "ffe9b8"])
    glow(im, 0.62, 0.40, 0.5, "fff1c2", 0.8)
    ridge(im, rng, 0.56, 0.08, "93b08e", "c9d6a8", 3)
    ridge(im, rng, 0.62, 0.06, "6f9a5a", "8fb368", 2.4)
    ground = np.clip((y - 0.60) / 0.4, 0, 1)
    turf = ramp(ground, [0, 0.4, 1], ["9fbf5e", "5f8a3a", "2c4a22"]) * (0.85 + 0.3 * noise2d((H, W), 14, rng, 3, 2))[..., None]
    m = np.clip((y - 0.60) * H / 6, 0, 1)[..., None]
    im = im * (1 - m) + turf * m
    trees = sorted(((rng.random() ** 0.8, side, rng.random()) for side in (-1, 1) for _ in range(12)), key=lambda t: t[0])
    for z, side, j in trees:
        size = 0.03 + 0.17 * z**1.6
        cx = 0.55 + side * (0.05 + 0.55 * z**1.4) + (j - 0.5) * 0.02
        cy = 0.60 + 0.24 * z**1.5 - size * 0.7
        gx, gy = (x - cx) * W / H / size, (y - cy) / (size * 0.85)
        lump = noise2d((H, W), max(6, size * 300), rng, 4)
        crown = np.clip((1 - np.hypot(gx, gy) + (lump - 0.5) * 0.9) * 9, 0, 1)
        shade = np.clip(0.5 - 0.35 * gx * np.sign(cx - 0.62 + 1e-6) - 0.4 * gy + (lump - 0.5), 0, 1)
        leaf = ramp(shade, [0, 0.5, 1], ["1f3d1c", "4d7f2f", "c6d873"])
        trunk = (np.abs(gx) < 0.07) & (gy > 0.5) & (gy < 1.75)
        im[trunk] = rgb(["4a3423"])[0] ** 2.2
        fruit = (noise2d((H, W), max(5, size * 60), rng, 1) > 0.80) & (crown > 0.9)
        im = im * (1 - crown[..., None]) + leaf * crown[..., None]
        im[fruit] = im[fruit] * 0.35 + (rgb(["e0392f"])[0] ** 2.2) * 0.65
    return im


def silk(base, folds, light):
    """Sheets of light silk folded over each other, as on the desktops of recent Macs.

    `folds`, back to front: (height, rise, swing, phase, colour along the crest, colour in the depth, softness).
    """
    def paint(rng):
        x, y = grid()
        img = ramp(np.clip(y * 0.75 + x * 0.25, 0, 1), [0, 0.5, 1], base)
        for i, (height, rise, swing, phase, crest, depth, soft) in enumerate(folds):
            edge = height - rise * x + swing * np.sin(x * np.pi * (1.15 + 0.22 * i) + phase) + swing * 0.35 * np.sin(x * np.pi * 2.6 + phase * 1.7)
            inside = y - edge
            # A sharp fold on top which then falls off into its own shadow.
            cover = np.clip(inside / 0.0016 + 0.5, 0, 1)[..., None]
            shade = np.exp(-np.clip(-inside, 0, None) / 0.055)[..., None]
            img = img * (1 - 0.42 * shade * (inside < 0)[..., None])
            t = 1 - np.exp(-np.clip(inside, 0, None) / soft)
            sheen = 0.5 + 0.5 * np.sin(x * np.pi * (1.4 + i * 0.3) + phase * 2.3)
            body = ramp(np.clip(t * (0.72 + 0.28 * sheen), 0, 1), [0, 0.38, 1], [crest, crest, depth])
            lit = np.exp(-np.clip(inside, 0, None) / 0.012)[..., None] * (0.25 + 0.75 * sheen[..., None])
            body = body + (rgb([light]) ** 2.2)[0] * lit * 0.5
            img = img * (1 - cover) + body * cover
        return img
    return paint


def bokeh(colors, base):
    def paint(rng):
        x, y = grid()
        im = ramp(y, [0, 1], base)
        for _ in range(60):
            cx, cy, r = rng.random(), rng.random(), 0.02 + 0.10 * rng.random() ** 2
            d = np.hypot((x - cx) * W / H, y - cy)
            a = np.clip((r - d) * 90, 0, 1) * (0.16 + 0.5 * np.clip((d / r) ** 6, 0, 1)) * (0.2 + 0.5 * rng.random())
            im += a[..., None] * (rgb([colors[rng.integers(len(colors))]])[0] ** 2.2)
        return im

    return paint


WALL = dict(dusk=dusk, ocean=ocean, aurora=aurora, dunes=dunes, graphite=graphite, bloom=bloom)
WALL |= dict(
    tide=silk(["0a1a5e", "1b4fd0", "4db4ff"], [
        (0.34, 0.22, 0.10, 0.4, "8fe3ff", "1646c8", 0.22), (0.56, 0.34, 0.12, 1.5, "39a0ff", "0b1f8a", 0.24),
        (0.80, 0.30, 0.13, 2.6, "7cf0e8", "0a3fb4", 0.20), (1.02, 0.26, 0.10, 3.9, "2c6bff", "050d4a", 0.20)], "ffffff"),
    ember=silk(["2a0a3c", "7a1550", "e2453c"], [
        (0.30, 0.16, 0.13, 2.2, "ffb36b", "c22a4e", 0.24), (0.54, 0.30, 0.12, 3.3, "ff6a3d", "7c124e", 0.22),
        (0.79, 0.34, 0.12, 4.6, "ffd08a", "d23a3a", 0.20), (1.04, 0.30, 0.12, 5.7, "b81f5e", "24083c", 0.20)], "fff0d8"),
    iris=silk(["12093a", "4320a8", "b45cff"], [
        (0.36, 0.26, 0.12, 3.6, "ff9de2", "6a2ae0", 0.24), (0.58, 0.20, 0.14, 4.7, "8a7bff", "2a0f8c", 0.22),
        (0.80, 0.32, 0.12, 0.3, "ff7ab8", "7a1fb8", 0.20), (1.02, 0.22, 0.12, 1.5, "5b3df0", "10063c", 0.20)], "fff0ff"),
    mint=silk(["04262c", "0b6a66", "54d6a8"], [
        (0.32, 0.20, 0.12, 5.0, "c6ffd6", "1a9a84", 0.24), (0.56, 0.28, 0.12, 0.2, "3fd0b0", "06565e", 0.22),
        (0.80, 0.34, 0.12, 1.3, "e8ffb0", "2fa878", 0.20), (1.03, 0.26, 0.12, 2.6, "128a86", "03222c", 0.20)], "ffffff"),
    midnight=silk(["05060d", "0e1326", "1e2a4c"], [
        (0.36, 0.24, 0.12, 1.1, "4a63a8", "0f1730", 0.20), (0.58, 0.30, 0.12, 2.3, "2b3c74", "080c1c", 0.22),
        (0.80, 0.30, 0.12, 3.4, "6b7fc0", "141d3e", 0.18), (1.02, 0.24, 0.12, 4.6, "26336a", "04060e", 0.20)], "b8c8ff"),
    opal=silk(["8fa8d8", "c9b8e6", "ffd9d0"], [
        (0.34, 0.22, 0.12, 4.1, "ffffff", "b0b6e8", 0.26), (0.57, 0.28, 0.12, 5.3, "ffe3ec", "9aa4de", 0.24),
        (0.80, 0.30, 0.12, 0.6, "fff6e0", "d8a8cc", 0.22), (1.02, 0.26, 0.12, 1.8, "d4dcff", "7f8cd0", 0.22)], "ffffff"),
)
ART = {
    "northlight": peaks(["0a1730", "2b5480", "9cc4d8", "9cc4d8"], (0.72, 0.30, "cfe6ff", 0.028, "f4faff"), [("5f86a6", "a9c8d8"), ("38597a", "6f95ae"), ("1a3350", "2c4b68"), ("0a1828", "0a1828")], "e8f6ff", moon=True, snow=True),
    "saltwater": ocean,
    "redmesa": peaks(["2f5f96", "9db6c4", "ffd8a8", "ffd8a8"], (0.24, 0.40, "fff0cc", 0.03, "fffaf0"), [("c98a68", "e8bd98"), ("a84f30", "cf8058"), ("6d2a1e", "8f4029"), ("2b1012", "2b1012")], "ffd9a0"),
    "aurora": aurora,
    "neon": city(["090a24", "2a1650", "7a2a78", "0a0c22"], ["ff4fa3", "4fe0ff", "ffd27a", "b38bff"], "ff5fae"),
    "dunes": dunes,
    "glacier": peaks(["10384f", "4f9ab0", "d8f1f0", "d8f1f0"], (0.60, 0.36, "ffffff", 0.0, "ffffff"), [("9fd0da", "d6eef0"), ("5fa6ba", "a4d3da"), ("2a6f8a", "4f98ac"), ("0c3448", "0c3448")], "ffffff"),
    "lanterns": lanterns,
    "orbit": planet(["03040c", "0a1024"], ["1d3f8f", "4f8fe0", "d6ecff"]),
    "orchardfilm": orchard,
    "yt-peaks": peaks(["2b4f8c", "8fb7d9", "fbe3c4", "fbe3c4"], (0.35, 0.44, "fff2d8", 0.02, "fffdf6"), [("8fa3bd", "cfd9e2"), ("5c7893", "93abbd"), ("2f4d3f", "4c6e57"), ("14261f", "14261f")], "fff4e2"),
    "yt-kitchen": bokeh(["ffb057", "ff7a3d", "ffe0a0"], ["3a1a10", "120806"]),
    "yt-synth": bokeh(["7a5cff", "3dd6ff", "ff5fc8"], ["0c0a2a", "1c0a30"]),
    "yt-space": planet(["050509", "120c14"], ["7a4a2a", "d8a06a", "fff0d0"], ring="e8cfa4"),
    "yt-bike": dunes,
    "pv-coast": city(["10202f", "2f5870", "e8a878", "0e1c2a"], ["ffd9a0", "ffc070"], "ffa86a"),
    "pv-kings": peaks(["23243f", "7a6a8c", "f0b898", "f0b898"], (0.5, 0.42, "ffd9b8", 0.03, "fff2e6"), [("8d7f9c", "d3b4b4"), ("5b5278", "917a94"), ("2f2c4c", "4a4165"), ("131328", "131328")], "ffd6c0", snow=True),
}


def main(only):
    WALLPAPERS.mkdir(parents=True, exist_ok=True)
    DEMO.mkdir(parents=True, exist_ok=True)
    for i, (name, paint) in enumerate(WALL.items()):
        if only and name not in only:
            continue
        im = finish(paint(np.random.default_rng(100 + i)), seed=i, grain=0.005)
        im.resize((1280, 720), Image.LANCZOS).save(WALLPAPERS / f"wallpaper_{name}.webp", quality=88, method=6)
        print("wallpaper", name)
    for i, (name, paint) in enumerate(ART.items()):
        if only and name not in only:
            continue
        finish(paint(np.random.default_rng(300 + i)), seed=i).resize((1280, 720), Image.LANCZOS).save(DEMO / f"{name}.jpg", quality=86)
        print("demo", name)


if __name__ == "__main__":
    main(set(sys.argv[1:]))
