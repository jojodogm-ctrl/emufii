# Android 3.0.0 · Build 168

The [Android project](project/app-android) and its [shared resources](project/shared)
match the contents of `android-project.tar.gz` in the
[complete source ZIP](https://github.com/jojodogm-ctrl/emufii/releases/download/v3.0.0/Emufii-3.0.0-168-sources.zip).
The top-level `app-android` directory in this repository belongs to the previous release series.

## Build from source

1. Download the [source ZIP](https://github.com/jojodogm-ctrl/emufii/releases/download/v3.0.0/Emufii-3.0.0-168-sources.zip) and check its digest against [SHA256SUMS.txt](SHA256SUMS.txt).
2. Extract the ZIP and run `python -I -B prepare.py verify` in the extracted directory.
3. Run `python -I -B prepare.py unpack <build-root>` with a new directory outside the ZIP.
4. Follow the ZIP's `README.md` and `SOURCE-INDEX.md` to build the native libraries and APK. Apply local edits from this directory to the corresponding files in `<build-root>/project` before building.

The complete ZIP includes the DS engines, other emulator cores, graphics dependencies and build recipes.
For the coordinator and relays, use the [service source archive](https://github.com/jojodogm-ctrl/emufii/releases/download/v3.0.0/emufii-services-38716014b9f912a2a0491537134811f28cd96bce.tar.gz).
See the [component inventory](project/docs/third-party-licenses.md) and [distribution notices](../docs/android-distribution-notices.md).
