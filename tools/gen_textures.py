#!/usr/bin/env python3
"""Generates the effect textures for Star Forge (rift, beam, glow, flare, ring, tendril).

Run from the project root:  python3 tools/gen_textures.py
Needs: numpy, scipy, pillow.  Output goes to src/main/resources/assets/starforge/textures/
All effect textures are mostly white/grey: the renderer tints them with the machine tier colour.
"""
import os
import numpy as np
from scipy import ndimage as ndi
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "starforge", "textures")
rng = np.random.default_rng(20261119)


def smooth(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def norm(a):
    a = a - a.min()
    return a / max(a.max(), 1e-9)


def fbm(h, w, base_sigma, octaves=5, gain=0.55):
    """Fractal noise, wraps around both edges (tileable)."""
    out = np.zeros((h, w))
    amp, tot = 1.0, 0.0
    for o in range(octaves):
        n = rng.standard_normal((h, w))
        n = ndi.gaussian_filter(n, base_sigma / (2 ** o), mode="wrap")
        n = norm(n)
        out += n * amp
        tot += amp
        amp *= gain
    return norm(out / tot)


def save(name, rgb, alpha):
    arr = np.dstack([np.clip(rgb, 0, 1)] * 3 + [np.clip(alpha, 0, 1)]) if rgb.ndim == 2 else np.dstack([np.clip(rgb, 0, 1), np.clip(alpha, 0, 1)])
    img = Image.fromarray((arr * 255 + 0.5).astype(np.uint8), "RGBA")
    path = os.path.join(OUT, name)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path)
    print("wrote", name, img.size)


# ---------------------------------------------------------------- the rift (a round, swirling hole in the sky)
def rift(S=512):
    y, x = np.mgrid[0:S, 0:S]
    c = (S - 1) / 2
    dx, dy = (x - c) / (S / 2), (y - c) / (S / 2)
    r = np.hypot(dx, dy)
    th = np.arctan2(dy, dx)

    def swirl(noise, k):
        th2 = th + k / (0.12 + r)
        sx, sy = c + np.cos(th2) * r * (S / 2), c + np.sin(th2) * r * (S / 2)
        return ndi.map_coordinates(noise, [sy, sx], order=1, mode="wrap")

    big = fbm(S, S, 38, 5)
    mid = fbm(S, S, 14, 4)
    fine = fbm(S, S, 5, 3)

    arms = swirl(big, 2.6)
    turb = swirl(mid, 1.4)
    wisps = swirl(fine, 0.9)

    # the black heart
    heart = smooth(0.20, 0.31, r)

    # the glowing accretion ring around the heart (hot, turbulent, spiralling)
    ring_r = 0.345 + 0.025 * (turb - 0.5)
    ring = np.exp(-((r - ring_r) / 0.034) ** 2) * (0.55 + 0.9 * wisps)
    ring += 0.5 * np.exp(-((r - ring_r - 0.06) / 0.075) ** 2) * (0.3 + turb)
    inner_lip = np.exp(-((r - 0.285) / 0.02) ** 2) * (0.5 + 0.6 * wisps)       # thin hot lip right at the hole

    # nebula arms out to the rim
    neb = (0.035 + 0.85 * arms ** 2.6) * smooth(0.36, 0.55, r) * (1 - smooth(0.74, 0.97, r))
    neb *= 0.45 + 1.0 * turb ** 1.5
    dust = smooth(0.35, 0.65, swirl(fbm(S, S, 20, 4), 2.0))
    neb *= 1 - 0.55 * dust

    # lightning veins radiating out of the ring
    ridge = 1 - np.abs(2 * swirl(fbm(S, S, 22, 4), 0.55) - 1)
    veins = smooth(0.972, 0.997, ridge) * smooth(0.36, 0.5, r) * (1 - smooth(0.80, 0.97, r))
    veins = ndi.gaussian_filter(veins, 0.6) * 2.2
    glow_veins = ndi.gaussian_filter(veins, 3.0) * 1.4

    # stars
    stars = np.zeros((S, S))
    n = 520
    sx, sy = rng.integers(0, S, n), rng.integers(0, S, n)
    stars[sy, sx] = rng.random(n) ** 3 * 2.4 + 0.3
    stars = ndi.gaussian_filter(stars, 0.9) * 9
    stars *= smooth(0.33, 0.45, r) * (1 - smooth(0.82, 0.95, r))

    lum = heart * (neb + ring + stars + veins + glow_veins * 0.6) + inner_lip * heart * 0.0 + inner_lip
    lum = np.clip(lum, 0, 1.0)
    lum = lum ** 0.9

    # dark vignette towards the rim so the body fades into a shadowy edge
    edge = 1 - smooth(0.88, 0.995, r)
    alpha = np.where(r < 0.31, 1.0, 0.45 + 0.55 * np.clip(lum * 1.6, 0, 1)) * edge
    alpha = np.where(r < 0.31, edge, alpha)
    save("effect/rift.png", lum, alpha)


