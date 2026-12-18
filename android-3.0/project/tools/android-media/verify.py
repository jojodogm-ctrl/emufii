"""Verify Android Release media before and after resource shrinking."""

import argparse
import hashlib
import json
import tarfile
import zipfile
from pathlib import Path


HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
APP = "app-android/app/src"
MAIN = APP + "/main/res/raw"
RELEASE = APP + "/release/res/raw"
PIN = json.loads((HERE / "sha256.json").read_bytes())


def require(condition, reason):
    if not condition:
        raise ValueError(reason)


def digest(path):
    with path.open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def verify_raw(raw):
    for name, expected in PIN["release"].items():
        require(digest(raw / name) == expected, f"{name} differs from the release media")


def members(path):
    if path.name.endswith(".tar.gz"):
        with tarfile.open(path, "r|gz") as archive:
            for entry in archive:
                if entry.isfile():
                    with archive.extractfile(entry) as file:
                        yield entry.name, file, False
    else:
        with zipfile.ZipFile(path) as archive:
            for entry in archive.infolist():
                if not entry.is_dir():
                    with archive.open(entry) as file:
                        yield entry.filename, file, entry.compress_type == zipfile.ZIP_STORED


def verify_archive(path, sources=False):
    expected = {}
    for group, source in (("release", RELEASE), ("interface", MAIN)):
        for name, checksum in PIN[group].items():
            expected[checksum] = (name, f"{source}/{name}")
    scripts = {
        "tools/android-media/README.md", "tools/android-media/generate.py", "tools/android-media/verify.py",
        "tools/android-media/sha256.json",
        "shared/physical-media/tools/make-insert-sounds.mjs",
    } if sources else set()
    excluded = set(PIN["retired"].values())
    for member, file, stored in members(path):
        require("/physical-media/audio/boot-" not in "/" + member and
                "/physical-media/assets/audio/boot-" not in "/" + member, f"Unexpected console sound in {member}")
        script = next((p for p in scripts if ("/" + member).endswith("/" + p)), None)
        if script:
            content = (ROOT / script).read_bytes().replace(b"\r\n", b"\n")
            require(file.read(1024 * 1024).replace(b"\r\n", b"\n") == content, f"Changed {script}")
            scripts.remove(script)
            continue
        checksum = hashlib.file_digest(file, "sha256").hexdigest()
        require(checksum not in excluded, f"Superseded media in {member}")
        if checksum not in expected:
            continue
        name, source = expected[checksum]
        if sources:
            matches = ("/" + member).endswith("/" + source)
        else:
            matches = member.startswith("res/") and member.endswith(Path(name).suffix)
            require(stored, f"Compressed Android raw resource {name}")
        if matches:
            del expected[checksum]
    require(not scripts, "Missing media sources: " + ", ".join(sorted(scripts)))
    require(not expected, "Missing or misplaced media: " + ", ".join(sorted(v[0] for v in expected.values())))


def verify_decoding(raw):
    import av
    import numpy as np

    samples = {
        "click": (48000, 2, 5120), "hover": (48000, 2, 3072),
        "confirm": (44100, 1, 19845), "pop": (44100, 1, 11907),
        "toggle": (44100, 1, 10584), "tick": (44100, 1, 8820),
    }
    for slot, (rate, channels, length) in samples.items():
        with av.open(str(raw / f"sfx_{slot}.mp3")) as mp3:
            track, = mp3.streams
            track.thread_count = 1
            require(track.type == "audio" and track.codec_context.sample_rate == rate, slot)
            wave = np.concatenate([f.to_ndarray() for f in mp3.decode(audio=0)], axis=1)
            require(wave.shape == (channels, length), f"{slot} sample count")
            peak, rms = np.max(abs(wave)), np.mean(wave**2)**0.5
            if slot == "hover":
                require(0.13 < peak < 0.19 and 0.016 < rms < 0.026, slot)
            elif slot == "click":
                require(0.24 < peak < 0.32 and 0.035 < rms < 0.049, slot)
            else:
                require(0.35 < peak < 0.9 and 0.04 < rms < 0.19, slot)
            onset = int(rate * 0.06) if slot in ("click", "hover") else 240
            require(np.max(abs(wave[:, :onset])) > 0.1 and np.max(abs(wave[:, -96:])) < 0.01, slot)

    for suffix in ("", "_dark", "_oled"):
        path = raw / f"emufii_wallpaper_loop{suffix}.mp4"
        with av.open(str(path)) as video:
            track, = video.streams
            track.thread_count = 2
            require(track.codec_context.name == "h264" and track.average_rate == 60, path.name)
            first = None
            count = 0
            for frame in video.decode(video=0):
                require((frame.width, frame.height, frame.format.name) == (1920, 1080, "yuv420p"), path.name)
                require(frame.pts * frame.time_base * 60 == count, f"Frame timing in {path.name}")
                if count in (0, 600, 1200, 1800, 2399):
                    plane = frame.to_ndarray(format="rgb24")[::4, ::4].astype(np.int16)
                    if first is None:
                        first = plane
                    elif count == 2399:
                        require(np.mean(abs(plane - first)) < 1, f"Visible loop seam in {path.name}")
                    else:
                        require(np.mean(abs(plane - first)) > 1, f"Stationary scene in {path.name}")
                    if suffix == "_oled":
                        require(np.mean(plane.max(axis=2) == 0) > 0.8, "OLED black level")
                count += 1
            require(count == 2400, f"{count} frames in {path.name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--raw", type=Path, default=ROOT / RELEASE)
    parser.add_argument("--decode", action="store_true")
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--sources", type=Path)
    args = parser.parse_args()
    verify_raw(args.raw)
    if args.decode:
        verify_decoding(args.raw)
    if args.apk:
        verify_archive(args.apk)
    if args.sources:
        verify_archive(args.sources, sources=True)
    print("Android Release media verified")


if __name__ == "__main__":
    main()
