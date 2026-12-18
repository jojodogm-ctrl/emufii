"""Collect the original Android interface sounds and wallpaper loops in an empty directory."""

import argparse
import json
import shutil
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    if any(args.out.iterdir()):
        parser.error("--out must be empty")

    here = Path(__file__).resolve().parent
    raw = here.parents[1] / "app-android/app/src/release/res/raw"
    for name in json.loads((here / "sha256.json").read_bytes())["release"]:
        shutil.copyfile(raw / name, args.out / name)


if __name__ == "__main__":
    main()
