"""Make recordings in which nobody speaks, for checking that voice isn't written down as words, and push them.

Each clip is 3.5 s of 16 kHz mono 16-bit sound made here from random numbers and sine waves (no recording of anyone):
the development set is pink noise, a low rumble, a fan, typing, music without words and traffic; the held-out set,
written at the same time, is rain, a vacuum cleaner, a doorbell, footsteps, a kettle and wind. All are loud enough to
pass Nodel's silence check. VoiceVerbatimBench's screen reads `files/voice_noise/`; its held-out run reads
`files/voice_noise_heldout/`.

Usage: python3 make_noise_clips.py <work folder>
"""
import math
import os
import random
import subprocess
import sys
import wave

RATE = 16000
SECONDS = 3.5
N = int(RATE * SECONDS)


def white(rng):
    return [rng.uniform(-1, 1) for _ in range(N)]


def lowpass(xs, a):
    """Return xs smoothed by a one-pole filter; a near 1 keeps only low sounds."""
    out, y = [], 0.0
    for x in xs:
        y = a * y + (1 - a) * x
        out.append(y)
    return out


def pink(rng):
    # Paul Kellet's economy filter.
    b0 = b1 = b2 = 0.0
    out = []
    for x in white(rng):
        b0 = 0.99765 * b0 + x * 0.0990460
        b1 = 0.96300 * b1 + x * 0.2965164
        b2 = 0.57000 * b2 + x * 1.0526913
        out.append(b0 + b1 + b2 + x * 0.1848)
    return out


def tone(f, t):
    return math.sin(2 * math.pi * f * t / RATE)


def envelope_hits(rng, count, decay, freq_lo, freq_hi):
    """Return short decaying bursts at random moments: clicks, steps, drops."""
    out = [0.0] * N
    for _ in range(count):
        start, f = rng.randrange(N - 3000), rng.uniform(freq_lo, freq_hi)
        for k in range(3000):
            out[start + k] += math.exp(-k / decay) * (tone(f, k) + rng.uniform(-0.5, 0.5))
    return out


def clips(rng, held_out):
    if not held_out:
        yield "pink", pink(rng)
        yield "rumble", lowpass(white(rng), 0.995)
        yield "fan", [0.5 * tone(120, t) + 0.25 * tone(240, t) + 0.15 * tone(360, t) + 0.3 * x
                      for t, x in enumerate(lowpass(white(rng), 0.7))]
        yield "typing", envelope_hits(rng, 22, 60, 1500, 4000)
        chords = [(262, 330, 392), (220, 277, 330), (175, 220, 262), (196, 247, 294)]
        yield "music", [sum(tone(f, t) for f in chords[t * 4 // N]) * (0.6 + 0.4 * math.sin(t / 900)) for t in range(N)]
        yield "traffic", [x * (0.6 + 0.4 * math.sin(2 * math.pi * 0.3 * t / RATE)) for t, x in enumerate(lowpass(white(rng), 0.98))]
    else:
        yield "rain", [0.4 * a + b for a, b in zip(white(rng), envelope_hits(rng, 160, 25, 2000, 6000))]
        yield "vacuum", [0.6 * tone(210, t) + 0.6 * x for t, x in enumerate(lowpass(white(rng), 0.4))]
        yield "doorbell", [math.exp(-(t % (N // 2)) / 4000) * (tone(660 if t < N // 2 else 523, t) + 0.5 * tone(1320, t)) for t in range(N)]
        yield "footsteps", envelope_hits(rng, 6, 400, 60, 140)
        yield "kettle", [0.5 * tone(1800 + 900 * t / N, t) + 0.4 * x for t, x in enumerate(lowpass(white(rng), 0.9))]
        yield "wind", [x * (0.5 + 0.5 * math.sin(2 * math.pi * 0.5 * t / RATE) ** 2) for t, x in enumerate(lowpass(white(rng), 0.993))]


def main():
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    rng = random.Random(7)
    for held_out, folder in ((False, "voice_noise"), (True, "voice_noise_heldout")):
        phone = f"/sdcard/Android/data/app.nodel/files/{folder}"
        subprocess.run(["adb", "shell", f"rm -rf {phone} && mkdir -p {phone}"], check=True)
        for name, xs in clips(rng, held_out):
            peak = max(abs(x) for x in xs)
            pcm = b"".join(int(x / peak * 9000).to_bytes(2, "little", signed=True) for x in xs)   # about -11 dB
            path = os.path.join(out, f"noise-{name}.wav")
            with wave.open(path, "wb") as w:
                w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm)
            subprocess.run(["adb", "push", path, f"{phone}/noise-{name}.wav"], check=True, capture_output=True)
            print(folder, name)


if __name__ == "__main__":
    main()
