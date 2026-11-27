# Generates Cobalmoon's own hitsounds (original, synthesised from scratch: no samples from any game).
# Writes WAV with numpy, then encodes Ogg Vorbis (what Minecraft plays) with FFmpeg.
#
# Usage: python tools/sounds/hitsounds.py <path to ffmpeg.exe>
import subprocess
import sys
import wave
from pathlib import Path

import numpy as np

SR = 44100
OUT = Path(__file__).resolve().parents[2] / "client-core/src/main/resources/assets/cobalmoon/sounds/hitsounds"
rng = np.random.default_rng(7)  # fixed: the same sounds every time


def t(sec):
    return np.arange(int(SR * sec)) / SR


def env(n_sec, attack, decay):
    x = t(n_sec)
    a = np.clip(x / max(attack, 1e-4), 0, 1)
    return a * np.exp(-x / decay)


def lowpass(x, cutoff):
    # one-pole low-pass
    k = np.exp(-2 * np.pi * cutoff / SR)
    y = np.empty_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - k) * v + k * acc
        y[i] = acc
    return y


def highpass(x, cutoff):
    return x - lowpass(x, cutoff)


def tick():
    """A crisp shooter-style hitmarker: a tiny bright click with a short metallic body."""
    d = 0.09
    x = t(d)
    noise = highpass(rng.standard_normal(len(x)), 3000) * env(d, 0.0005, 0.006)
    body = (np.sin(2 * np.pi * 2650 * x) + 0.5 * np.sin(2 * np.pi * 4100 * x)) * env(d, 0.001, 0.018)
    return 0.55 * noise + 0.6 * body


def ding():
    """A clear metallic ping (inharmonic partials, like a small struck plate)."""
    d = 0.55
    x = t(d)
    out = np.zeros(len(x))
    for f, a, dec in ((1975, 1.0, 0.22), (1975 * 2.76, 0.45, 0.09), (1975 * 5.4, 0.25, 0.05), (1975 * 1.5, 0.2, 0.15)):
        out += a * np.sin(2 * np.pi * f * x) * env(d, 0.002, dec)
    click = highpass(rng.standard_normal(len(x)), 5000) * env(d, 0.0003, 0.003) * 0.4
    return out + click


def shield():
    """A glassy crack: bright noise, a few glass-like resonances and small crackles."""
    d = 0.32
    x = t(d)
    burst = highpass(rng.standard_normal(len(x)), 2500) * env(d, 0.001, 0.035)
    res = np.zeros(len(x))
    for f, dec in ((3150, 0.06), (4720, 0.045), (6230, 0.03), (2380, 0.08)):
        res += np.sin(2 * np.pi * f * x + rng.uniform(0, 6)) * env(d, 0.001, dec)
    crackle = np.zeros(len(x))
    for _ in range(14):
        at = int(rng.uniform(0.005, 0.16) * SR)
        ln = int(0.004 * SR)
        crackle[at:at + ln] += rng.standard_normal(min(ln, len(x) - at)) * rng.uniform(0.2, 0.6) * np.exp(-at / (SR * 0.08))
    crackle = highpass(crackle, 3500)
    return 0.6 * burst + 0.35 * res + 0.5 * crackle


def pop():
    """A soft bubble pop: a quick downward sweep."""
    d = 0.12
    x = t(d)
    f = 1100 * np.exp(-x / 0.03) + 280
    phase = 2 * np.pi * np.cumsum(f) / SR
    return np.sin(phase) * env(d, 0.001, 0.03)


def punch():
    """A short punchy thud for heavy hits."""
    d = 0.2
    x = t(d)
    f = 150 * np.exp(-x / 0.05) + 55
    phase = 2 * np.pi * np.cumsum(f) / SR
    low = np.sin(phase) * env(d, 0.001, 0.06)
    snap = lowpass(rng.standard_normal(len(x)), 2500) * env(d, 0.0005, 0.01)
    return 1.0 * low + 0.45 * snap


def chime():
    """Cobalmoon's lunar chime: two soft bell notes, a fifth apart."""
    d = 0.7
    x = t(d)
    out = np.zeros(len(x))
    for start, f in ((0.0, 1318.5), (0.06, 1975.5)):
        y = np.zeros(len(x))
        i0 = int(start * SR)
        xx = x[: len(x) - i0]
        tone = (np.sin(2 * np.pi * f * xx) + 0.3 * np.sin(2 * np.pi * f * 2.01 * xx) + 0.12 * np.sin(2 * np.pi * f * 3.98 * xx))
        e = np.clip(xx / 0.003, 0, 1) * np.exp(-xx / 0.28)
        y[i0:] = tone * e
        out += y
    return out


def zap():
    """A small laser zap: a fast falling sweep with a little vibrato."""
    d = 0.18
    x = t(d)
    f = 2400 * np.exp(-x / 0.05) + 260 + 60 * np.sin(2 * np.pi * 45 * x)
    phase = 2 * np.pi * np.cumsum(f) / SR
    return (np.sin(phase) + 0.25 * np.sign(np.sin(phase))) * env(d, 0.001, 0.06)


SOUNDS = {"tick": tick, "ding": ding, "shield": shield, "pop": pop, "punch": punch, "chime": chime, "zap": zap}


def write(name, y, ffmpeg):
    y = y - np.mean(y)
    fade = min(len(y), int(0.004 * SR))
    y[-fade:] *= np.linspace(1, 0, fade)  # no click at the end
    y = y / max(1e-9, np.max(np.abs(y))) * 0.7  # about -3 dB
    wav = OUT / f"{name}.wav"
    with wave.open(str(wav), "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes((y * 32767).astype("<i2").tobytes())
    ogg = OUT / f"{name}.ogg"
    subprocess.run([ffmpeg, "-y", "-loglevel", "error", "-i", str(wav), "-c:a", "libvorbis", "-q:a", "6", str(ogg)], check=True)
    wav.unlink()
    print(f"{ogg.name}: {len(y) / SR:.2f} s, {ogg.stat().st_size} bytes")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, make in SOUNDS.items():
        write(name, make(), sys.argv[1])
