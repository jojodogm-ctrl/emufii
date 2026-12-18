"""Build original Android interface sounds and wallpaper loops in an empty directory."""

import argparse
import math
import subprocess
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter


RATE = 48000
SIZE = (1920, 1080)
FPS = 60
FRAMES = 40 * FPS


def cue(name, seconds):
    t = np.arange(round(seconds * RATE)) / RATE
    random = np.random.default_rng(2653)

    def strike(hz, decay, sweep, delay=0, attack=0.0016):
        x = (t - delay).clip(min=0)
        amplitude = (1 - np.exp(-x / attack)) * np.exp(-x / decay)
        phase = math.tau * (hz * x + sweep * 0.015 * (1 - np.exp(-x / 0.015)))
        return amplitude * (np.sin(phase) + 0.14 * np.sin(2.01 * phase))

    def snap(delay=0):
        x = (t - delay).clip(min=0)
        grain = np.convolve(random.uniform(-1, 1, len(t)), [0.25, 0.5, 0.25], "same")
        return grain * np.exp(-x / 0.0026) * (1 - np.exp(-x / 0.00015))

    if name == "hover":
        sound = strike(1070, 0.0036, -175, attack=0.00055) + 0.48 * snap()
    elif name == "click":
        sound = strike(690, 0.013, 183, attack=0.00038) + 0.76 * snap()
        sound += 0.34 * strike(1345, 0.005, 96, 0.005) + 0.57 * snap(0.005)
    elif name == "confirm":
        sound = strike(674, 0.064, 47) + 0.71 * strike(1010, 0.077, 35, 0.049) + 0.19 * snap()
    elif name == "pop":
        sound = strike(775, 0.03, -470) + 0.23 * strike(375, 0.043, -114) + 0.08 * snap()
    elif name == "toggle":
        sound = strike(680, 0.019, 95) + 0.72 * strike(540, 0.031, 178, 0.02)
        sound += 0.59 * snap() + 0.38 * snap(0.02)
    elif name == "tick":
        sound = strike(1234, 0.009, 540, attack=0.0004) + 0.24 * strike(602, 0.014, 140) + 0.9 * snap()
    else:
        raise ValueError(name)
    sound *= np.clip((seconds - t) / 0.018, 0, 1)
    peak = {"hover": 5500, "click": 9950, "toggle": 14800}.get(name, 22000)
    return (peak * sound / max(abs(sound))).round().astype("<i2").tobytes()


def sounds(encoder, out):
    for name, duration in (("hover", 0.064), ("click", 5120 / RATE), ("confirm", 0.45),
                           ("pop", 0.27), ("toggle", 0.24), ("tick", 0.20)):
        subprocess.run(
            [*encoder, "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "pipe:0",
             "-c:a", "libmp3lame", "-b:a", "128k", "-threads", "1", str(out / f"sfx_{name}.mp3")],
            input=cue(name, duration), check=True,
        )


def board(theme):
    if theme == "oled":
        return Image.new("RGB", SIZE)
    dark = theme == "dark"
    y, x = np.indices(SIZE[::-1], dtype=np.float32)
    base = np.array([21, 19, 40] if dark else [247, 244, 241])
    shade = (0.34 * x / SIZE[0] + y / SIZE[1]) * (9 if dark else 12)
    rgb = base - shade[..., None]
    for cx, cy, hue in ((360, 140, [23, 0, 9] if dark else [0, -10, -5]),
                        (1440, 930, [0, 13, 14] if dark else [-13, 1, 0])):
        radius = ((x - cx) ** 2 + (y - cy) ** 2) / 225000
        rgb += np.exp(-radius)[..., None] * hue
    return Image.fromarray(rgb.round().astype(np.uint8))


