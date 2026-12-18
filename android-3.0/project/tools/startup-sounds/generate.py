"""Original startup sounds, synthesised.

Each sound is built from mechanical cues (a latch, a card or a disc going in, a motor spinning up)
and at most one short neutral tone. Nothing is sampled, measured or transcribed from a console's
own startup sound.

    python tools/startup-sounds/generate.py --out review --reel

The checked-in 44.1 kHz stereo WAV files use NumPy 2.4.4 and SciPy 1.18.0 with seeded noise.
"""

import argparse
import pathlib
import wave

import numpy as np
from scipy import signal

RATE = 44100


def frames(length):
    return int(round(length * RATE))


def clock(length):
    return np.arange(frames(length)) / RATE


def band(samples, low, high):
    return signal.sosfilt(signal.butter(2, [low, high], btype="bandpass", fs=RATE, output="sos"), samples)


def lowpass(samples, cutoff):
    return signal.sosfilt(signal.butter(2, cutoff, btype="lowpass", fs=RATE, output="sos"), samples)


def unit(samples):
    return samples / np.max(np.abs(samples))


def place(track, at, sound, gain=1.0, pan=0.0):
    """Adds a mono sound to the stereo track; pan runs from -1 (left) to 1 (right), equal power."""
    start = frames(at)
    count = min(len(sound), track.shape[1] - start)
    # Whatever is left of a tail when its buffer ends is ramped out, or it would tick.
    sound = sound[:count] * np.minimum(1, np.arange(count)[::-1] / 256)
    angle = (pan + 1) * np.pi / 4
    track[0, start:start + count] += sound * gain * np.cos(angle)
    track[1, start:start + count] += sound * gain * np.sin(angle)


def click(rng, body, decay, length=0.08):
    """A plastic part snapping home: a burst of noise and the part's own short ring."""
    t = clock(length)
    burst = unit(band(rng.standard_normal(len(t)), 1800, 9000) * np.exp(-t / (decay * 0.4)))
    ring = np.sin(2 * np.pi * body * t) * np.exp(-t / decay)
    return (0.7 * burst + 0.5 * ring) * np.minimum(1, t * RATE / 8)


def thud(rng, pitch, decay, length=0.3):
    """A lid or a tray meeting its stop: a low body that sags as it dies, and a little rumble."""
    t = clock(length)
    body = np.sin(2 * np.pi * pitch * (t - 0.6 * t * t)) * np.exp(-t / decay)
    rumble = unit(lowpass(rng.standard_normal(len(t)), 320)) * np.exp(-t / (decay * 0.6))
    return (body + 0.35 * rumble) * np.minimum(1, t * RATE / 40)


def slide(rng, length):
    """A card rubbing along its guides: hissing friction that swells and stops."""
    t = clock(length)
    grain = 0.55 + 0.45 * np.abs(unit(lowpass(rng.standard_normal(len(t)), 90)))
    swell = np.sin(np.pi * np.minimum(1, t / length)) ** 0.7
    return unit(band(rng.standard_normal(len(t)), 1500, 7000)) * grain * swell


def tok(pitch, length=0.5):
    """One struck bar, damped at once: the partials of a free bar, not a note of any tune."""
    t = clock(length)
    partials = ((1.0, 1.0, 0.09), (2.756, 0.32, 0.04), (5.404, 0.1, 0.02))
    tone = sum(gain * np.sin(2 * np.pi * pitch * ratio * t) * np.exp(-t / decay) for ratio, gain, decay in partials)
    return tone * np.minimum(1, t * RATE / 60)


def motor(rng, length, rise, low, high):
    """A spindle motor running up to speed and holding it: its hum, and the air it moves."""
    t = clock(length)
    speed = np.minimum(1, (1 - np.exp(-3.2 * t / rise)) / (1 - np.exp(-3.2)))
    phase = 2 * np.pi * np.cumsum(low + (high - low) * speed) / RATE
    wobble = 1 + 0.05 * np.sin(phase / 6)
    hum = sum(gain * np.sin(order * phase) for order, gain in ((1, 0.5), (2, 1.0), (3, 0.4), (4, 0.22), (6, 0.08)))
    noise = rng.standard_normal(len(t))
    air = (1 - speed) * unit(band(noise, 200, 800)) + speed * unit(band(noise, 500, 2200))
    return (0.6 * unit(hum) * wobble + 0.35 * air) * (0.12 + 0.88 * speed ** 1.5) * np.minimum(1, t / 0.08)


