# Android 3.0.0 · Build 168

The [Android project](project/app-android) and its [shared resources](project/shared)
are based on build 168. This branch includes changes made after the release.
For the exact project used to build the APK, download the
[complete source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.0/Emufii-3.0.0-168-sources.zip).
The top-level `app-android` directory in this repository belongs to the previous release series.

## RomM on the beta branch

Open **Settings → Library → RomM** or **Library → Add games → RomM**.
Enter the HTTPS address of your server, including its reverse proxy path if needed.
Create a [client API token](https://docs.romm.app/5.5.0/developers/api-authentication/)
in RomM with `platforms.read` and `roms.read`. Add `assets.read` and `assets.write` for saves.
Emufii encrypts the connection details using Android Keystore.

The RomM tab lists the server catalogue. Select a game to download it into a writable
library folder or download and play it immediately. Emufii imports supported single-file
games and keeps their covers on the device. Existing files and custom artwork are preserved.
Disconnecting leaves local games and saves available.

**Saved games** lets everyone upload a separate backup or export a save to a folder
of their choice. External emulators need to expose their files through the Android picker.

Spark+ members can enable **Automatic saves** for imported NES, SNES and N64 games played
solo with the built-in cores. Emufii checks the `emufii` slot on the connected RomM server
before launch and after closing the game. If both copies changed, both are kept.
Open **Saved games** to back up the local copy and choose a version to restore.
The automatic option starts off and is cleared on disconnect.

## Build from source

1. Download the [source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.0/Emufii-3.0.0-168-sources.zip) and check its digest against [SHA256SUMS.txt](SHA256SUMS.txt).
2. Extract the ZIP and run `python -I -B prepare.py verify` in the extracted directory.
3. Run `python -I -B prepare.py unpack <build-root>` with a new directory outside the ZIP.
4. Follow the ZIP's `README.md` and `SOURCE-INDEX.md` to build the native libraries and APK. Apply local edits from this directory to the corresponding files in `<build-root>/project` before building.

5. For this branch, rebuild Leap after the kit's `prepare.py engines` step and before running Gradle.
   Run the following in PowerShell from `android-3.0/project` with `$root` set to the unpacked build root outside Git.
   Use a new output directory. The script patches a copy of the kit's GOLD sources and verifies the result against the branch pins.

   ```powershell
   python -I -B native/cores/gold/build.py "$root/gold-source" "$root/build/gold-mic"
   if ($LASTEXITCODE) { throw 'Leap build failed' }
   Copy-Item "$root/build/gold-mic/arm64-v8a/libmelonjni.so" "$root/project/app-android/ds-hle-runtime/src/main/jniLibs/arm64-v8a/libmelonjni.so"
   ```

   For a TEST emulator, run the script with a separate output directory and `--abi x86_64`.
   Pass that output directory as `-Pemufii.goldX86_64Dir` with `-Pemufii.test=true`.
   The coordinator must admit the same runtime version before these clients can host Leap rooms.

The complete ZIP includes the DS engines, other emulator cores, graphics dependencies and build recipes.
For the coordinator and relays, use the [service source archive](https://coord.emufii.xyz/source).
See the [component inventory](project/docs/third-party-licenses.md) and [distribution notices](../docs/android-distribution-notices.md).
