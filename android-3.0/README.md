# Android 3.0.1 · Build 169

The [Android project](project/app-android) and its [shared resources](project/shared)
are in this directory.
For the exact project used to build the signed APK, download the
[complete source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.1/Emufii-3.0.1-169-sources.zip).
The top-level `app-android` directory in this repository belongs to the previous release series.

For 3.0.0, use the [build 168 sources](../releases/v3.0.0/Emufii-3.0.0-168-sources.zip) and [original checksums](SHA256SUMS.txt).

## Build from source

1. Download the [source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.1/Emufii-3.0.1-169-sources.zip) and check its digest against [SHA256SUMS.txt](../releases/v3.0.1/SHA256SUMS.txt).
2. Extract the ZIP and run `python -I -B prepare.py verify` in the extracted directory.
3. Run `python -I -B prepare.py unpack <build-root>` with a new directory outside the ZIP.
4. Follow the ZIP's `README.md` and `SOURCE-INDEX.md` to build the native libraries and APK. Apply local edits from this directory to the corresponding files in `<build-root>/project` before building.

The complete ZIP includes the DS engines, other emulator cores, graphics dependencies and build recipes.
For the coordinator and relays, use the [service source archive](https://coord.emufii.xyz/source).
See the [component inventory](project/docs/third-party-licenses.md) and [distribution notices](../docs/android-distribution-notices.md).
