# Game Link on Android

Each phone runs both handhelds in one native library. Each seat drives one
handheld. Only the local seat's video and stereo sound go to Android. The
cable stays inside the emulation loop, so serial transfers never wait on
network round trips. The existing lockstep transport exchanges inputs and
checks the combined state.

Use two matching copies of a listed cartridge. The host is player one.
Pick a two-player cable mode in the game and use Multi-Pak on GBA. Each
launch starts with fresh, separate cartridge RAM. Neither personal saves
nor snapshots are exchanged or persisted. An interrupted or divergent
session ends. Cross-edition play, Single-Pak boot, infrared, wireless
adapters and transfers involving existing saves are outside this mode.
Solo play still uses the user's external emulator.

## Cores

- `game_boy.c` drives two [SameBoy 0.15.4 cores](https://github.com/libretro/SameBoy/tree/aa158a889a48b538a0302873704a34577c8eb67d/Core)
  and connects the serial bit callbacks. The cartridge header selects the
  DMG or CGB model. Both peers start with the same seed and RTC epoch.
  Emulated cycles advance the clock.
- `advance.c` uses the project's [mGBA 0.10.5 revision](https://github.com/mgba-emu/mgba/tree/26b7884bc25a5933960f3cdcd98bac1ae14d42e2)
  and its GBA SIO lockstep driver. One thread advances both cores. A peer
  may run past its frame deadline to release a pending serial wait.
  Video is copied at frame completion.
- `libretro.c` implements the subset of the API used by Emufii. Each
  frontend accepts only a pair backed by the same ROM. The bridge runs
  one neutral frame before comparing the initial state. The local view
  is excluded from the simulation options. Serialization feeds checksums
  only. The test RAM identifiers expose no persistent save slot.

When changing simulation behavior, bump the corresponding frontend version
so peers running different implementations cannot start together.

## Rebuild

Follow the [beta source kit instructions](../../../../README.md#build-the-beta-branch).
The preparation script uses the two pinned Git revisions and the official
[SameBoy release](https://github.com/LIJI32/SameBoy/releases/tag/v0.15.4).
For offline preparation, put Git checkouts containing the pinned objects in
`<cache>/sameboy` and `<cache>/mgba`, and the release archive
`sameboy_winsdl_v0.15.4.zip` in `<cache>`. Supply `--cache <cache>` to
`prepare-beta-cores.py`. The archive checksum is pinned. Only the two
replacement boot programs are used. No Nintendo BIOS is required.

To rebuild those programs yourself, set `BOOT` to the absolute path of
`<build-root>/cores/sameboy/BootROMs`. In an empty work directory with
RGBDS 0.5.2 and a host C compiler, run

```sh
cc "$BOOT/pb12.c" -o pb12
rgbgfx -h -u -o SameBoyLogo.2bpp "$BOOT/SameBoyLogo.png"
./pb12 < SameBoyLogo.2bpp > SameBoyLogo.pb12
for model in dmg cgb
do
    rgbasm -i "$BOOT/" -o "$model.o" "$BOOT/${model}_boot.asm"
    rgblink -o "$model.rom" "$model.o"
done
head -c 256 dmg.rom > dmg_boot.bin
head -c 2304 cgb.rom > cgb_boot.bin
```

The two outputs match the files in `cores/sameboy-boot-0.15.4`.
CMake checks their SHA-256 values before embedding them. Keep the source
trees, boot sources, build scripts and [component notices](../../../docs/third-party-licenses.md)
with the corresponding Android source distribution.

## Device checks

With the Android NDK, CMake, Ninja, Python 3 and ADB, run these commands
from this directory. Set `ROOT` to the prepared build root, `NDK` to
the NDK directory and `BUILD` to a new directory outside the sources.

```sh
cmake -S . -B "$BUILD" -G Ninja -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 \
  -DANDROID_STL=c++_static -DEMUFII_CORE_SRC="$ROOT/cores"
cmake --build "$BUILD"
python test/cartridges.py "$BUILD" --clang /path/to/clang
python test/verify.py "$BUILD" --device "$HOST_SERIAL" --device "$GUEST_SERIAL"
```

The runner opens, cancels and reopens the pair. The two test programs
choose roles from different buttons, keep sending sequence numbers with
opposite masks and check every received value. Each run covers 1,200
frames. The verifier checks that both processes agree on the initial and
final states and produce different audio and video.

Add `--host <host-ipv4>` for a network session on a trusted test network
where the guest can reach UDP port 27931 on the host. A single
`--device <serial> --host 127.0.0.1` runs both processes on one device.
The runner also checks periodic hashes and rejects state transfers.
The script uses temporary files under `/data/local/tmp` and removes them
after the run. It does not install an application.

For a playable example, download [Conway's Conquerors v25](https://github.com/terriblecrow/Pocket-Conquerors/releases/tag/v25)
from Terrible Crow. Both players should choose the same file and system.
Use **2 Players** and select **Link Host** on one console and **Link Join**
on the other. Press A on the host. Place four cells on each console in
turn. Round two should show the same board on both screens.
