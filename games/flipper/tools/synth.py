#!/usr/bin/env python3
"""Synthesises the flipper game's sound effects and its music loop as mono 16-bit 44.1 kHz WAVs.

Usage: python3 games/flipper/tools/synth.py [--out DIR]

The effects are written as WAV files the game loads directly. The music loop is written as
lounge.wav into the same folder and, when SoX is on the PATH, converted to music.ogg (the engine
streams music from OGG only) and the WAV removed.

The output is deterministic: a fixed seed and no clock, so two runs write identical WAV bytes.
"""
import argparse
import math
import random
import shutil
import struct
import subprocess
import wave
from pathlib import Path

RATE = 44100
PEAK = 0.9
FADE_SECONDS = 0.005


# ---- Building blocks ---------------------------------------------------------------------------


def seconds(n):
    """Number of samples in n seconds."""
    return int(RATE * n)


def square(phase, duty=0.5):
    """+1 for the duty share of each cycle, -1 for the rest."""
    return 1.0 if (phase % 1.0) < duty else -1.0


def triangle(phase):
    """A triangle wave between -1 and 1."""
    p = phase % 1.0
    return 4 * p - 1 if p < 0.5 else 3 - 4 * p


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
    """One-pole high-pass: the input less its low-passed self."""
    low = lowpass(samples, cutoff)
    return [x - l for x, l in zip(samples, low)]


def mix(layers, total):
    """Mixes (start seconds, samples, gain) layers into one buffer total seconds long."""
    out = [0.0] * seconds(total)
    for start, samples, gain in layers:
        offset = seconds(start)
        for i, s in enumerate(samples):
            if offset + i < len(out):
                out[offset + i] += s * gain
    return out


def envelope(i, n, attack, decay):
    """A quick linear attack of attack seconds, then an exponential fall of decay per second."""
    t = i / RATE
    return min(1.0, t / attack) * math.exp(-decay * t)


def tone(freq, length, wave_shape="sine", decay=6.0, attack=0.002, glide_to=None, vibrato=0.0):
    """One note: a sine, square or triangle at freq Hz, optionally gliding to glide_to Hz."""
    n = seconds(length)
    out, phase = [], 0.0
    for i in range(n):
        t = i / n
        f = freq if glide_to is None else freq * (glide_to / freq) ** t
        f *= 1 + vibrato * math.sin(2 * math.pi * 6 * i / RATE)
        phase += f / RATE
        if wave_shape == "square":
            s = square(phase, 0.5)
        elif wave_shape == "triangle":
            s = triangle(phase)
        else:
            s = math.sin(2 * math.pi * phase)
        out.append(s * envelope(i, n, attack, decay))
    return out


def noise(rng, length, decay, smooth=0.5):
    """A burst of smoothed white noise dying away at decay per second."""
    n = seconds(length)
    out, y = [], 0.0
    for i in range(n):
        y += smooth * ((rng.random() * 2 - 1) - y)
        out.append(y * envelope(i, n, 0.001, decay))
    return out


# ---- The effects -------------------------------------------------------------------------------


def flipper(rng):
    # A flipper coil firing: a hard low thump and a short click of noise, 90 ms.
    thump = tone(140.0, 0.09, "sine", decay=40.0, glide_to=60.0)
    click = noise(rng, 0.03, 120.0, smooth=0.8)
    return lowpass(mix([(0.0, thump, 1.0), (0.0, click, 0.6)], 0.09), 4000.0)


def bumper(rng):
    # A pop bumper: a bright metallic pop, two detuned squares falling fast over a thump, 180 ms.
    a = tone(880.0, 0.18, "square", decay=22.0, glide_to=440.0)
    b = tone(1320.0, 0.12, "square", decay=30.0, glide_to=700.0)
    thump = tone(110.0, 0.12, "sine", decay=30.0)
    return lowpass(mix([(0.0, a, 0.5), (0.0, b, 0.3), (0.0, thump, 0.9)], 0.18), 6000.0)


def sling(rng):
    # A slingshot: a snappy rubber twang, a triangle bending down under a burst of noise, 150 ms.
    twang = tone(520.0, 0.15, "triangle", decay=18.0, glide_to=260.0)
    snap = noise(rng, 0.04, 80.0, smooth=0.6)
    return lowpass(mix([(0.0, twang, 1.0), (0.0, snap, 0.5)], 0.15), 5000.0)