def room(rng, track, decay, level):
    """A small room around the object: a short tail of decaying noise, different in each ear."""
    t = clock(decay * 4)
    wet = np.stack([
        signal.fftconvolve(channel, lowpass(rng.standard_normal(len(t)), 5000) * np.exp(-t / decay))[:track.shape[1]]
        for channel in track
    ])
    return track + level * wet / np.max(np.abs(wet)) * np.max(np.abs(track))


def nintendo_ds():
    """A game card slid into its slot, the two clicks of the spring catch, one soft tok."""
    rng = np.random.default_rng(1)
    track = np.zeros((2, frames(1.1)))
    place(track, 0.02, slide(rng, 0.16), 0.5, pan=-0.25)
    place(track, 0.18, click(rng, 3100, 0.009), 0.9)
    place(track, 0.18, thud(rng, 170, 0.025, 0.12), 0.5)
    place(track, 0.255, click(rng, 2300, 0.007), 0.55, pan=0.1)
    place(track, 0.43, tok(740), 0.55)
    return room(rng, track, 0.05, 0.1)


def playstation():
    """A lid pressed shut, its latch, then the disc spun up, the sled seeking, the drive settling."""
    rng = np.random.default_rng(2)
    track = np.zeros((2, frames(2.5)))
    place(track, 0.02, thud(rng, 92, 0.045), 0.9)
    place(track, 0.055, click(rng, 2600, 0.008), 0.6, pan=0.15)
    spin = motor(rng, 2.1, 1.5, 24, 96)
    spin *= np.clip((2.1 - clock(2.1)) / 0.6, 0, 1) ** 2
    place(track, 0.24, spin, 0.55)
    for at, pan in ((0.95, -0.3), (1.07, 0.25), (1.16, -0.15), (1.22, 0.3)):
        place(track, at, click(rng, 4200, 0.003, 0.03), 0.22, pan)
    place(track, 1.7, click(rng, 1800, 0.006), 0.3)
    return room(rng, track, 0.07, 0.12)


def spindle(track, rng, at, length, low, high, gain):
    spin = motor(rng, length, length * 0.62, low, high)
    spin *= np.clip((length - clock(length)) / (length * 0.46), 0, 1) ** 2
    place(track, at, spin, gain)


def game_boy():
    rng = np.random.default_rng(3)
    track = np.zeros((2, frames(1.05)))
    place(track, 0.02, slide(rng, 0.19), 0.75, -0.1)
    place(track, 0.21, thud(rng, 136, 0.04), 0.85)
    place(track, 0.22, click(rng, 1440, 0.016), 0.7)
    place(track, 0.42, slide(rng, 0.045), 0.5, 0.3)
    place(track, 0.465, click(rng, 2770, 0.012), 0.78, 0.3)
    return room(rng, track, 0.075, 0.12)


def advance():
    rng = np.random.default_rng(4)
    track = np.zeros((2, frames(0.94)))
    place(track, 0.02, click(rng, 2110, 0.008), 0.4, -0.35)
    place(track, 0.045, slide(rng, 0.095), 0.8)
    place(track, 0.14, thud(rng, 209, 0.027), 0.8)
    place(track, 0.145, click(rng, 2900, 0.014), 0.96, 0.12)
    place(track, 0.28, tok(519), 0.36)
    return room(rng, track, 0.055, 0.11)


def hinged_lid():
    rng = np.random.default_rng(5)
    track = np.zeros((2, frames(1.2)))
    place(track, 0.02, click(rng, 3480, 0.006), 0.58, -0.24)
    place(track, 0.045, lowpass(slide(rng, 0.31), 2900), 0.85)
    for angle, pan in ((0.215, -0.28), (0.33, 0.28)):
        place(track, angle, click(rng, 1810, 0.014), 0.59, pan)
        place(track, angle, thud(rng, 236, 0.024), 0.56)
    place(track, 0.51, tok(856), 0.48, 0.05)
    return room(rng, track, 0.065, 0.15)


def rails():
    rng = np.random.default_rng(6)
    track = np.zeros((2, frames(0.96)))
    for at, side in ((0.02, -0.5), (0.29, 0.5)):
        place(track, at, slide(rng, 0.185), 0.7, side)
        place(track, at + 0.179, click(rng, 2030, 0.006), 0.96, side)
        place(track, at + 0.183, thud(rng, 207, 0.022), 0.72, side)
    return room(rng, track, 0.052, 0.11)


