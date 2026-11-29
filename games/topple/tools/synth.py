#!/usr/bin/env python3
"""Synthesises Topple's sound effects and its march as mono 16-bit 44.1 kHz WAV files.

Usage: python3 games/topple/tools/synth.py [--out DIR]

Writes the effects as WAV files into DIR (games/topple/assets/ by default), and the looping march
as music.ogg there, through SoX, which needs to be on PATH with Vorbis support. The samples are
deterministic, a fixed seed and no clock, so two runs write identical WAV files.
"""
import argparse
import math
import random
import shutil
import struct
import subprocess
import tempfile
import wave
from pathlib import Path

RATE = 44100
PEAK = 0.9
FADE_SECONDS = 0.005


def square(phase, duty=0.5):
    """A square wave: +1 for the duty share of each cycle, -1 for the rest."""
    return 1.0 if (phase % 1.0) < duty else -1.0


def triangle(phase):
    """A triangle wave from -1 to 1, the soft hum of an old console's bass channel."""
    p = phase % 1.0
    return 4.0 * p - 1.0 if p < 0.5 else 3.0 - 4.0 * p


def lowpass(samples, cutoff):
    """One-pole low-pass, to take the fizz off square waves and noise."""
    a = 1 - math.exp(-2 * math.pi * cutoff / RATE)
    y = 0.0
    out = []
    for x in samples:
        y += a * (x - y)
        out.append(y)
    return out


def highpass(samples, cutoff):
    """One-pole high-pass: what the low-pass would take away."""
    low = lowpass(samples, cutoff)
    return [x - l for x, l in zip(samples, low)]


def mix(layers, total):
    """Mixes (start seconds, samples, gain) layers into one buffer total seconds long."""
    out = [0.0] * int(RATE * total)
    for start, samples, gain in layers:
        offset = int(RATE * start)
        for i, s in enumerate(samples):
            if offset + i < len(out):
                out[offset + i] += s * gain
    return out


def tone(freq, seconds, wave_shape=square, decay=6.0, vibrato=0.0, duty=0.5):
    """One note: freq Hz for seconds, dying away at decay per second, with an optional vibrato."""
    n = int(RATE * seconds)
    out, phase = [], 0.0
    for i in range(n):
        s = i / RATE
        f = freq * (1 + vibrato * math.sin(2 * math.pi * 6 * s))
        phase += f / RATE
        env = math.exp(-decay * s) * min(1.0, s / 0.003)
        out.append((wave_shape(phase, duty) if wave_shape is square else wave_shape(phase)) * env)
    return out


def glide(start, end, seconds, duty, decay, wobble=0.0):
    """A square wave gliding from start to end Hz, dying away at decay per second, wobbling by wobble."""
    n = int(RATE * seconds)
    out, phase = [], 0.0
    for i in range(n):
        t = i / n
        freq = start * (end / start) ** t * (1 + wobble * math.sin(2 * math.pi * 25 * i / RATE))
        phase += freq / RATE
        env = math.exp(-decay * i / RATE) * min(1.0, i / (RATE * 0.003))
        out.append(square(phase, duty) * env)
    return out


def noise(rng, seconds, decay):
    """White noise dying away at decay per second."""
    n = int(RATE * seconds)
    return [(rng.random() * 2 - 1) * math.exp(-decay * i / RATE) for i in range(n)]


def stretch(rng):
    # The sling's bands creaking as they stretch: a low buzz rising from 110 Hz to 240 Hz, its
    # loudness flickering 30 times a second like rope fibres, 400 ms.
    n = int(RATE * 0.4)
    out, phase = [], 0.0
    for i in range(n):
        t = i / n
        phase += (110.0 * (240.0 / 110.0) ** t) / RATE
        creak = 0.55 + 0.45 * math.sin(2 * math.pi * 30 * i / RATE) ** 2
        env = min(1.0, i / (RATE * 0.03)) * (1 - t) ** 0.5
        out.append(square(phase, 0.3) * creak * env)
    return lowpass(out, 1800.0)


def launch(rng):
    # The throw: a twang of the bands, a sine at 190 Hz wavering and dying fast, under a whoosh of
    # noise that brightens and fades, 350 ms.
    twang = []
    for i in range(int(RATE * 0.35)):
        s = i / RATE
        twang.append(math.sin(2 * math.pi * 190 * s * (1 + 0.04 * math.sin(2 * math.pi * 14 * s))) * math.exp(-9 * s))
    whoosh = lowpass(noise(rng, 0.35, 7.0), 2500.0)
    return mix([(0.0, twang, 0.8), (0.02, whoosh, 0.9)], 0.35)