def target(rng):
    # A drop target falling: a dull knock and a short rattle, 200 ms.
    knock = tone(200.0, 0.2, "sine", decay=25.0, glide_to=120.0)
    rattle = noise(rng, 0.12, 30.0, smooth=0.3)
    return lowpass(mix([(0.0, knock, 1.0), (0.02, rattle, 0.4)], 0.2), 3000.0)


def lane(rng):
    # A lane lit: a soft rising pair of bell tones, A5 then E6, 260 ms.
    layers = [(0.0, tone(880.0, 0.2, "sine", decay=10.0), 1.0), (0.07, tone(1318.5, 0.19, "sine", decay=10.0), 1.0)]
    return mix(layers, 0.26)


def orbit(rng):
    # An orbit lap: a whoosh of noise rising through a sweep, then a chime, 450 ms.
    n = seconds(0.3)
    whoosh, y = [], 0.0
    for i in range(n):
        y += 0.2 * ((rng.random() * 2 - 1) - y)
        t = i / n
        whoosh.append(y * math.sin(math.pi * t))
    whoosh = highpass(whoosh, 600.0)
    sweep = tone(300.0, 0.3, "triangle", decay=2.0, glide_to=1200.0)
    chime = tone(1567.98, 0.2, "sine", decay=12.0)
    return mix([(0.0, whoosh, 0.6), (0.0, sweep, 0.35), (0.25, chime, 0.8)], 0.45)


def saucer_catch(rng):
    # The saucer catches the ball: a low clunk and a falling chirp, 300 ms.
    clunk = tone(90.0, 0.2, "sine", decay=18.0)
    chirp = tone(1200.0, 0.25, "triangle", decay=10.0, glide_to=300.0)
    return lowpass(mix([(0.0, clunk, 1.0), (0.03, chirp, 0.5)], 0.3), 4000.0)


def saucer_kick(rng):
    # The saucer kicks the ball out: a hard pop and a rising zip, 220 ms.
    pop = tone(160.0, 0.12, "sine", decay=30.0, glide_to=80.0)
    zip_up = tone(300.0, 0.2, "square", decay=12.0, glide_to=1500.0)
    return lowpass(mix([(0.0, pop, 1.0), (0.02, zip_up, 0.35)], 0.22), 5000.0)


def plunger_pull(rng):
    # The plunger pulled back: a creaking spring, a slow wobbling sweep down, 400 ms.
    n = seconds(0.4)
    out, phase = [], 0.0
    for i in range(n):
        t = i / n
        f = 240.0 * (120.0 / 240.0) ** t * (1 + 0.1 * math.sin(2 * math.pi * 25 * i / RATE))
        phase += f / RATE
        out.append(square(phase, 0.3) * (0.3 + 0.7 * t) * min(1.0, (1 - t) * 20))
    return lowpass(out, 1800.0)


def launch(rng):
    # The ball launched: a spring's twang and a whoosh up the lane, 350 ms.
    twang = tone(180.0, 0.35, "triangle", decay=8.0, glide_to=700.0)
    whoosh = highpass(noise(rng, 0.3, 8.0, smooth=0.4), 800.0)
    return lowpass(mix([(0.0, twang, 0.8), (0.0, whoosh, 0.5)], 0.35), 6000.0)


def saved(rng):
    # The ball saver returns a ball: C6 G5 C6 E6, quick and bright, 500 ms.
    notes = [(0.0, 1046.5), (0.08, 783.99), (0.16, 1046.5), (0.24, 1318.5)]
    layers = [(start, tone(freq, 0.25, "square", decay=12.0), 0.6) for start, freq in notes]
    return lowpass(mix(layers, 0.5), 5000.0)


def drain(rng):
    # A ball drains: a long sad slide down from 400 Hz to 70 Hz, 800 ms.
    slide = tone(400.0, 0.8, "triangle", decay=2.5, glide_to=70.0, vibrato=0.02)
    return lowpass(slide, 2500.0)


def tick(rng):
    # One step of the bonus count: a short high blip, 40 ms.
    return lowpass(tone(1760.0, 0.04, "square", decay=60.0), 6000.0)


