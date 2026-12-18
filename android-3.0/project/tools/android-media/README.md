# Android interface media

The six original interface cues and the light, dark and OLED versions of
Emufii Wallpaper Loop are in `app-android/app/src/release/res/raw`.
The script copies the MP3s and 40-second MP4s without re-encoding.

The `release` and `interface` sections of [sha256.json](sha256.json) list
the expected release resources and shared WAVs. The `retired` section
lists the superseded sounds and wallpaper renders.

## Rebuild

Use an empty output folder. Copying the files and checking archives use
only the Python 3.11+ standard library. Verification with `--decode` also
uses NumPy and PyAV.

```sh
python tools/android-media/generate.py --out review/interface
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
found for them.

## Device check

Play each interface sound, export a theme and check that all twelve
sound files match the selected pack. Launch a game from the library and
the box viewer. Check for the lift and insertion cues and listen for any
console startup sound. Try each wallpaper through multiple loops.
