# Game Link on Android

## New games

Each phone runs both handhelds and the cable or wireless adapters in one
native library. Each seat controls one handheld and receives only its own
video and stereo sound. The classic lockstep transport exchanges inputs
and compares the combined state. Serial transfers stay on the device.
Both players need the same cartridge revision. Each launch starts with
fresh, separate RAM. These rooms never load, exchange or persist personal
saves or snapshots. A disconnect or divergent state ends the session.

In Multi-Pak, both virtual GBAs boot from a cartridge. In Single-Pak, each
device boots the first GBA from its local game and the second from its
own 16 KiB GBA BIOS with an empty slot. The host chooses Single-Pak in
the game. The second player sees the GBA logo until the local multiboot
transfer starts. Neither the ROM nor the BIOS crosses the network.

## Pokémon trades

A trade uses a separate two-player connection inside the room tunnel on
TCP port 7312. Both players choose a battery save. The host needs both
editions locally, in seat order. The guest verifies their own cartridge,
then explicitly agrees to send a full copy of their save to the host.
Only the host runs both handhelds. The guest sends inputs and receives
their own video and sound. No cartridge data is sent.

The room accepts listed editions of the same generation and language.
Both players must confirm after the games save. The host checks both
trainer identities and the exchange of party members. The guest checks
the returned save before acknowledging it. Each player exports a new file
after confirmation. The original files stay untouched. Keep backups and
verify both exports before resuming solo play in an external emulator.

## Cores

- `game_boy.c` drives two [SameBoy 0.15.4 cores](https://github.com/libretro/SameBoy/tree/aa158a889a48b538a0302873704a34577c8eb67d/Core)
  and connects the serial bit callbacks. The cartridge header selects the
  DMG or CGB model. Both peers start with the same seed and RTC epoch.
  Emulated cycles advance the clock.
- `advance.c` uses the project's [mGBA 0.10.5 revision](https://github.com/mgba-emu/mgba/tree/26b7884bc25a5933960f3cdcd98bac1ae14d42e2)
  and its GBA SIO lockstep driver. One thread advances both cores. A peer
  may run past its frame deadline to release a pending serial wait.
  Video is copied at frame completion. Single-Pak starts a second GBA
  without a cartridge. A scanline timer limits the gap between consoles
  when their serial ports switch modes during multiboot.
- `wireless.c` adapts [mGBAX's wireless driver](https://github.com/GamesExObscura/mGBAX/blob/9647971da375f1dd88b7bf9095f663b7187c9687/src/gba/sio/rfu.c)
  to mGBA 0.10.5. Both adapters share an in-memory room. Their serial
  events run on the GBA clock. No physical adapter or Bluetooth is used.
- `libretro.c` accepts the ordered inputs below via `retro_load_game_special`.
  The local view is excluded from the simulation options. Serialization
  feeds checksums only. `0x100` and `0x101` expose separate battery images.
  There is no generic shared save slot.

| ID | Mode | Inputs in order |
| --- | --- | --- |
| `0x101` | GB/GBC cable | ROM 1, ROM 2, optional pair of RAM images |
| `0x201` | GBA cable | ROM 1, ROM 2, optional pair of RAM images |
| `0x202` | GBA wireless | ROM 1, ROM 2, optional pair of RAM images |
| `0x203` | GBA Single-Pak | ROM 1, empty slot, local BIOS |

The GB and GBC RAM images must match their respective cartridges.
The GBA frontend uses a 128 KiB flash buffer for each player. No ROM,
commercial firmware, or personal save is part of this source distribution.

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
replacement boot programs are used. GB and GBC need no separate firmware.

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

To check Single-Pak boot as well, place your own 16 KiB GBA BIOS in
`$BUILD/gba_bios.bin` and add `--single`. This copies the file to the
temporary test directory on each named device. The test rejects a missing
or invalid BIOS, checks that only the first slot has cartridge memory,
and compares both peers while the second GBA waits for a download.
It does not exercise a game's multiboot program.

For a playable example, download [Conway's Conquerors v25](https://github.com/terriblecrow/Pocket-Conquerors/releases/tag/v25)
from Terrible Crow. Both players should choose the same file and system.
Use **2 Players** and select **Link Host** on one console and **Link Join**
on the other. Press A on the host. Place four cells on each console in
turn. Round two should show the same board on both screens.

## Replaying a two-player session

The standalone build also produces `replay-gb` and `replay-gba`.
Supply your own files. Run both seats with the same ordered inputs
and compare the state and RAM checksums at every checkpoint.

```sh
export LD_LIBRARY_PATH=.
for seat in 1 2
do
    ./replay-gb cable "$seat" one.gb two.gb one.sav two.sav inputs.txt
    ./replay-gba radio "$seat" one.gba two.gba - - radio.txt
    ./replay-gba single "$seat" one.gba - gba_bios.bin - single.txt
done
```

Each line contains a frame count and two decimal libretro joypad masks.
For example, `6 256 0` holds A on the first console for six frames.
Use `0 0 0` for a checkpoint. Use `0 1 0` after saving in the game to
print a checkpoint, close both consoles and restart with the resulting
battery images. The runner never writes the supplied files. A matching
state alone does not establish a successful trade. Check the original
trainer and species in both parties after reloading.
