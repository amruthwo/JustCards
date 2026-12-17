#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""
A friendly two-tone doorbell ("ding-dong") for the turn alert and nudges, synthesized from scratch: two bell tones
(E5 then C5) built from a few inharmonic partials with soft attacks and long decays, so it's ours to share under
the project's license. Writes assets/sounds/turn-doorbell.wav, then mp3 for the web and ogg for the app (ffmpeg).

    python3 tools/make-doorbell.py
"""
import os, subprocess, wave
import numpy as np

RATE = 44100
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def bell(freq, length, start, out):
    t = np.arange(int(length * RATE)) / RATE
    # A struck bar: the fundamental plus a few higher partials that die away faster.
    partials = [(1.0, 1.0, 1.6), (2.76, 0.32, 3.2), (5.40, 0.12, 5.0), (2.0, 0.18, 2.2)]
    tone = sum(a * np.sin(2 * np.pi * freq * r * t) * np.exp(-d * t) for r, a, d in partials)
    attack = np.minimum(1.0, t / 0.006)  # no click at the start
    attack *= np.minimum(1.0, (length - t) / 0.3)  # nor at the end
    i = int(start * RATE)
    out[i:i + len(t)] += tone * attack


def main():
    total = 1.9
    out = np.zeros(int(total * RATE))
    bell(659.25, 1.2, 0.0, out)   # E5, "ding"
    bell(523.25, 1.5, 0.38, out)  # C5, "dong"
    fade = np.ones_like(out); n = int(0.25 * RATE); fade[-n:] = np.linspace(1, 0, n)
    out = out * fade
    out = out / np.max(np.abs(out)) * 0.45  # about as loud as the other sounds, not startling
    pcm = (out * 32767).astype("<i2")
    wav = os.path.join(ROOT, "assets/sounds/turn-doorbell.wav")
    with wave.open(wav, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-b:a", "96k", os.path.join(ROOT, "web/static/sounds/turn-doorbell.mp3")], check=True)
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-c:a", "libvorbis", "-q:a", "4", os.path.join(ROOT, "app/src/main/res/raw/turn_doorbell.ogg")], check=True)


if __name__ == "__main__":
    main()
