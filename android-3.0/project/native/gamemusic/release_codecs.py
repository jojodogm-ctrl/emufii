"""Select the same pinned vgmstream sources for Android and the source archive."""
import argparse
import hashlib
from pathlib import Path
import re

UPSTREAM = "7be2fe830fa564f683802a795485a903b0d7d97e03f7f143128f51de8de73b32"
RELEASE = "31165d14e87da5316c93a4f132a22d20e63fe39fb22bc7e69156c58121801562"

OMIT = re.compile(
    r"coding/(?:compresswave|g719|g7221|mio|relic)_decoder\.c|"
    r"coding/libs/(?:compresswave_lib|g719_\w+|g7221_\w+|mio_\w+|relic_lib|relic_mixfft|"
    r"oor_helpers|vorbis_codebooks_\w+)\.[ch]|"
    r"meta/(?:bar|bnk_relic|compresswave|fda|mio|wxh_wxd)\.c|"
    r"meta/(?:(?:adx|ahx|bnsf|fsb|hca)_keys|bar_streamfile|hca_bf|hca_keys_awb|nus3bank_streamfile)\.h"
)

# Inclusive intervals in d9875b1. Both the entire input and the resulting source set are pinned.
CUTS = {
    "base/codec_info.c": [(33, 36), (47, 50), (94, 97)],
    "base/info.c": [(232, 235)],
    "coding/coding.h": [(313, 316), (331, 334), (380, 382)],
    "meta/meta.h": [(n, n) for n in (433, 716, 855, 908, 922, 924, 1012)],
    "vgmstream_init.c": [(n, n) for n in (171, 388, 418, 428, 429, 482, 564)],
    "formats.c": [(n, n) for n in (112, 211, 373, 739, 968, 987, 994, 1302, 1477, 1495, 1504, 1505, 1543)],
    "meta/aifc.c": [(228, 238, "                                goto fail;"), (418, 427)],
    "meta/adx.c": [(7, 7), (13, 17), (85, 85, "            return NULL;"),
                   (92, 92, "            return NULL;"), (259, 282), (334, 565)],
    "meta/hca.c": [(2, 2), (9, 15), (46, 46), (49, 49, "        if (!load_hca_key(&keycode, &subkey, sf)) goto fail;"),
                   (106, 145), (165, 178, "    else return false;"), (181, 181, "    return keycode != 0;\n}")],
    "meta/fsb_encrypted.c": [(3, 3), (6, 8), (11, 12), (24, 56,
        "    uint8_t key[FSB_KEY_MAX];\n    size_t key_size = read_key_file(key, sizeof(key), sf);"),
        (63, 67)],
    "meta/encrypted.c": [(9, 15), (34, 85), (201, 206)],
    "meta/nus3bank.c": [(5, 6), (186, 189), (234, 238), (256, 282)],
    "meta/sqex_streamfile.h": [(5, 47), (50, 50, "    if (encryption) return NULL;"), (54, 62)],
    "meta/sqex_scd.c": [(6, 9), (151, 205), (386, 454)],
    "meta/ogg_vorbis.c": [(9, 13), (15, 17), (19, 19), (23, 25), (27, 27), (29, 833)],
    "meta/bnsf.c": [(4, 16), (103, 141), (154, 250)],
    "meta/ahx.c": [(3, 11), (57, 71), (73, 73), (84, 160)],
}


def fingerprint(files):
    digest = hashlib.sha256()
    for name in sorted(files):
        digest.update(name.encode("ascii") + b"\0" + hashlib.sha256(files[name]).digest())
    return digest.hexdigest()


def edit(name, data):
    if name == "meta/bfwav.c":
        return data.replace(b'"bcwav,adpcm,', b'"bcwav,cwav,adpcm,')
    if name not in CUTS:
        return data
    lines = data.decode("utf-8").splitlines(keepends=True)
    for first, last, *replacement in reversed(CUTS[name]):
        lines[first - 1:last] = [line + "\n" for line in replacement]
    text = "".join(lines)
    if name == "meta/adx.c":
        text = text.replace("find_adx_key(", "read_external_key(")
    elif name == "meta/hca.c":
        text = text.replace("static void load_hca_key(hca_codec_data* hca_data, ", "static bool load_hca_key(")
    elif name == "meta/fsb_encrypted.c":
        text = re.sub(r" && test_(fsb4|fsb5|std|alt)\b", "", text)
    elif name == "meta/nus3bank.c":
        text = text.replace(" OPUS, RIFF_ENC,", " OPUS,")
    return text.encode("utf-8")


def select(files):
    current = fingerprint(files)
    if current == RELEASE:
        return files
    if current != UPSTREAM:
        raise ValueError("Unexpected vgmstream revision or source files")
    result = {name: edit(name, data) for name, data in files.items()}
    if fingerprint(result) != RELEASE:
        raise ValueError("Review modified Android music sources")
    return result


def stage(source, build):
    files = {}
    for path in source.rglob("*"):
        name = path.relative_to(source).as_posix()
        if path.suffix in (".c", ".h") and not OMIT.fullmatch(name):
            files[name] = path.read_bytes().replace(b"\r\n", b"\n")
    selected = select(files)
    target = build / ("decoders-" + RELEASE[:12])
    target.mkdir(exist_ok=True)
    if target.resolve() != target.absolute():
        raise ValueError("Linked decoder directory")
    for path in target.rglob("*"):
        if path.resolve() != path.absolute() or not (path.is_dir() or path.relative_to(target).as_posix() in selected):
            raise ValueError("Unexpected file in staged decoder directory")
    for name, data in selected.items():
        path = target / name
        path.parent.mkdir(parents=True, exist_ok=True)
        if path.exists():
            if path.read_bytes() != data:
                raise ValueError("Modified staged decoder source: " + name)
        else:
            with path.open("xb") as f:
                f.write(data)
    return target.name


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("build", type=Path)
    args = parser.parse_args()
    print(stage(args.source, args.build))
