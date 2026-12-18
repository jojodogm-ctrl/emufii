"""Check binaries for literal IOSC secrets without printing their values."""

import argparse
import hashlib
from pathlib import Path
import re
import sys
from zipfile import ZipFile

REVIEWED_LIBRARY = "a1c088852f8fe1ee55cb0dcc13ccdccf4d4eafcd83f31841bc2415c48ff93ecd"
FINGERPRINTS = {
    16: {
        bytes.fromhex("de38aeab4fe0c36d828a47e6fd315100e7ce234d3b00aa25e6ad6f5ff2824af8"): "retail",
        bytes.fromhex("5d8ab8193c88627d542cb1130d729e632222011c851ae390976ad7fe237c3a6a"): "RVT",
        bytes.fromhex("b9f42ca27a1e178f0f14ebf1a05d486fa8db8d08875336c4e6e8dfae29f2901c"): "new-common",
        bytes.fromhex("02c596910cebf5af0a03fe6ab0b36c5ba2a4f2ff49abbf387998c5d31e350666"): "SD",
    },
    30: {bytes.fromhex("b384bcfe645af50df4f86f6340f484c6ade2a9256810ba2aa7a496c5a84ba0fd"): "default-private"},
}


def references(source):
    def value(pattern, size):
        groups = re.findall(pattern + r"\s*\{\{([^}]*)\}\}", source)
        if len(groups) != 1:
            raise ValueError("unexpected IOSC definitions")
        data = bytes(int(x, 16) for x in re.findall(r"0x([0-9a-fA-F]{2})\b", groups[0]))
        if len(data) != size:
            raise ValueError("unexpected IOSC field size")
        return data

    def aes(handle, console=None):
        prefix = rf"case ConsoleType::{console}:\s*m_key_entries\[" if console else ""
        return value(prefix + rf"HANDLE_{handle}\]\s*=\s*\{{TYPE_SECRET_KEY,[^{{]*", 16)

    return {
        "retail": aes("COMMON_KEY", "Retail"),
        "RVT": aes("COMMON_KEY", "RVT"),
        "new-common": aes("NEW_COMMON_KEY"),
        "SD": aes("SD_KEY"),
        "default-private": value(r"DEFAULT_PRIVATE_KEY\s*=", 30),
    }


def scan(stream, keys):
    found = set()
    overlap = max(map(len, keys.values())) - 1
    tail = b""
    while chunk := stream.read(1024 * 1024):
        block = tail + chunk
        found.update(label for label, key in keys.items() if key in block)
        tail = block[-overlap:]
    return sorted(found)


def scan_prepared(stream):
    # The source release omits the original IOSC literals. Only the exact binary scanned against them is cached.
    if hashlib.file_digest(stream, "sha256").hexdigest() == REVIEWED_LIBRARY:
        return []
    stream.seek(0)
    remaining = {size: values.copy() for size, values in FINGERPRINTS.items()}
    found = []
    tail = b""
    while remaining and (chunk := stream.read(1024 * 1024)):
        block = tail + chunk
        for size, values in list(remaining.items()):
            for start in range(max(0, len(tail) + 1 - size), len(block) + 1 - size):
                hit = values.pop(hashlib.sha256(block[start:start + size]).digest(), None)
                if hit:
                    found.append(hit)
                    if not values:
                        del remaining[size]
                        break
        tail = block[1 - max(FINGERPRINTS):]
    return sorted(found)


def check(path, keys):
    if path.suffix.lower() not in {".apk", ".aab"}:
        with path.open("rb") as stream:
            yield path.name, scan(stream, keys)
        return
    with ZipFile(path) as archive:
        libraries = [item for item in archive.infolist() if item.filename.endswith(".so")]
        if not libraries:
            raise ValueError(f"{path.name} has no native libraries")
        for item in libraries:
            with archive.open(item) as stream:
                yield f"{path.name}/{item.filename}", scan(stream, keys)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prepared", action="store_true", help="check a native library without upstream IOSC.cpp")
    parser.add_argument("inputs", nargs="+", type=Path, help="IOSC.cpp and artifacts, or one prepared library")
    args = parser.parse_args()
    if args.prepared:
        if len(args.inputs) != 1 or args.inputs[0].suffix != ".so":
            parser.error("--prepared expects a single native library")
        path = args.inputs[0]
        with path.open("rb") as stream:
            hits = scan_prepared(stream)
        print(path.name, ", ".join(hits) if hits else "no literal matches")
        return int(bool(hits))
    if len(args.inputs) < 2:
        parser.error("supply upstream IOSC.cpp and at least one artifact")
    source, *artifacts = args.inputs
    keys = references(source.read_text(encoding="utf-8"))
    failed = False
    for path in artifacts:
        for name, hits in check(path, keys):
            print(name, ", ".join(hits) if hits else "no literal matches")
            failed |= bool(hits)
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
