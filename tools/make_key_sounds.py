"""Makes the sounds of the keys in app/src/main/res/raw, from scratch: python tools/make_key_sounds.py

Each kind has one for the letters, the space bar, Enter and Delete. Nothing is recorded, so
there is no license to follow.
"""
import math
import random
import struct
import wave
from pathlib import Path

# That of most phones: any other, or a change of pitch, and Android plays them later.
RATE = 48000
OUT = Path(__file__).parent.parent / "app/src/main/res/raw"


def tone(hz, decay_ms, level=1.0, start_ms=0.0, to_hz=None, sweep_ms=30.0):
    """A sine that dies away, sliding to [to_hz] if given."""
    phase = 0.0

    def at(t):
        nonlocal phase
        t -= start_ms / 1000
        if t < 0:
            return 0.0
        now = hz if to_hz is None else to_hz + (hz - to_hz) * math.exp(-t * 1000 / sweep_ms)
        phase += 2 * math.pi * now / RATE
        # Half a millisecond to rise, or it would crack.
        return level * math.sin(phase) * math.exp(-t * 1000 / decay_ms) * min(1.0, t * 2000)
    return at


def noise(decay_ms, level=1.0, start_ms=0.0, low=0.0, high=1.0, seed=1):
    """A burst of noise between two one-pole filters: [high] lets the top through, [low] takes the bottom away."""
    dice = random.Random(seed)
    smooth = floor = 0.0

    def at(t):
        nonlocal smooth, floor
        t -= start_ms / 1000
        if t < 0:
            return 0.0
        smooth += high * (dice.uniform(-1, 1) - smooth)
        floor += low * (smooth - floor)
        return level * (smooth - floor) * math.exp(-t * 1000 / decay_ms)
    return at


def save(name, length_ms, *parts):
    count = int(RATE * length_ms / 1000)
    samples = [sum(part(i / RATE) for part in parts) for i in range(count)]
    peak = max(abs(s) for s in samples)
    fade = int(RATE * 0.004)
    frames = b"".join(
        struct.pack("<h", int(s / peak * 0.9 * 32767 * min(1.0, (count - i) / fade))) for i, s in enumerate(samples)
    )
    with wave.open(str(OUT / f"{name}.wav"), "wb") as file:
        file.setnchannels(1)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(frames)


def mechanical(name, body, length_ms, seed):
    # The click of the switch, then the key hitting the plate.
    save(name, length_ms,
         noise(1.6, 1.0, low=0.35, high=0.9, seed=seed), tone(3100, 3, 0.35),
         noise(5, 0.8, start_ms=4, low=0.03, high=0.35, seed=seed + 1),
         tone(body, 14, 0.75, start_ms=4), tone(body * 2.7, 6, 0.3, start_ms=4))


def typewriter(name, thump, length_ms, seed, *more):
    # The lever, then the hammer on the paper, with the metal ringing after it.
    save(name, length_ms,
         noise(1.5, 0.35, low=0.3, high=0.8, seed=seed),
         noise(4, 1.0, start_ms=5, low=0.08, high=0.8, seed=seed + 1),
         tone(2130, 12, 0.35, start_ms=5), tone(3470, 9, 0.28, start_ms=5), tone(5210, 6, 0.18, start_ms=5),
         tone(thump, 22, 0.8, start_ms=5), *more)


def main():
    mechanical("sound_mechanical_key", 420, 60, 3)
    mechanical("sound_mechanical_space", 230, 85, 13)
    mechanical("sound_mechanical_enter", 310, 75, 23)
    mechanical("sound_mechanical_delete", 350, 65, 33)

    typewriter("sound_typewriter_key", 190, 90, 5)
    typewriter("sound_typewriter_space", 130, 110, 15)
    typewriter("sound_typewriter_delete", 155, 95, 35)
    # The bell at the end of the line.
    typewriter("sound_typewriter_enter", 160, 520, 25,
               tone(2637, 170, 0.55, start_ms=30), tone(5290, 90, 0.2, start_ms=30), tone(7120, 45, 0.1, start_ms=30))

    save("sound_drop_key", 90, tone(520, 22, to_hz=1500, sweep_ms=26))
    save("sound_drop_space", 120, tone(330, 32, to_hz=950, sweep_ms=36))
    save("sound_drop_enter", 190, tone(470, 20, to_hz=1300, sweep_ms=26), tone(700, 26, 0.9, start_ms=75, to_hz=1900, sweep_ms=26))
    save("sound_drop_delete", 100, tone(1300, 24, to_hz=430, sweep_ms=26))

    save("sound_wood_key", 90, tone(880, 20), tone(3480, 5, 0.3), noise(1.5, 0.25, low=0.1, high=0.5, seed=7))
    save("sound_wood_space", 120, tone(587, 28), tone(2320, 7, 0.3), noise(1.5, 0.25, low=0.1, high=0.5, seed=8))
    save("sound_wood_enter", 190, tone(880, 20), tone(3480, 5, 0.25), tone(1175, 34, 0.9, start_ms=80), tone(4640, 7, 0.25, start_ms=80))
    save("sound_wood_delete", 100, tone(740, 22), tone(2930, 6, 0.3), noise(1.5, 0.25, low=0.1, high=0.5, seed=9))


main()