def hit_stone(rng):
    # A stone striking stone: a sharp click of bright noise over a low thump at 85 Hz, 160 ms.
    click = highpass(noise(rng, 0.03, 120.0), 2000.0)
    thump = [math.sin(2 * math.pi * 85 * i / RATE) * math.exp(-28 * i / RATE) for i in range(int(RATE * 0.16))]
    body = lowpass(noise(rng, 0.12, 30.0), 900.0)
    return mix([(0.0, click, 0.8), (0.0, thump, 1.0), (0.0, body, 0.8)], 0.16)


def hit_wood(rng):
    # A stone knocking wood: a hollow knock of two damped sines, 410 Hz and 630 Hz, and a tap of noise, 200 ms.
    n = int(RATE * 0.2)
    knock = [
        (math.sin(2 * math.pi * 410 * i / RATE) + 0.6 * math.sin(2 * math.pi * 630 * i / RATE)) * math.exp(-30 * i / RATE)
        for i in range(n)
    ]
    tap = lowpass(noise(rng, 0.02, 150.0), 3000.0)
    return mix([(0.0, knock, 1.0), (0.0, tap, 0.6)], 0.2)


def bolt_snap(rng):
    # An iron bolt snapping: a crack of high noise and the ring of three high partials, 350 ms.
    crack = highpass(noise(rng, 0.04, 80.0), 3000.0)
    ring = []
    for i in range(int(RATE * 0.35)):
        s = i / RATE
        ring.append(
            (math.sin(2 * math.pi * 1870 * s) + 0.7 * math.sin(2 * math.pi * 2950 * s) + 0.4 * math.sin(2 * math.pi * 4410 * s))
            * math.exp(-14 * s)
        )
    return mix([(0.0, crack, 1.0), (0.005, ring, 0.45)], 0.35)


def goblin_down(rng):
    # A goblin knocked out: a squeaky square falling from 900 Hz to 180 Hz with a wobble, then a
    # little pop, 500 ms.
    fall = glide(900.0, 180.0, 0.38, duty=0.25, decay=3.0, wobble=0.06)
    pop = tone(1320.0, 0.08, decay=40.0, duty=0.5)
    return lowpass(mix([(0.0, fall, 0.9), (0.4, pop, 0.6)], 0.5), 5000.0)


def level_clear(rng):
    # The level cleared: a trumpet call, G4 G4 G4 then C5, and a held C5 E5 G5 chord, 1.7 s.
    call = [(0.00, 392.00, 0.11), (0.13, 392.00, 0.11), (0.26, 392.00, 0.11), (0.39, 523.25, 0.3)]
    layers = [(start, tone(freq, length, decay=3.0, duty=0.25), 0.8) for start, freq, length in call]
    for freq in (523.25, 659.25, 783.99):
        layers.append((0.72, tone(freq, 0.95, decay=2.0, duty=0.5, vibrato=0.005), 0.5))
    return lowpass(mix(layers, 1.7), 5000.0)


def level_failed(rng):
    # The level failed: a sad slide down, G4, F#4, F4, then E4 held and wavering, 1.5 s.
    layers = [
        (0.00, tone(392.00, 0.3, decay=2.5), 1.0),
        (0.30, tone(369.99, 0.3, decay=2.5), 1.0),
        (0.60, tone(349.23, 0.3, decay=2.5), 1.0),
        (0.90, tone(329.63, 0.6, decay=1.8, vibrato=0.02), 1.0),
    ]
    return lowpass(mix(layers, 1.5), 2500.0)


def button(rng):
    # A menu press: a short blip at A5, 70 ms.
    return lowpass(tone(880.0, 0.07, decay=25.0, duty=0.25), 6000.0)


# The march: 12 bars of 4/4 at 120 beats a minute, 24 seconds, in C major, ending on G so that it
# leads back into its first bar. Notes are (name, beats); "r" is a rest.
NOTE_INDEX = {"C": 0, "D": 2, "E": 4, "F": 5, "G": 7, "A": 9, "B": 11}
BEAT = 0.5

MELODY = [
    # A: the call.
    ("C5", 1), ("C5", 0.5), ("D5", 0.5), ("E5", 1), ("C5", 1),
    ("G5", 1), ("E5", 1), ("C5", 2),
    ("F5", 1), ("E5", 1), ("D5", 1), ("C5", 1),
    ("D5", 2), ("G4", 2),
    # A': the call again, reaching higher.
    ("C5", 1), ("C5", 0.5), ("D5", 0.5), ("E5", 1), ("G5", 1),
    ("A5", 1), ("G5", 1), ("E5", 2),
    ("F5", 1), ("D5", 1), ("B4", 1), ("G4", 1),
    ("C5", 3), ("r", 1),
    # B: the drum-led answer.
    ("E5", 0.5), ("E5", 0.5), ("E5", 1), ("D5", 1), ("C5", 1),
    ("D5", 0.5), ("D5", 0.5), ("D5", 1), ("E5", 1), ("G5", 1),
    ("A5", 1), ("G5", 1), ("F5", 1), ("E5", 1),
    ("D5", 2), ("G5", 2),
]

