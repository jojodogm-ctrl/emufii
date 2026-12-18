"""Rebuild the pinned Leap runtime from the verified Android source kit."""

import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

HERE = Path(__file__).resolve().parent
MODULE = HERE.parents[2] / "app-android/ds-hle-runtime"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path, help="unpacked gold-source directory")
    parser.add_argument("output", type=Path, help="new directory outside the source kit")
    parser.add_argument("--abi", choices=["arm64-v8a", "x86_64"], default="arm64-v8a")
    parser.add_argument("--jobs", type=int, default=4)
    args = parser.parse_args()
    source = args.source.resolve()
    output = args.output.resolve()
    if output.exists() or output.is_relative_to(source) or args.jobs < 1:
        parser.error("use a new output directory outside gold-source and a positive job count")

    pins = json.loads((MODULE / "upstream-pins.json").read_text("utf-8"))
    pin = pins["runtimeSha256" if args.abi == "arm64-v8a" else "testX86Sha256"]
    tree = output / "source"
    shutil.copytree(source, tree)
    bridge = tree / "android/app/src/main/cpp/melonjni.cpp"
    bridge.write_bytes(bridge.read_bytes().replace(b"\r\n", b"\n"))
    subprocess.run(["git", "apply", str(HERE / "microphone.patch")], cwd=tree, check=True)
    target = output / args.abi
    subprocess.run([sys.executable, "-I", "-B", "rebuild.py", "gold", str(target),
                    "--abi", args.abi, "--jobs", str(args.jobs)], cwd=tree, check=True)
    binary = target / "libmelonjni.so"
    if hashlib.sha256(binary.read_bytes()).hexdigest() != pin:
        sys.exit("Built GOLD runtime does not match upstream-pins.json")
    print(binary)


if __name__ == "__main__":
    main()