# ---------------------------------------------------------------- the beam (tileable along its length)
def beam(W=64, H=128):
    v, u = np.mgrid[0:H, 0:W]
    uu = (u + 0.5) / W
    vv = (v + 0.5) / H
    d = np.abs(uu - 0.5) * 2          # 0 at centre, 1 at the edge
    core = np.exp(-(d / 0.14) ** 2)
    mid = 0.55 * np.exp(-(d / 0.42) ** 2)
    halo = 0.22 * np.exp(-(d / 0.85) ** 2)
    profile = core + mid + halo

    # streaks running along the beam
    streak = ndi.gaussian_filter(rng.standard_normal((H, W)), (14, 1.6), mode="wrap")
    streak = norm(streak)
    # bright packets of energy racing along it (3 per tile) bent into a slow helix
    ph = 2 * np.pi * (vv * 3 + 0.12 * np.sin(2 * np.pi * uu * 2))
    packets = (0.5 + 0.5 * np.sin(ph)) ** 3
    # twisting filaments
    helix = (0.5 + 0.5 * np.sin(2 * np.pi * (vv * 2 + uu * 1.5))) ** 6 * np.exp(-(d / 0.9) ** 2)
    helix2 = (0.5 + 0.5 * np.sin(2 * np.pi * (vv * 2 - uu * 1.5 + 0.5))) ** 6 * np.exp(-(d / 0.9) ** 2)

    a = profile * (0.50 + 0.50 * streak) * (0.62 + 0.55 * packets) + 0.6 * (helix + helix2) * 0.5
    a = np.clip(a, 0, 1)
    a *= 1 - smooth(0.82, 1.0, d)       # soft edge
    rgb = 0.78 + 0.22 * core
    save("effect/beam.png", rgb, a)


# ---------------------------------------------------------------- soft glow / star flare / shock ring
def glow(S=128):
    y, x = np.mgrid[0:S, 0:S]
    c = (S - 1) / 2
    r = np.hypot((x - c) / (S / 2), (y - c) / (S / 2))
    a = np.clip(1 - r, 0, 1) ** 2.4 + 0.5 * np.exp(-(r / 0.12) ** 2)
    save("effect/glow.png", np.ones((S, S)), np.clip(a, 0, 1) * (1 - smooth(0.9, 1.0, r)))


def flare(S=256):
    y, x = np.mgrid[0:S, 0:S]
    c = (S - 1) / 2
    dx, dy = (x - c) / (S / 2), (y - c) / (S / 2)
    r = np.hypot(dx, dy) + 1e-6
    core = np.exp(-(r / 0.075) ** 2) * 1.6
    halo = np.exp(-(r / 0.28) ** 2) * 0.55
    # long thin spikes along the axes and shorter ones on the diagonals
    sp1 = np.exp(-(np.minimum(np.abs(dx), np.abs(dy)) / 0.012) ** 2) * np.exp(-(r / 0.85) ** 2)
    ddx, ddy = (dx + dy) / 1.4142, (dx - dy) / 1.4142
    sp2 = np.exp(-(np.minimum(np.abs(ddx), np.abs(ddy)) / 0.016) ** 2) * np.exp(-(r / 0.45) ** 2) * 0.6
    a = np.clip(core + halo + sp1 + sp2, 0, 1)
    a *= 1 - smooth(0.92, 1.0, r)
    save("effect/flare.png", np.ones((S, S)), a)


def ring(S=256):
    y, x = np.mgrid[0:S, 0:S]
    c = (S - 1) / 2
    r = np.hypot((x - c) / (S / 2), (y - c) / (S / 2))
    th = np.arctan2(y - c, x - c)
    rip = 0.5 + 0.5 * np.sin(th * 14) * 0.4 + 0.3 * ndi.gaussian_filter(rng.standard_normal((S, S)), 3, mode="wrap")
    band = np.exp(-((r - 0.82) / 0.07) ** 2) * (0.75 + 0.25 * rip)
    soft = np.exp(-((r - 0.80) / 0.16) ** 2) * 0.35
    inner = np.clip((r - 0.2) / 0.6, 0, 1) ** 3 * 0.15 * (r < 0.95)
    a = np.clip(band + soft + inner, 0, 1) * (1 - smooth(0.95, 1.0, r))
    save("effect/ring.png", np.ones((S, S)), a)


# ---------------------------------------------------------------- the tendril (dark flesh with glowing veins; tileable)
def tendril(W=64, H=128):
    v, u = np.mgrid[0:H, 0:W]
    uu = (u + 0.5) / W
    d = np.abs(uu - 0.5) * 2

    base = fbm(H, W, 8, 4)
    ridged = 1 - np.abs(2 * ndi.gaussian_filter(rng.standard_normal((H, W)), (7, 2.2), mode="wrap") / 1 - 0)
    r2 = norm(ndi.gaussian_filter(rng.standard_normal((H, W)), (9, 2.0), mode="wrap"))
    vein = smooth(0.945, 0.99, 1 - np.abs(2 * r2 - 1))
    vein = ndi.gaussian_filter(vein, 0.7)
    pulse = 0.5 + 0.5 * np.sin(2 * np.pi * (v / H * 2 + 0.2 * u / W))
    glow = np.clip(vein * (0.7 + 0.6 * pulse) * 1.4, 0, 1)

    dark = np.stack([0.07 + 0.08 * base, 0.0 + 0.02 * base, 0.12 + 0.10 * base], axis=-1)
    hot = np.array([1.0, 0.42, 0.95])
    rgb = dark * (1 - glow[..., None]) + hot * glow[..., None]
    rgb = rgb * (0.55 + 0.45 * (1 - d ** 2))[..., None] + (hot * 0.35 * np.exp(-(d / 0.18) ** 2) * 0.0)[..., None] if False else rgb * (0.6 + 0.4 * (1 - d ** 2))[..., None]
    a = (1 - smooth(0.55, 1.0, d)) * (0.88 + 0.12 * base)
    save("entity/tendril.png", rgb, a)


if __name__ == "__main__":
    rift()
    beam()
    glow()
    flare()
    ring()
    tendril()
