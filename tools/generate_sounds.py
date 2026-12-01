#!/usr/bin/env python3
"""Synthesises the interface sounds bundled in tvkit/src/main/res/raw.

Every sound is generated from sine partials and decay envelopes; none is
sampled from another product. Output is 48 kHz mono 16-bit PCM and is
deterministic, so a re-run without parameter changes leaves the files as they
are.
"""
import math
import pathlib
import struct
import wave

RATE = 48_000
OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "tvkit/src/main/res/raw"


def tone(millis, start_hz, end_hz, decay_millis, level, attack_millis=1.5, overtone=0.0):
    """A sine gliding from start_hz to end_hz under an exponential decay."""
    count = int(RATE * millis / 1000)
    phase = 0.0
    samples = []
    for i in range(count):
        t = i / RATE
        hz = start_hz + (end_hz - start_hz) * i / count
        phase += 2 * math.pi * hz / RATE
        attack = min(1.0, t * 1000 / attack_millis)
        release = min(1.0, (count - i) / (RATE * 0.004))
        envelope = attack * release * math.exp(-t * 1000 / decay_millis)
        value = (math.sin(phase) + overtone * math.sin(2 * phase)) / (1 + overtone)
        samples.append(level * envelope * value)
    return samples


def overlay(first, second, offset_millis):
    offset = int(RATE * offset_millis / 1000)
    mixed = list(first) + [0.0] * max(0, offset + len(second) - len(first))
    for i, value in enumerate(second):
        mixed[offset + i] += value
    return mixed


def write(name, samples):
    with wave.open(str(OUTPUT / f"{name}.wav"), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(RATE)
        out.writeframes(b"".join(struct.pack("<h", int(max(-1.0, min(1.0, s)) * 32767)) for s in samples))


if __name__ == "__main__":
    OUTPUT.mkdir(parents=True, exist_ok=True)
    write("tvkit_focus", tone(35, 1500, 1250, decay_millis=7, level=0.22, overtone=0.15))
    write(
        "tvkit_select",
        overlay(
            tone(60, 740, 760, decay_millis=20, level=0.24, overtone=0.2),
            tone(90, 1110, 1120, decay_millis=28, level=0.20, overtone=0.1),
            offset_millis=35,
        ),
    )
    write("tvkit_back", tone(90, 760, 480, decay_millis=30, level=0.24, overtone=0.15))
    write("tvkit_edge", tone(80, 190, 120, decay_millis=24, level=0.38, attack_millis=3))
