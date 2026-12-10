"""Generates the Fern theme wallpaper of the Android app (deterministic, no external art).

Usage: python3 tools/gen_fern.py app/src/main/res/drawable-nodpi/fern_wallpaper.jpg [WIDTH]
Needs numpy and Pillow. Default width 1080, height WIDTH * 2.164 (a tall phone).
"""
import math
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W = int(sys.argv[2]) if len(sys.argv) > 2 else 1080
H = int(W * 2.164)
SS = 2  # supersampling for the leaf layers


def rng(seed):
    return np.random.default_rng(seed)


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def vgrad(top, bottom, curve=1.0):
    t = (np.linspace(0, 1, H, dtype=np.float32) ** curve)[:, None, None]
    return np.array(top, np.float32) * (1 - t) + np.array(bottom, np.float32) * t + np.zeros((H, W, 3), np.float32)


def glow(cx, cy, radius, color, strength=1.0):
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    d = np.sqrt((x - cx * W) ** 2 + (y - cy * H) ** 2) / (radius * W)
    return (np.exp(-d * d * 2.0)[..., None] * np.array(color, np.float32) * strength)


def value_noise(seed, cell, octaves=4):
    r = rng(seed)
    out = np.zeros((H, W), np.float32)
    amp, tot = 1.0, 0.0
    for o in range(octaves):
        gh, gw = max(2, int(H / cell * 2 ** o)), max(2, int(W / cell * 2 ** o))
        g = r.random((gh + 1, gw + 1)).astype(np.float32)
        im = Image.fromarray((g * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC)
        out += amp * np.asarray(im).astype(np.float32) / 255
        tot += amp
        amp *= 0.5
    return out / tot


def grain(arr, seed, amount):
    return arr + rng(seed).standard_normal((H, W, 1)).astype(np.float32) * amount


def lens(p, d, length, width):
    """A leaf: pointed ellipse from p along unit vector d."""
    n = (-d[1], d[0])
    pts = []
    for s, k in ((0.0, 0.0), (0.22, 0.62), (0.5, 1.0), (0.78, 0.6), (1.0, 0.0)):
        pts.append((p[0] + d[0] * length * s + n[0] * width * k, p[1] + d[1] * length * s + n[1] * width * k))
    for s, k in ((0.78, 0.6), (0.5, 1.0), (0.22, 0.62)):
        pts.append((p[0] + d[0] * length * s - n[0] * width * k, p[1] + d[1] * length * s - n[1] * width * k))
    return pts


def rot(d, a):
    c, s = math.cos(a), math.sin(a)
    return (d[0] * c - d[1] * s, d[0] * s + d[1] * c)


def frond(draw, base, angle, length, curl, color, r, lobes=True, spread=1.0, shade=0.0, fine=1.0):
    """Draw one bipinnate frond. Angles in radians (0 = right, -pi/2 = up)."""
    n = int(34 * fine)
    pts = []
    x, y = base
    ang = angle
    step = length / n
    for i in range(n + 1):
        pts.append((x, y, ang))
        t = i / n
        x += math.cos(ang) * step
        y += math.sin(ang) * step
        ang += curl * (0.4 + 1.2 * t) / n
    draw.line([(a, b) for a, b, _ in pts], fill=color, width=max(1, int(length * 0.008)))
    for i in range(2, n + 1):
        t = i / n
        px, py, a = pts[i]
        L = length * 0.125 * (math.sin(math.pi * min(1, 0.18 + t * 0.85)) ** 0.8 + 0.12) * (1 - 0.35 * t) * spread
        for side in (-1, 1):
            d = rot((math.cos(a), math.sin(a)), side * (math.radians(72) - t * math.radians(38)) + r.normal(0, 0.05))
            Lp = L * (0.92 + 0.16 * r.random())
            shade_c = tuple(int(max(0, min(255, c * (1 + shade * (r.random() - 0.5))))) for c in color[:3]) + (color[3],)
            draw.polygon(lens((px, py), d, Lp, Lp * 0.07), fill=shade_c)
            if lobes:
                m = 7
                for k in range(1, m + 1):
                    u = k / (m + 1)
                    q = (px + d[0] * Lp * u, py + d[1] * Lp * u)
                    ll = Lp * 0.34 * math.sin(math.pi * (0.1 + 0.8 * u)) ** 0.7
                    for s2 in (-1, 1):
                        dd = rot(d, s2 * math.radians(62 - 14 * u))
                        draw.polygon(lens(q, dd, ll, ll * 0.17), fill=shade_c)


def layer_from(fronds, seed, color_fn, lobes=True, fine=1.0):
    """fronds: list of (base_xy_frac, angle_deg, length_frac, curl, tone 0..1, spread)."""
    r = rng(seed)
    im = Image.new("RGBA", (W * SS, H * SS), (0, 0, 0, 0))
    dr = ImageDraw.Draw(im)
    for (bx, by, ang, ln, curl, tone, spread) in fronds:
        col = color_fn(tone)
        frond(dr, (bx * W * SS, by * H * SS), math.radians(ang), ln * H * SS, curl, col, r, lobes, spread, 0.18, fine)
    return im.resize((W, H), Image.LANCZOS)


def over(base, layer, blur=0.0, alpha=1.0, mode="normal", tint=None):
    if blur:
        layer = layer.filter(ImageFilter.GaussianBlur(blur * W / 780))
    a = np.asarray(layer).astype(np.float32) / 255
    rgb, al = a[..., :3], a[..., 3:4] * alpha
    if mode == "multiply":
        return base * (1 - al) + base * rgb * al
    return base * (1 - al) + rgb * al


def scatter(r, n, edges, ang_range, len_range, curl_range, tones, spread=(0.9, 1.15)):
    out = []
    for _ in range(n):
        e = edges[r.integers(len(edges))]
        bx = e[0] + r.normal(0, e[2])
        by = e[1] + r.normal(0, e[3])
        ang = r.uniform(*ang_range[e[4]]) if isinstance(ang_range, dict) else r.uniform(*ang_range)
        out.append((bx, by, ang, r.uniform(*len_range), r.uniform(*curl_range), r.choice(tones), r.uniform(*spread)))
    return out


# Anchor points (x, y, sx, sy, key); angles come from the key (pointing into the frame).
EDGES = [
    (-0.04, 0.80, 0.02, 0.08, "L"), (-0.04, 0.55, 0.02, 0.07, "L"), (-0.04, 0.95, 0.02, 0.05, "L"),
    (1.04, 0.78, 0.02, 0.08, "R"), (1.04, 0.58, 0.02, 0.07, "R"), (1.04, 0.97, 0.02, 0.05, "R"),
    (0.20, 1.04, 0.10, 0.02, "B"), (0.55, 1.04, 0.10, 0.02, "B"), (0.85, 1.04, 0.08, 0.02, "B"),
    (-0.04, 0.16, 0.02, 0.05, "L"), (1.04, 0.10, 0.02, 0.05, "R"),
]
ANG = {"L": (-60, -10), "R": (-170, -120), "B": (-125, -55)}


def render_b():
    """Sunlit clearing: crisp flat silhouettes in four greens and soft light rays from the top left."""
    r = rng(202)
    img = vgrad(hexc("#F8F3CF"), hexc("#CFDF9B"), 1.1)
    img += glow(0.12, 0.02, 0.8, hexc("#FFF7C2"), 0.8)
    # rays
    ray = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    rd = ImageDraw.Draw(ray)
    ox, oy = -0.05 * W, -0.06 * H
    for k in range(9):
        a0 = math.radians(52 + k * 8 + r.uniform(-2, 2))
        wd = math.radians(2.2 + 2.4 * r.random())
        rd.polygon([(ox, oy), (ox + math.cos(a0 - wd) * H * 1.6, oy + math.sin(a0 - wd) * H * 1.6),
                    (ox + math.cos(a0 + wd) * H * 1.6, oy + math.sin(a0 + wd) * H * 1.6)], fill=(255, 250, 215, 70))
    img = over(img, ray.filter(ImageFilter.GaussianBlur(10 * W / 780)))
    cols = [("#C6DC7C", 255), ("#A2CC5E", 255), ("#7DB250", 255), ("#5C9C48", 255)]
    sizes = [(0.22, 0.32, 6), (0.26, 0.36, 6), (0.30, 0.42, 5), (0.34, 0.46, 4)]
    for i, ((c, a), (l0, l1, n)) in enumerate(zip(cols, sizes)):
        rgb = tuple(int(x * 255) for x in hexc(c))
        fr = scatter(r, n, EDGES, ANG, (l0, l1), (-1.2, 1.2), [0.0, 0.5, 1.0], (0.95, 1.15))
        img = over(img, layer_from(fr, 10 + i, lambda t, rgb=rgb, a=a: (rgb[0], rgb[1], rgb[2], a)))
    img += glow(0.1, 0.02, 0.5, hexc("#FFF5B8"), 0.18)
    return grain(img, 8, 0.008)


def save(arr, path):
    Image.fromarray((np.clip(arr, 0, 1) * 255).astype(np.uint8)).save(path, quality=88, optimize=True, subsampling=0)


if __name__ == "__main__":
    save(render_b(), sys.argv[1])
    print(sys.argv[1])
