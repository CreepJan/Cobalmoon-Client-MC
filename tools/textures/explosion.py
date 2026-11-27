# Generates Cobalmoon's own explosion textures (procedural noise, original: no images from any game).
#   explosion.png, one atlas with:
#   - a 4x4 flipbook of a burning puff (white, with density in alpha; tinted in game from white-hot to red)
#   - 2x2 different smoke puffs (light grey, soft billowy alpha; tinted darker in game)
#   - a soft radial glow (for the light on the ground, embers and the flash)
# Usage: python tools/textures/explosion.py
from pathlib import Path

import numpy as np
from PIL import Image

OUT = Path(__file__).resolve().parents[2] / "client-core/src/main/resources/assets/cobalmoon/textures/effect"
rng = np.random.default_rng(11)


def value_noise(size, cells, seed):
    """Smooth value noise in [0, 1] on a size x size grid with cells x cells random points (bicubic-ish)."""
    r = np.random.default_rng(seed).random((cells + 3, cells + 3))
    x = np.linspace(0, cells, size, endpoint=False)
    xi = np.floor(x).astype(int)
    xf = x - xi
    w = xf * xf * (3 - 2 * xf)
    a = r[np.ix_(xi, xi)]
    b = r[np.ix_(xi + 1, xi)]
    c = r[np.ix_(xi, xi + 1)]
    d = r[np.ix_(xi + 1, xi + 1)]
    wy = w[:, None]
    wx = w[None, :]
    return (a * (1 - wy) + b * wy) * (1 - wx) + (c * (1 - wy) + d * wy) * wx


def fbm(size, seed, octaves=5, base=3):
    out = np.zeros((size, size))
    amp, total = 1.0, 0.0
    for o in range(octaves):
        out += value_noise(size, base * 2 ** o, seed * 31 + o) * amp
        total += amp
        amp *= 0.5
    return out / total


def radial(size):
    y, x = np.mgrid[0:size, 0:size]
    c = (size - 1) / 2
    return np.sqrt((x - c) ** 2 + (y - c) ** 2) / c  # 0 centre .. 1 edge (corners > 1)


def fire_frame(size, k, frames):
    t = k / (frames - 1)
    r = radial(size)
    n = fbm(size, 100 + k, octaves=4, base=2)
    n2 = fbm(size, 300 + k * 7, octaves=3, base=3)
    # the puff grows and its edge gets more ragged as it burns
    edge = 0.8 + 0.15 * t
    shape = np.clip(1.0 - (r + (n - 0.5) * (0.55 + 0.4 * t)) / edge, 0, 1)
    density = shape ** (1.3 - 0.4 * t) * (0.65 + 0.7 * n2)
    density *= 1.0 - 0.35 * t  # thinner as it burns out
    density *= np.clip((0.97 - r) / 0.25, 0, 1)  # never reaches the frame's edge (no square outline)
    density = np.clip(density * 1.6, 0, 1)  # thick: it is drawn blended, not added
    # hot, bright core; darker, sooty edge
    lum = np.clip(0.82 + 0.35 * (1 - r) * (1 - 0.5 * t) + 0.15 * (n2 - 0.5), 0, 1)
    rgba = np.zeros((size, size, 4))
    rgba[..., 0] = lum
    rgba[..., 1] = lum
    rgba[..., 2] = lum
    rgba[..., 3] = density
    return rgba


def smoke_puff(size, seed):
    r = radial(size)
    n = fbm(size, seed, octaves=6, base=3)
    lumps = fbm(size, seed + 50, octaves=3, base=2)
    shape = np.clip(1.0 - (r + (n - 0.5) * 0.7) / 0.78, 0, 1)
    density = np.clip(shape ** 1.2 * (0.55 + 0.75 * lumps), 0, 1)
    density *= np.clip((0.97 - r) / 0.3, 0, 1)  # never reaches the frame's edge (no square outline)
    # lit from above: lighter top, darker bottom
    y = np.linspace(1, 0, size)[:, None]
    lum = np.clip(0.55 + 0.35 * y + 0.2 * (n - 0.5), 0, 1)
    rgba = np.zeros((size, size, 4))
    rgba[..., 0] = lum
    rgba[..., 1] = lum * 0.98
    rgba[..., 2] = lum * 0.96
    rgba[..., 3] = density
    return rgba


def glow(size):
    r = radial(size)
    a = np.clip(1 - r, 0, 1) ** 2.2
    rgba = np.ones((size, size, 4))
    rgba[..., 3] = a
    return rgba


def save(rgba, name):
    img = Image.fromarray((np.clip(rgba, 0, 1) * 255).astype(np.uint8), "RGBA")
    img.save(OUT / name)
    print(name, img.size)


if __name__ == "__main__":
    # one atlas, so fire, smoke and light are drawn together, sorted back to front (512 x 512):
    #   top left 256 x 256: the fire flipbook, 4 x 4 frames of 64
    #   top right 256 x 256: 2 x 2 smoke puffs of 128
    #   below, at (0, 256): the glow, 128
    OUT.mkdir(parents=True, exist_ok=True)
    atlas = np.zeros((512, 512, 4))
    fs, frames = 64, 16
    for k in range(frames):
        atlas[(k // 4) * fs:(k // 4 + 1) * fs, (k % 4) * fs:(k % 4 + 1) * fs] = fire_frame(fs, k, frames)
    ss = 128
    for k in range(4):
        atlas[(k // 2) * ss:(k // 2 + 1) * ss, 256 + (k % 2) * ss:256 + (k % 2 + 1) * ss] = smoke_puff(ss, 700 + k * 13)
    atlas[256:384, 0:128] = glow(128)
    save(atlas, "explosion.png")
