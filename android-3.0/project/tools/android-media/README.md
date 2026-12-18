# Android interface media

The Android Release resources in `app-android/app/src/release/res/raw` and
their generator are original Emufii work under the project's AGPL-3.0
licence. The six short sounds use damped oscillators and seeded noise.
The three wallpaper loops use drawn shapes and periodic motion on a plain
board. The generator reads no samples, videos, fonts or artwork.

The same nine resource names existed in earlier private builds. A licence
for public redistribution of those files has not been established. Keep
the old bytes, including any associated provenance, in the private tree.
Exclude the nine `src/main/res/raw` files listed in the `retired` section
of [sha256.json](sha256.json) from public source archives. Include the
Release overlays, this directory and the other media sources below. A
normal private Debug or Preview build still resolves the earlier files.

## Rebuild

Use an empty output folder. Generation uses Python 3.13.14, NumPy 2.4.4
and Pillow 12.1.1. Verification with `--decode` additionally uses PyAV
17.1.0. The archive checks use only the Python 3.11+ standard library.

The reference encoder was FFmpeg 9.0.2, Windows x86-64 essentials build
from imageio-ffmpeg 0.8.2, SHA-256
`3256173f3f8bffd7df12227c68adf68025edb1832273a9530688a7bb1ed8edec`.
Pass its executable with `--ffmpeg` or put it on the path. Only the MP3
and H.264 outputs ship. The external encoder requires libmp3lame and libx264.
Other encoders or builds can change the bytes. Do not refresh pins to
accept unexplained differences.

```sh
python tools/android-media/generate.py --out review/interface --ffmpeg ffmpeg
python tools/android-media/verify.py --raw review/interface --decode
python tools/android-media/verify.py --apk Emufii.apk --sources android.tar.gz
```

The last command checks the project sources in the standalone Android
tarball (or an unpackaged project ZIP) and the APK after resource name
obfuscation. It rejects the superseded files by content, including renamed
copies. If the complete source offer is an outer ZIP containing several
source kits, pass the Android project tarball inside it.

## Retained Android interface sounds

The six files below remain in `app-android/app/src/main/res/raw`. Their
16-bit mono PCM samples at 44,100 Hz match the project revisions recorded
below. The `interface` section of [sha256.json](sha256.json) identifies the
exact WAVs. The archive check verifies all six files, this record and the
available generators.

| File | Samples | Project revision | Source |
| --- | ---: | --- | --- |
| `sfx_card_touch.wav` | 7,056 | 30 Oct 2026 · `f2ac3fea` | Card contact synthesis |
| `sfx_card_seat.wav` | 8,820 | 30 Oct 2026 · `f2ac3fea` | Spring latch synthesis |
| `sfx_disc_draw.wav` | 59,094 | 30 Oct 2026 · `f2ac3fea` | Disc motor synthesis |
| `sfx_notch_open.wav` | 11,466 | 1 Nov 2026 · `63845d06` | Original Android panel opening cue |
| `sfx_notch_close.wav` | 8,820 | 1 Nov 2026 · `63845d06` | Original Android panel closing cue |
| `sfx_notify.wav` | 39,690 | 11 Nov 2026 · `60822ef0` | New two-note alert replacing the earlier MP3 |

The three insertion effects reproduce byte for byte with
[make-insert-sounds.mjs](../../shared/physical-media/tools/make-insert-sounds.mjs)
and Node.js 22.17.0. In an empty scratch tree copy that script at its
original relative path. Create `app-android/app/src/main/res/raw` and
`app-desktop/src/renderer/assets/sounds` before running the script. It
writes to both folders.

The notification and panel cues entered the project as WAV files. Those
WAVs are the available source material. No separate synthesis script was
found for them. The earlier alert MP3 and the click and hover recordings
supplied in August 2026 remain outside the public source selection.

## Startup effects

The eleven startup effects come from [generate.py](../startup-sounds/generate.py).
They use NumPy 2.4.4 and SciPy 1.18.0.

## Device check

The optional test below uses the maintainers' private instrumentation
project. The public source archive contains the Release app and the offline
checks above. To check a local build on a device, play the interface cues,
export a theme and try each wallpaper through multiple loops.

In the private project, run `eu.emufii.app.theme.AndroidMediaDeviceTest` on an isolated Android
test fixture with the Release raw resources. Supply `-e releaseMedia true`
on a private test build to require the nine Release hashes. The tests
load and silently start all twelve samples, verify the sound paths and
bytes in an exported theme, and seek each Android wallpaper. Inspect
looping and theme selection in the launcher on a device as well.
