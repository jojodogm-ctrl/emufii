"""Extend a freshly unpacked Android 3.0.2 source kit for the beta project."""

import argparse
import hashlib
import io
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile


PROJECT = Path(__file__).resolve().parents[1]
SAMEBOY = "aa158a889a48b538a0302873704a34577c8eb67d"
MGBA = "26b7884bc25a5933960f3cdcd98bac1ae14d42e2"
N64 = "native/cores/n64/patches/0001-emufii-lockstep.patch"
VIDEO = "native/cores/n64/patches/0003-drop-gliden64.patch"


def sources(cache, name, url, revision, paths, output):
    repo = cache / name
    if not (repo / ".git").is_dir():
        repo = output / (name + ".git")
        subprocess.run(["git", "init", "-q", "--bare", repo], check=True)
        subprocess.run(["git", "-C", repo, "fetch", "--depth=1", url, revision], check=True)
    data = subprocess.check_output(["git", "-C", repo, "archive", "--format=zip", revision, "--", *paths])
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        archive.extractall(output / name)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def boot_images(cache, tmp):
    name = "sameboy_winsdl_v0.15.4.zip"
    archive = cache / name
    if not archive.exists():
        archive = tmp / name
        urllib.request.urlretrieve("https://github.com/LIJI32/SameBoy/releases/download/v0.15.4/" + name, archive)
    if digest(archive.read_bytes()) != "e4b7a72c5e91e9d849ab16de89c2fa84723471076545d0dbc2c40163f8a086e5":
        raise ValueError("Unexpected SameBoy release")
    with zipfile.ZipFile(archive) as release:
        for model in ("dmg", "cgb"):
            release.extract(model + "_boot.bin", tmp / "sameboy-boot-0.15.4")


def patch(path):
    return path.read_bytes().replace(b"\r\n", b"\n")


def update(root, cache, tmp):
    cores = root / "cores"
    manifest = cores / "android-core-sources.json"
    info = json.loads(manifest.read_text(encoding="utf-8"))
    old = patch(root / "project" / N64)
    new = patch(PROJECT / N64)
    video = patch(PROJECT / VIDEO)
    if (info["format"] != 1 or info["revisions"]["mgba"] != MGBA or
            digest(old + video) != info["n64Patches"] or
            digest(old) != info["patches"][N64] or (cores / "sameboy").exists()):
        raise ValueError("Use a fresh build 170 kit before copying the beta project")
    # Only the libretro frontend changed between the two patches.
    if (digest(old) != "871fd1111adb9e75624d537914094da853b3e1f32646ff3e6a4e3e33846eff47" or
            digest(new) != "abb98b6a5fa3299c9e6e6a7acdaed369ed5e894eb4113c8d29e46f9c6bf89e26"):
        raise ValueError("Review the N64 patch set before updating this kit")

    sources(cache, "sameboy", "https://github.com/libretro/SameBoy.git", SAMEBOY,
            ["Core", "BootROMs", ":(exclude)BootROMs/prebuilt", "Makefile", "version.mk", "LICENSE", "README.md"], tmp)
    boot_images(cache, tmp)
    driver = "mgba/src/gba/sio/lockstep.c"
    sources(cache, "mgba", "https://github.com/mgba-emu/mgba.git", MGBA, ["src/gba/sio/lockstep.c"], tmp)
    frontend = Path("libretro/libretro.c")
    n64 = cores / "mupen64plus" / frontend
    (tmp / frontend.parent).mkdir()
    shutil.copyfile(n64, tmp / frontend)
    apply = ["git", "apply", "--include=libretro/libretro.c"]
    subprocess.run([*apply, "--reverse"], input=old, cwd=tmp, check=True)
    subprocess.run(apply, input=new, cwd=tmp, check=True)

    shutil.copytree(tmp / "sameboy", cores / "sameboy")
    shutil.copytree(tmp / "sameboy-boot-0.15.4", cores / "sameboy-boot-0.15.4")
    shutil.copyfile(tmp / driver, cores / driver)
    shutil.copyfile(tmp / frontend, n64)
    info["revisions"]["sameboy"] = SAMEBOY
    info["patches"][N64] = digest(new)
    info["n64Patches"] = digest(new + video)
    manifest.write_text(json.dumps(info, indent=2, sort_keys=True) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("build_root", type=Path)
    parser.add_argument("--cache", type=Path, default=Path.home() / ".cache/emufii-cores")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as work:
        update(args.build_root.resolve(), args.cache.resolve(), Path(work))