def gamecube():
    rng = np.random.default_rng(7)
    track = np.zeros((2, frames(1.62)))
    place(track, 0.02, click(rng, 1410, 0.021), 0.64)
    place(track, 0.16, thud(rng, 124, 0.055), 0.91)
    place(track, 0.18, click(rng, 2190, 0.013), 0.75, -0.2)
    spindle(track, rng, 0.25, 1.21, 33, 125, 0.49)
    place(track, 0.97, click(rng, 3240, 0.006), 0.31, 0.2)
    return room(rng, track, 0.06, 0.12)


def wii():
    rng = np.random.default_rng(8)
    track = np.zeros((2, frames(1.72)))
    place(track, 0.02, slide(rng, 0.36), 0.58)
    spindle(track, rng, 0.09, 0.38, 106, 208, 0.34)
    place(track, 0.47, thud(rng, 159, 0.032), 0.81)
    place(track, 0.48, click(rng, 1880, 0.012), 0.68)
    spindle(track, rng, 0.52, 1.08, 26, 83, 0.34)
    return room(rng, track, 0.058, 0.14)


def wii_u():
    rng = np.random.default_rng(9)
    track = np.zeros((2, frames(1.26)))
    place(track, 0.02, slide(rng, 0.24), 0.64, -0.12)
    place(track, 0.22, click(rng, 2210, 0.009), 0.67)
    place(track, 0.27, thud(rng, 125, 0.04), 0.67)
    spindle(track, rng, 0.3, 0.8, 41, 96, 0.32)
    place(track, 0.58, tok(631), 0.31, 0.15)
    return room(rng, track, 0.066, 0.13)


def tray():
    rng = np.random.default_rng(10)
    track = np.zeros((2, frames(2.04)))
    place(track, 0.02, click(rng, 1660, 0.013), 0.57)
    spindle(track, rng, 0.05, 0.64, 78, 142, 0.41)
    place(track, 0.07, slide(rng, 0.57), 0.51)
    place(track, 0.66, thud(rng, 82, 0.056), 0.9)
    place(track, 0.71, click(rng, 2090, 0.016), 0.59)
    spindle(track, rng, 0.82, 1.1, 39, 101, 0.48)
    return room(rng, track, 0.075, 0.14)


def caddy():
    rng = np.random.default_rng(11)
    track = np.zeros((2, frames(1.37)))
    place(track, 0.02, click(rng, 3690, 0.008), 0.58, -0.2)
    place(track, 0.08, slide(rng, 0.13), 0.58)
    place(track, 0.23, click(rng, 2430, 0.016), 0.47, 0.22)
    place(track, 0.23, thud(rng, 191, 0.03), 0.7)
    spindle(track, rng, 0.34, 0.9, 71, 185, 0.55)
    return room(rng, track, 0.045, 0.15)


SOUNDS = {
    "gb": game_boy, "gba": advance, "ds": nintendo_ds, "3ds": hinged_lid, "switch": rails,
    "gamecube": gamecube, "wii": wii, "wiiu": wii_u, "ps1": playstation, "ps2": tray, "psp": caddy,
}


def render(track):
    track = track - track.mean(axis=1, keepdims=True)
    fade = np.minimum(1, np.minimum(np.arange(track.shape[1]), np.arange(track.shape[1])[::-1]) / (0.003 * RATE))
    pcm = np.round(track * fade * 0.84 / np.max(np.abs(track)) * 32767).astype("<i2")
    return pcm.T


def write(path, samples):
    with wave.open(str(path), "wb") as out:
        out.setnchannels(2)
        out.setsampwidth(2)
        out.setframerate(RATE)
        out.writeframes(samples.tobytes())


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--out", type=pathlib.Path, required=True)
    parser.add_argument("--reel", action="store_true")
    args = parser.parse_args()
    out = args.out
    out.mkdir(parents=True, exist_ok=True)
    reel = []
    for name, build in SOUNDS.items():
        samples = render(build())
        write(out / f"boot-{name}.wav", samples)
        if args.reel:
            print(f"{sum(map(len, reel)) / RATE:5.2f}s {name}")
            reel.extend((samples, np.zeros((frames(0.4), 2), dtype="<i2")))
    if args.reel:
        write(out / "startup-preview.wav", np.concatenate(reel[:-1]))


if __name__ == "__main__":
    main()