# The root of each bar's chord, for the bass, which plays root and fifth in turn on every beat.
CHORDS = ["C3", "C3", "F3", "G3", "C3", "A2", "F3", "C3", "C3", "G3", "F3", "G3"]


def frequency(name):
    """Returns the frequency of a note such as "C5" or "F#4", with A4 at 440 Hz."""
    letter, rest = name[0], name[1:]
    sharp = rest.startswith("#")
    octave = int(rest[1:] if sharp else rest)
    semitone = NOTE_INDEX[letter] + (1 if sharp else 0) + 12 * (octave + 1)
    return 440.0 * 2 ** ((semitone - 69) / 12)


def march(rng):
    bars = len(CHORDS)
    total = bars * 4 * BEAT
    layers = []
    time = 0.0
    for name, beats in MELODY:
        if name != "r":
            length = beats * BEAT * 0.9
            layers.append((time, tone(frequency(name), length, decay=1.5, duty=0.25), 0.28))
        time += beats * BEAT
    for bar, root in enumerate(CHORDS):
        low = frequency(root)
        for beat in range(4):
            freq = low if beat % 2 == 0 else low * 1.5
            layers.append((bar * 4 * BEAT + beat * BEAT, tone(freq, BEAT * 0.85, wave_shape=triangle, decay=3.0), 0.45))
            # A kick on beats 1 and 3, a snare on 2 and 4, and a roll of eighths at the end of the
            # last bar, which leads back to the start.
            start = bar * 4 * BEAT + beat * BEAT
            if beat % 2 == 0:
                kick = [math.sin(2 * math.pi * 60 * (1 + 2 * math.exp(-40 * i / RATE)) * i / RATE) * math.exp(-18 * i / RATE)
                        for i in range(int(RATE * 0.15))]
                layers.append((start, kick, 0.5))
            if beat % 2 == 1 or (bar == bars - 1 and beat >= 2):
                layers.append((start, highpass(noise(rng, 0.12, 30.0), 1200.0), 0.22))
            if bar == bars - 1 and beat >= 2:
                layers.append((start + BEAT / 2, highpass(noise(rng, 0.1, 35.0), 1200.0), 0.18))
    return lowpass(mix(layers, total), 6000.0)


def finish(samples, fade=True):
    if fade:
        n = int(RATE * FADE_SECONDS)
        for i in range(n):
            gain = i / n
            samples[i] *= gain
            samples[-1 - i] *= gain
    scale = PEAK / max(abs(s) for s in samples)
    return [s * scale for s in samples]


def write(path, samples):
    with wave.open(str(path), "wb") as f:
        f.setnchannels(1)
        f.setsampwidth(2)
        f.setframerate(RATE)
        f.writeframes(b"".join(struct.pack("<h", int(round(s * 32767))) for s in samples))


def main():
    default = Path(__file__).resolve().parent.parent / "assets"
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, default=default, help="output folder")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    sounds = (
        ("stretch", stretch),
        ("launch", launch),
        ("hit_stone", hit_stone),
        ("hit_wood", hit_wood),
        ("bolt_snap", bolt_snap),
        ("goblin_down", goblin_down),
        ("level_clear", level_clear),
        ("level_failed", level_failed),
        ("button", button),
    )
    for name, make in sounds:
        samples = finish(make(random.Random(1234)))
        path = args.out / f"{name}.wav"
        write(path, samples)
        print(f"{path.name}: {len(samples) / RATE * 1000:.0f} ms, {path.stat().st_size} bytes")
    # The march loops, so its ends are not faded: the last bar's roll runs straight into the first.
    music = finish(march(random.Random(1234)), fade=False)
    sox = shutil.which("sox")
    if sox is None:
        raise SystemExit("SoX is not on PATH; it turns the march into music.ogg.")
    with tempfile.TemporaryDirectory() as folder:
        wav = Path(folder) / "music.wav"
        write(wav, music)
        ogg = args.out / "music.ogg"
        subprocess.run([sox, str(wav), "-C", "4", str(ogg)], check=True)
    print(f"music.ogg: {len(music) / RATE:.1f} s, {ogg.stat().st_size} bytes")


if __name__ == "__main__":
    main()
