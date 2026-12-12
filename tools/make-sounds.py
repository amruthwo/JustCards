#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Makes the app's sound effects (original, synthesized here) as small 22 kHz mono WAVs in app/src/main/res/raw.
The web client synthesizes the same sounds with Web Audio (web/src/sound.ts). Run: python3 tools/make-sounds.py"""
import math, os, random, struct, wave

RATE = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res", "raw")
rnd = random.Random(7)

def env(i, n, attack=0.004, decay=None):
    t = i / RATE
    a = min(1.0, t / attack) if attack > 0 else 1.0
    d = math.exp(-t / decay) if decay else 1.0 - i / n
    return a * d

def noise_burst(dur, decay, lp=0.5, gain=0.6):
    """Filtered noise: the flick of a card on felt."""
    n = int(dur * RATE); out = []; y = 0.0
    for i in range(n):
        y += lp * (rnd.uniform(-1, 1) - y)
        out.append(y * env(i, n, 0.002, decay) * gain)
    return out

def tone(freq, dur, decay, gain=0.35, start=0.0):
    n = int(dur * RATE)
    return [(math.sin(2 * math.pi * freq * i / RATE) + 0.25 * math.sin(4 * math.pi * freq * i / RATE)) * env(i, n, 0.006, decay) * gain for i in range(n)]

def mix(parts, total):
    out = [0.0] * int(total * RATE)
    for offset, samples in parts:
        o = int(offset * RATE)
        for i, s in enumerate(samples):
            if o + i < len(out): out[o + i] += s
    return out

def write(name, samples):
    peak = max(1e-9, max(abs(s) for s in samples))
    k = min(1.0, 0.9 / peak)
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1, min(1, s * k)) * 32767)) for s in samples))

os.makedirs(OUT, exist_ok=True)
write("card", noise_burst(0.09, 0.018, 0.55))
write("shuffle", mix([(i * 0.028 + rnd.uniform(0, 0.01), noise_burst(0.05, 0.012, 0.45, 0.4 + 0.2 * rnd.random())) for i in range(22)], 0.75))
write("turn", mix([(0.0, tone(659.25, 0.35, 0.12)), (0.11, tone(987.77, 0.45, 0.16))], 0.6))
write("win", mix([(i * 0.11, tone(f, 0.6, 0.22)) for i, f in enumerate([523.25, 659.25, 783.99, 1046.5])], 1.1))
write("nope", mix([(0.0, tone(220, 0.16, 0.05, 0.3)), (0.07, tone(185, 0.2, 0.06, 0.3))], 0.3))
print("wrote sounds to", os.path.normpath(OUT))
