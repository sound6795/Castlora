"""Generates wooden piece sounds by modal synthesis (original audio, no third-party samples)."""
import math, random, struct, sys, wave

RATE = 44100
random.seed(9)

def clack(t, pitch=1.0, hard=1.0):
    """A wooden piece set down on a wooden board."""
    if t < 0: return 0.0
    modes = [(180, 0.55, 28), (560, 0.75, 55), (870, 1.0, 70), (1340, 0.6, 95), (2150, 0.35, 140), (3300, 0.18 * hard, 210)]
    s = sum(a * math.sin(2 * math.pi * f * pitch * t + f) * math.exp(-t * d * (0.8 + 0.4 * hard)) for f, a, d in modes)
    return s + noise_burst(t) * 0.9 * hard

_lp = [0.0]
def noise_burst(t):
    n = random.random() * 2 - 1
    _lp[0] = _lp[0] * 0.55 + n * 0.45  # soften the hiss
    return _lp[0] * math.exp(-t * 900)

def tick(t, f):
    if t < 0: return 0.0
    return (math.sin(2 * math.pi * f * t) + 0.4 * math.sin(2 * math.pi * f * 2.76 * t)) * math.exp(-t * 18) * 0.35

def write(name, seconds, fn):
    frames = [fn(i / RATE) for i in range(int(seconds * RATE))]
    peak = max(abs(x) for x in frames) or 1
    fade = int(RATE * 0.01)
    for i in range(fade):
        frames[-1 - i] *= i / fade
    with wave.open(f"{sys.argv[1]}/{name}.wav", "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(x / peak * 0.9 * 32767)) for x in frames))

write("snd_move", 0.16, lambda t: clack(t))
write("snd_capture", 0.24, lambda t: clack(t, 1.12, 1.6) + 0.75 * clack(t - 0.045, 0.92, 1.2))
write("snd_castle", 0.3, lambda t: clack(t) + 0.9 * clack(t - 0.12, 0.95))
write("snd_check", 0.5, lambda t: clack(t, 1.05, 1.3) + tick(t - 0.06, 1568) + 0.7 * tick(t - 0.06, 2093))
write("snd_end", 1.3, lambda t: 0.8 * clack(t, 0.85) + tick(t - 0.12, 784) + tick(t - 0.3, 988) + tick(t - 0.48, 1175))
write("snd_error", 0.32, lambda t: clack(t, 0.55, 0.5) + clack(t - 0.15, 0.5, 0.5))
