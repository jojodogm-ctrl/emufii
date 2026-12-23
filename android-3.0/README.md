# Android 3.0.2 · Build 170

The [Android project](project/app-android) and its [shared resources](project/shared)
are in this directory.
For the exact project used to build the signed APK, download the
[complete source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.2/Emufii-3.0.2-170-sources.zip).
The top-level `app-android` directory in this repository belongs to the previous release series.

For 3.0.0, use the [build 168 sources](../releases/v3.0.0/Emufii-3.0.0-168-sources.zip) and [original checksums](SHA256SUMS.txt).

## Build from source

1. Download the [source ZIP](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.2/Emufii-3.0.2-170-sources.zip) and check its digest against [SHA256SUMS.txt](../releases/v3.0.2/SHA256SUMS.txt).
2. Extract the ZIP and run `python -I -B prepare.py verify` in the extracted directory.
3. Run `python -I -B prepare.py unpack <build-root>` with a new directory outside the ZIP.
4. Follow the ZIP's `README.md` and `SOURCE-INDEX.md` to build the native libraries and APK. Apply local edits from this directory to the corresponding files in `<build-root>/project` before building.

The kit's `prepare.py engines` step applies the Leap microphone patch and verifies the ARM64 runtime.
For a TEST emulator, run `python -I -B native/cores/gold/build.py <gold-source> <output> --abi x86_64`
from `project` with a new output directory. Set `-Pemufii.goldX86_64Dir=<output>` and `-Pemufii.test=true`.
The coordinator must support the same runtime version for Leap rooms.

The complete ZIP includes the DS engines, other emulator cores, graphics dependencies and build recipes.
For the coordinator and relays, use the [service source archive](https://coord.emufii.xyz/source).
See the [component inventory](project/docs/third-party-licenses.md) and [distribution notices](../docs/android-distribution-notices.md).

## Build the beta branch

Start with steps 1 to 3 above. From this directory in the beta checkout run
`python -I -B project/tools/prepare-beta-cores.py <build-root>` before
copying the beta project. This fetches pinned [Game Link](project/native/cores/link/README.md)
sources and boot programs, adds the mGBA serial driver and brings the
kit's Mupen64Plus patch and core manifest up to date.

Overlay the contents of this branch's `project` on `<build-root>/project`,
keeping the other extracted sources. Follow the kit's engine and Gradle
build steps. The build 170 APK and library checksums apply to the unmodified
release. The beta includes two additional libraries.

Game Link uses the existing classic tunnel for two players. New games
require a matching cartridge on both devices, including GBA Single-Pak.
Both players supply a local 16 KiB GBA BIOS for Single-Pak. In a Pokémon
trade, the host needs both editions and the guest needs their own.
See the [room types and save handling](project/native/cores/link/README.md).
Building or installing the app does not update the coordinator.

## Discord friends on Android

Signing in with Discord syncs the Emufii account. The 3.0.2 build recipe leaves
Discord friends and voice out of the APK by passing `-Pemufii.discordSdkAar=`.
For an ARM64 development build, apply the changes in this directory, including
`discord-social/src/sdk/AndroidManifest.xml`, and replace that argument with
`-Pemufii.discordSdkAar=/absolute/path/to/discord_partner_sdk.aar`.
Use the Android AAR from the [Discord Social SDK for C++](https://docs.discord.com/developers/discord-social-sdk/getting-started/using-c%2B%2B)
and a C++20 toolchain.
Keep the SDK outside the repository.

The APK should contain both `libemufiidiscord.so` and `libdiscord_partner_sdk.so`
under `lib/arm64-v8a/`. On the active device, open Friends and grant access
if prompted. Friends who already have a matched Emufii entry appear only once.