def token(shape, size, color, theme):
    scale = 2
    side = math.ceil(size * 1.65) * scale
    unit = size * scale / 100
    face = Image.new("L", (side, side))
    mark = Image.new("L", face.size)

    def panel(x, y, w, h, r, value=255, layer=face):
        left, top = side / 2 + (x - w / 2) * unit, side / 2 + (y - h / 2) * unit
        ImageDraw.Draw(layer).rounded_rectangle(
            (left, top, left + w * unit, top + h * unit), radius=r * unit, fill=value,
        )

    if shape == "pad":
        panel(0, 0, 100, 34, 7)
        panel(0, 0, 34, 100, 7)
        for i in (-36, 36):
            panel(i, 0, 4, 12, 2, layer=mark)
            panel(0, i, 12, 4, 2, layer=mark)
        panel(0, 0, 22, 22, 11, layer=mark)
    elif shape == "button":
        panel(0, 0, 100, 100, 50)
        panel(0, 0, 70, 70, 35, layer=mark)
        panel(0, 0, 61, 61, 30.5, 0, mark)
    elif shape == "pair":
        panel(0, 0, 100, 42, 21)
        for i in (-23, 23):
            panel(i, 0, 17, 17, 8.5, layer=mark)
    elif shape == "tile":
        panel(0, 0, 84, 98, 15)
        panel(0, -10, 64, 50, 7, layer=mark)
        for i in (-16, -8, 0, 8, 16):
            panel(i, 32, 4, 9, 2, layer=mark)
    elif shape == "ring":
        panel(0, 0, 100, 100, 50)
        panel(0, 0, 62, 62, 31, 0)
    else:
        raise ValueError(shape)

    x, y = np.indices(face.size, dtype=np.float32)[::-1] / side
    glaze = np.clip(0.22 - 0.08 * x - 0.18 * y, 0, 1)
    rgb = np.array(color) * (1 - glaze[..., None]) + 255 * glaze[..., None]
    depth = np.asarray(face, dtype=np.float32) - 0.55 * np.array(mark)
    bevel = Image.fromarray(depth.astype(np.uint8)).filter(ImageFilter.GaussianBlur(2.0))
    dy, dx = np.gradient(np.asarray(bevel, dtype=np.float32))
    rgb *= (1 - np.array(mark)[..., None] / 830)
    rgb += (0.42 * dx + 1.48 * dy)[..., None]
    opacity = {"light": 1.0, "dark": 0.84, "oled": 0.69}[theme]
    surface = Image.fromarray(np.uint8(np.clip(rgb * opacity, 0, 255)))
    surface.putalpha(face)
    token = Image.new("RGBA", face.size)
    if theme != "oled":
        drop = face.filter(ImageFilter.GaussianBlur(5 * unit)).point(lambda v: v * 0.20)
        token.paste((17, 10, 36, 190), (0, round(10 * unit), side, side + round(10 * unit)), drop)
    skirt = Image.new("RGBA", face.size, tuple(round(v * 0.67 * opacity) for v in color))
    skirt.putalpha(face)
    for offset in range(1, round(5 * unit) + 1):
        token.alpha_composite(skirt, (0, offset))
    token.alpha_composite(surface)
    return token.resize((side // scale, side // scale), Image.Resampling.LANCZOS)


def scene(theme):
    coral, rose, plum = (245, 89, 84), (239, 125, 172), (139, 124, 219)
    mint, honey, pearl = (77, 188, 171), (244, 178, 93), (239, 227, 208)
    parts = [
        ("pad", 269, plum, 333, 189, -22),
        ("ring", 53, rose, 742, 78, 0),
        ("pair", 124, pearl, 1095, 167, 22),
        ("button", 201, coral, 1606, 105, -24),
        ("pair", 156, mint, 1870, 491, -43),
        ("ring", 43, honey, 1689, 670, 0),
        ("tile", 213, mint, 1484, 921, 13),
        ("pair", 79, pearl, 1228, 656, -30),
        ("pad", 96, mint, 927, 970, 31),
        ("button", 147, honey, 565, 828, 20),
        ("pair", 164, plum, 114, 807, -28),
        ("ring", 66, coral, 75, 468, 0),
        ("tile", 87, pearl, 668, 428, 15),
        ("ring", 101, rose, 1330, 367, 0),
    ]
    base = board(theme)
    pieces = [(token(shape, size, color, theme), x, y, angle) for shape, size, color, x, y, angle in parts]

    def frame(index):
        image = base.copy()
        phase = math.tau * (index % FRAMES) / FRAMES
        for i, (sprite, x, y, angle) in enumerate(pieces):
            spin = phase * (1 + i % 2) + 2.4 * i
            yaw = math.radians(angle + 11 * math.sin(spin))
            c, s = math.cos(yaw), math.sin(yaw)
            cx, cy = x + 24 * math.sin(spin), y + 34 * math.cos(spin + 0.35)
            left = round(cx - sprite.width / 2)
            top = round(cy - sprite.height / 2)
            dx, dy = left - cx, top - cy
            transform = (c, s, sprite.width / 2 + c * dx + s * dy,
                         -s, c, sprite.height / 2 + c * dy - s * dx)
            chip = sprite.transform(sprite.size, Image.Transform.AFFINE, transform, Image.Resampling.BILINEAR)
            image.paste(chip, (left, top), chip)
        return image

    return frame


def wallpaper(encoder, out, theme):
    frame = scene(theme)
    suffix = "" if theme == "light" else "_" + theme
    path = out / f"emufii_wallpaper_loop{suffix}.mp4"
    args = [
        *encoder, "-f", "rawvideo", "-pix_fmt", "rgb24", "-video_size", f"{SIZE[0]}x{SIZE[1]}",
        "-framerate", str(FPS), "-i", "pipe:0", "-an", "-filter_threads", "1",
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-profile:v", "main",
        "-level:v", "4.2", "-threads", "1", "-pix_fmt", "yuv420p", "-g", str(FPS * 4),
        "-movflags", "+faststart", str(path),
    ]
    with subprocess.Popen(args, stdin=subprocess.PIPE) as ffmpeg:
        with ffmpeg.stdin:
            for i in range(FRAMES):
                ffmpeg.stdin.write(frame(i).tobytes())
    if ffmpeg.returncode:
        raise subprocess.CalledProcessError(ffmpeg.returncode, args)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    if any(args.out.iterdir()):
        parser.error("--out must be empty")
    encoder = [args.ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-n"]
    sounds(encoder, args.out)
    for theme in ("light", "dark", "oled"):
        print(f"Encoding {theme} wallpaper", flush=True)
        wallpaper(encoder, args.out, theme)


if __name__ == "__main__":
    main()