def multiball(rng):
    # Multiball: a rising arpeggio C5 E5 G5 C6 E6 G6 and a held chord under a siren wobble, 1.2 s.
    run = [523.25, 659.25, 783.99, 1046.5, 1318.5, 1567.98]
    layers = [(i * 0.07, tone(f, 0.3, "square", decay=8.0), 0.45) for i, f in enumerate(run)]
    for f in (523.25, 659.25, 783.99):
        layers.append((0.45, tone(f, 0.75, "triangle", decay=2.5, vibrato=0.01), 0.5))
    return lowpass(mix(layers, 1.2), 5000.0)


def gameover(rng):
    # Game over: G4 F#4 F4, then E4 held and sinking, 1.5 s.
    layers = [
        (0.00, tone(392.0, 0.3, "triangle", decay=3.0), 1.0),
        (0.30, tone(369.99, 0.3, "triangle", decay=3.0), 1.0),
        (0.60, tone(349.23, 0.3, "triangle", decay=3.0), 1.0),
        (0.90, tone(329.63, 0.6, "triangle", decay=2.0, glide_to=260.0, vibrato=0.01), 1.0),
    ]
    return lowpass(mix(layers, 1.5), 3000.0)


def button(rng):
    # A menu press: a short soft click and blip, 70 ms.
    return lowpass(mix([(0.0, tone(990.0, 0.07, "sine", decay=40.0), 1.0), (0.0, noise(rng, 0.01, 300.0), 0.3)], 0.07), 6000.0)


EFFECTS = (
    ("flipper", flipper),
    ("bumper", bumper),
    ("sling", sling),
    ("target", target),
    ("lane", lane),
    ("orbit", orbit),
    ("saucer_catch", saucer_catch),
    ("saucer_kick", saucer_kick),
    ("plunger_pull", plunger_pull),
    ("launch", launch),
    ("saved", saved),
    ("drain", drain),
    ("tick", tick),
    ("multiball", multiball),
    ("gameover", gameover),
    ("button", button),
)


# ---- The music ---------------------------------------------------------------------------------

BPM = 96
BEAT = 60.0 / BPM
BARS = 12  # 12 bars of 4/4 at 96 beats a minute: exactly 30 seconds

# A laid-back lounge turnaround, one chord a bar: Dm9, G13, Cmaj9, A7(b9), as MIDI note numbers.
CHORDS = [
    [50, 53, 57, 60, 64],  # D F A C E
    [43, 53, 59, 64, 69],  # G F B E A
    [48, 52, 55, 59, 62],  # C E G B D
    [45, 55, 58, 61, 64],  # A G Bb C# E
]
BASS = [  # a walking bass, four quarter notes a bar
    [38, 41, 45, 47],
    [43, 47, 50, 49],
    [36, 40, 43, 44],
    [45, 43, 41, 40],
]
# The melody, as (beat in the four-bar phrase, MIDI note, beats long); the last phrase answers.
MELODY_A = [(0, 69, 1.5), (1.5, 72, 0.5), (2, 74, 2), (4.5, 71, 0.5), (5, 69, 1), (6, 67, 2),
            (8, 64, 1.5), (9.5, 67, 0.5), (10, 71, 2), (12.5, 73, 0.5), (13, 72, 1), (14, 69, 2)]
MELODY_B = [(0, 74, 1), (1, 72, 1), (2, 69, 2), (4.5, 65, 0.5), (5, 67, 1), (6, 71, 2),
            (8, 72, 1), (9, 71, 1), (10, 67, 1.5), (12, 69, 1), (13, 67, 1), (14, 64, 2)]


def midi(note):
    """Frequency in Hz of a MIDI note number."""
    return 440.0 * 2 ** ((note - 69) / 12)


def electric_piano(freq, length):
    """A soft electric piano: a sine modulated by a fading sine, with a slow tremolo."""
    n = seconds(length)
    out = []
    for i in range(n):
        t = i / RATE
        index = 1.2 * math.exp(-6 * t)
        mod = index * math.sin(2 * math.pi * freq * 2 * t)
        tremolo = 1 - 0.15 * (1 + math.sin(2 * math.pi * 4.5 * t)) / 2
        env = min(1.0, t / 0.004) * math.exp(-1.6 * t) * min(1.0, (n - i) / (RATE * 0.05))
        out.append(math.sin(2 * math.pi * freq * t + mod) * env * tremolo)
    return out


