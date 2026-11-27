# Generates the sounds of the player kill effects (original, synthesised: no samples from any game).
# Usage: python tools/sounds/killfx.py <path to ffmpeg.exe>
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))
import hitsounds as hs  # noqa: E402  (same helpers: envelopes, filters, WAV -> OGG)

hs.OUT = Path(__file__).resolve().parents[2] / "client-core/src/main/resources/assets/cobalmoon/sounds/killfx"


def boom():
    """A stylised blast: a deep thump, a burst of filtered noise and a short crackling tail."""
    d = 1.3
    x = hs.t(d)
    f = 90 * np.exp(-x / 0.12) + 38
    thump = np.sin(2 * np.pi * np.cumsum(f) / hs.SR) * hs.env(d, 0.003, 0.22)
    burst = hs.lowpass(hs.rng.standard_normal(len(x)), 1800) * hs.env(d, 0.002, 0.18)
    tail = hs.lowpass(hs.rng.standard_normal(len(x)), 700) * hs.env(d, 0.05, 0.45) * 0.5
    crackle = np.zeros(len(x))
    for _ in range(30):
        at = int(hs.rng.uniform(0.02, 0.6) * hs.SR)
        ln = int(0.003 * hs.SR)
        crackle[at:at + ln] += hs.rng.standard_normal(min(ln, len(x) - at)) * hs.rng.uniform(0.1, 0.4) * np.exp(-at / (hs.SR * 0.25))
    return 1.0 * thump + 0.7 * burst + tail + 0.4 * hs.highpass(crackle, 2000)


def drone():
    """A small drone flying in: a buzzing rotor tone rising in pitch and loudness (approaching)."""
    d = 0.9
    x = hs.t(d)
    f = 170 + 140 * (x / d) ** 2
    phase = 2 * np.pi * np.cumsum(f) / hs.SR
    saw = 2 * ((phase / (2 * np.pi)) % 1.0) - 1
    buzz = hs.lowpass(saw, 2200) * (0.6 + 0.4 * np.sin(2 * np.pi * 38 * x))
    air = hs.highpass(hs.rng.standard_normal(len(x)), 3000) * 0.15
    swell = np.clip(x / d, 0, 1) ** 1.5
    return (buzz + air) * (0.15 + 0.85 * swell) * np.clip((d - x) / 0.03, 0, 1)


if __name__ == "__main__":
    hs.OUT.mkdir(parents=True, exist_ok=True)
    for name, make in (("boom", boom), ("drone", drone)):
        hs.write(name, make(), sys.argv[1])
