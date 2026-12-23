"""Generate the countdown sounds into a folder (normally app/src/main/res/raw), about -12 dBFS peak.

For each sound set two files: <set>_start.wav when the countdown appears, rising, and
<set>_end.wav with 10 seconds left, falling. The order of SETS is the order in the app.
Also tick.wav, a soft wooden tick for the optional per-second ticking, quieter than the sets.

  python3 tools/make_chime.py app/src/main/res/raw
"""
import math, os, struct, sys, wave

RATE = 22050


def partials(parts, decay):
    """A voice built from (frequency ratio, level, decay factor) partials."""
    def voice(freq, dt):
        v = 0.0
        for ratio, level, d in parts:
            v += level * math.exp(-dt / (decay * d)) * math.sin(2 * math.pi * freq * ratio * dt)
        return min(1.0, dt / 0.004) * v
    return voice


def sleepy(sag):
    """Soft and warm: slow attack, a detuned twin that wobbles gently, and a pitch that sags
    by `sag` over the first second, like a yawn."""
    def voice(freq, dt):
        t = min(dt, 1.0)
        cycles = freq * (t - sag * t * t / 2 + (1 - sag) * max(0.0, dt - 1.0))
        ph = 2 * math.pi * cycles
        env = (1 - math.exp(-dt / 0.05)) * math.exp(-dt / 1.1)
        return env * (math.sin(ph) + 0.6 * math.sin(ph * 1.004) + 0.12 * math.sin(2 * ph))
    return voice


CHIME = partials([(1, 1, 1), (2, 0.25, 1)], 0.35)
MARIMBA = partials([(1, 1, 1), (4, 0.3, 0.25), (10, 0.06, 0.1)], 0.3)

C4, F4, G4, A4, C5, E5, G5, A5 = 261.6, 349.2, 392.0, 440.0, 523.3, 659.3, 784.0, 880.0

# set: (voice, start notes, start length, end notes, end length, peak); notes are (Hz, start s)
SETS = {
    "chime": (CHIME, [(E5, 0), (A5, .32)], 1.6, [(A5, 0), (E5, .26), (A4, .52)], 2.0, 0.25),
    "marimba": (MARIMBA, [(C5, 0), (E5, .12), (G5, .24)], 1.2, [(G5, 0), (E5, .14), (C5, .28), (G4, .42)], 1.5, 0.25),
    "sleepy": (None, [(F4, 0), (A4, .38), (C5, .76)], 2.8, [(C5, 0), (A4, .45), (F4, .9), (C4, 1.35)], 3.6, 0.25),
}


def render(voice, notes, length):
    total = int(RATE * length)
    samples = [0.0] * total
    for freq, start in notes:
        first = int(RATE * start)
        for i in range(first, total):
            samples[i] += voice(freq, (i - first) / RATE)
    return samples


def write(path, samples, peak):
    scale = peak / max(abs(s) for s in samples)
    fade = int(RATE * 0.05)
    for i in range(fade):
        samples[-1 - i] *= i / fade
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(s * scale * 32767)) for s in samples))


out = sys.argv[1]
for name, (voice, start, start_len, end, end_len, peak) in SETS.items():
    v_start, v_end = (sleepy(0.008), sleepy(0.03)) if name == "sleepy" else (voice, voice)
    write(os.path.join(out, name + "_start.wav"), render(v_start, start, start_len), peak)
    write(os.path.join(out, name + "_end.wav"), render(v_end, end, end_len), peak)

# A short woodblock-like knock: inharmonic partials that die within a few tens of ms.
TICK = partials([(1, 1, 1), (2.76, 0.45, 0.5), (5.4, 0.2, 0.25)], 0.012)
write(os.path.join(out, "tick.wav"), render(TICK, [(1400, 0)], 0.09), 0.12)