def bass_note(freq, length):
    """A round upright-ish bass: a sine with a little of its octave, plucked."""
    n = seconds(length)
    out = []
    for i in range(n):
        t = i / RATE
        env = min(1.0, t / 0.006) * math.exp(-3.0 * t) * min(1.0, (n - i) / (RATE * 0.03))
        out.append((math.sin(2 * math.pi * freq * t) + 0.25 * math.sin(4 * math.pi * freq * t)) * env)
    return out


def lead(freq, length):
    """A mellow lead: a triangle with a gentle vibrato that comes in late."""
    n = seconds(length)
    out, phase = [], 0.0
    for i in range(n):
        t = i / RATE
        depth = 0.006 * min(1.0, t / 0.4)
        phase += freq * (1 + depth * math.sin(2 * math.pi * 5.2 * t)) / RATE
        env = min(1.0, t / 0.03) * math.exp(-0.8 * t) * min(1.0, (n - i) / (RATE * 0.06))
        out.append(triangle(phase) * env)
    return lowpass(out, 2500.0)


def lounge(rng):
    """Thirty seconds of laid-back synth lounge that loops without a seam."""
    total = seconds(BARS * 4 * BEAT)
    out = [0.0] * total

    def add(start_beats, samples, gain):
        # Wraps past the end to the start, so the tails of the last bar ring into the first.
        offset = seconds(start_beats * BEAT)
        for i, s in enumerate(samples):
            out[(offset + i) % total] += s * gain

    for bar in range(BARS):
        chord = CHORDS[bar % 4]
        start = bar * 4
        # The piano comps on beat 1 and on the "and" of 2, a little swung.
        for hit, length, gain in ((0, 1.6, 0.11), (1.66, 2.2, 0.08)):
            for k, note in enumerate(chord):
                add(start + hit + k * 0.01, electric_piano(midi(note), length * BEAT), gain)
        for beat, note in enumerate(BASS[bar % 4]):
            add(start + beat, bass_note(midi(note), 0.95 * BEAT), 0.34)
        # Brushes: a soft hat on every beat and a swung one before beats 2 and 4.
        for hat in (0, 1, 1.66, 2, 3, 3.66):
            add(start + hat, highpass(noise(rng, 0.09, 40.0, smooth=0.9), 5000.0), 0.06 if hat % 1 == 0 else 0.04)
        # A soft kick on 1 and 3.
        for kick in (0, 2):
            add(start + kick, tone(70.0, 0.25, "sine", decay=14.0, glide_to=45.0), 0.25)
    phrases = (MELODY_A, MELODY_B, MELODY_A)
    for index, phrase in enumerate(phrases):
        for beat, note, length in phrase:
            add(index * 16 + beat, lead(midi(note), length * BEAT * 0.95), 0.16)
    return out


# ---- Output ------------------------------------------------------------------------------------


def finish(samples, fade=True):
    """Normalises to PEAK and, for effects, fades both ends over FADE_SECONDS."""
    if fade:
        count = seconds(FADE_SECONDS)
        for i in range(count):
            gain = i / count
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
    for name, make in EFFECTS:
        samples = finish(make(random.Random(1234)))
        path = args.out / f"{name}.wav"
        write(path, samples)
        print(f"{path.name}: {len(samples) / RATE * 1000:.0f} ms, {path.stat().st_size} bytes")
    # The loop is not faded at its ends: they join without a seam.
    music = finish(lounge(random.Random(1234)), fade=False)
    wav = args.out / "lounge.wav"
    write(wav, music)
    print(f"{wav.name}: {len(music) / RATE:.1f} s")
    sox = shutil.which("sox")
    if sox is None:
        print("sox is not on the PATH: convert lounge.wav to music.ogg by hand.")
        return
    ogg = args.out / "music.ogg"
    subprocess.run([sox, str(wav), "-C", "4", str(ogg)], check=True)
    wav.unlink()
    print(f"{ogg.name}: {ogg.stat().st_size} bytes")


if __name__ == "__main__":
    main()
