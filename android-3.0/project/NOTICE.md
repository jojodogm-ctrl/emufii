# NOTICE: Emufii

> Emufii was called EOEA until 2026-08-01. The old name survives in the git
> history, in the unit and path names already deployed on the server, and in the
> name of the signing keystore, all kept on purpose.

Copyright 2026 Emufii contributors

The [third-party inventory](docs/third-party-licenses.md) identifies the
software, media and data in the Android distribution. See also the
[Android notices](app-android/NOTICE.md).

This product is distributed under the GNU Affero General Public License v3
since 2026-08-09. The full text is in `LICENSE`, at the root of the repository.

Versions up to and including 1.10.8 were released under Apache-2.0, and that
concession holds for those binaries; everything from 1.10.9 onwards is
AGPL-3.0.

## Network services

The [AGPLv3](LICENSE) covers the project code. Section 13 requires an operator
of a modified covered program supporting remote interaction to offer the
corresponding source prominently to those users over a network at no charge.
Keep the source for each deployed version available with the instructions
needed to run it. The coordinator can serve a reviewed service source package
at `/source`. Check the link and its contents from a user's perspective before
offering the service.

Service access is administered separately. Run your own infrastructure with
fresh credentials. Keep deployment keys and player data private. The code
licence does not grant rights to the Emufii name or logo.

## Third-party contributions

### N64 Vulkan driver on Adreno 740

The Android 3.0 release uses Mesa Turnip built from upstream commit
`e9a83d530cce` for ARM64 with the KGSL backend. See `build_turnip.py` in the
Android dependencies source kit for the archive pin and build recipe.
The build checks the driver checksum before packaging. Mesa license texts
and component notices are included in the APK under `assets/licenses/`.

The rootless loader is libadrenotools at
`8fae8ce254dfc1344527e05301e43f37dea2df80`, with liblinkernsbypass at
`aa3975893d83ef1bc84c321ec60c65fbf1287887`, both under BSD-2-Clause.
Their notices are included in `assets/licenses/N64-Vulkan.txt`. No Android system
driver is installed or replaced.

### WireGuard: the sessions' network layer

- Source: https://github.com/WireGuard/wireguard-android
- Artifact: `com.wireguard.android:tunnel`

The Android tunnel library uses Apache-2.0. Its userspace backend
(`GoBackend`) runs through Android's `VpnService`. The library bundles
`libwg-go.so` with an Apache-2.0 bridge, MIT and BSD-3-Clause components,
and two standalone GPL-2.0 tools, `libwg.so` and `libwg-quick.so`. The
former includes a reduced libmnl under LGPL-2.1-or-later. See
[`WireGuard-NOTICES.txt`](app-android/app/src/main/assets/licenses/WireGuard-NOTICES.txt) and the
[Android credits](app-android/app/src/main/assets/licenses/Android-JVM-NOTICES.txt).

### Android libraries

AndroidX and Jetpack Compose, Coil, Haze (`dev.chrisbanes.haze`), OkHttp 4.12.0
and the Kotlin standard library use Apache License 2.0. OkHttp's Public Suffix
List uses MPL-2.0. Its source is in `licenses/okhttp-4.12.0/public_suffix_list.dat`.

### CHD image decompression

- Aircompressor (`io.airlift:aircompressor`), Apache License 2.0, a pure
  Java Zstandard decoder used to read the single boot ELF of PS2 CHDs.
- XZ for Java 1.10 (`org.tukaani:xz`), 0BSD, the CHDs' LZMA decoder.

The PS2 reader decompresses the parts of the player's disc image needed
to identify the game from `SYSTEM.CNF` and the boot executable.

### Coordinator

Express and qrcode are MIT-licensed. The coordinator lockfile records their
transitive packages. The relay and sync relay use Node's standard library.

### Figtree

`app-android/app/src/main/res/font/figtree.ttf` and
`app-desktop/src/renderer/assets/fonts/figtree.ttf`, Figtree by Erik Kennedy
(`github.com/erikdkennedy/figtree`), under the SIL Open Font License 1.1. Taken
from the Google Fonts repository (`ofl/figtree`), the variable file: one 62 KB
font holds every weight the apps use.

It replaced Rounded M+ 1c on 2026-10-28, which the user found read as generic;
Rounded M+ had itself replaced Poppins on 2026-08-22. Earlier versions shipped
those two, both under the OFL as well.

The SIL OFL demands more than attribution: its text must accompany the font
software, in every copy and therefore inside each app. So it sits in three
places, `licenses/FIGTREE-OFL.txt` for whoever reads the repository,
`app-android/app/src/main/assets/FIGTREE-OFL.txt` inside the APK, and
`app-desktop/src/renderer/assets/fonts/FIGTREE-OFL.txt` inside the desktop app.
Those files accompany the font in both clients.

## Physical game launch animation

The Windows app uses `libatrac` 0.1.1 to decode PSP menu sounds in Rust.
It is distributed under the MIT license; its copyright notice and license
are included in `licenses/LIBATRAC-MIT.txt` and in the Windows package.

Both clients bundle Three.js, Copyright the Three.js authors, under the MIT
license. The build includes its full license at `physical-media/THREE-LICENSE.txt`.

The manual viewer uses PDF.js 6.4.299 under Apache-2.0. Its bundled notices
are in `physical-media/PDFJS-LICENSE.txt`, `physical-media/PDFJS-NOTICES.txt`,
`cmaps`, `standard_fonts` and `wasm`. The four Liberation Sans fonts come from
the upstream 2.1.5 release under SIL OFL 1.1. The Switch case and card are
original Emufii geometry generated by `shared/physical-media/tools/build-switch.mjs`.

The CD jewel-case and removable optical-disc meshes derive from Grab3D's
Cozy Electronics Kit, released under CC0 1.0 Universal. Source, license,
conversion script and model provenance are in `shared/physical-media/assets/`.
The runtime bundle includes `physical-media/LICENSES.txt`. The Nintendo DS
cartridge derives from satchii_'s model under CC BY 4.0. The European DS case
reconstruction and its geometry source are CC BY-SA 4.0, with attribution to
Multicherry's reference photographs. The PS2 PAL and perforated OEM 3DS cases
and the 3DS card are independently reconstructed geometry; provenance and
accuracy limits accompany each asset. Nintendo identification marks retain
their respective trademark ownership. Game artwork is resolved from the
player's existing sources and cache; no game covers are bundled in the renderer.

Emufii synthesizes eleven startup sounds from mechanical cues such as card
insertion, latch clicks and disc spin-up. The sounds and their generator in
`tools/startup-sounds/` share the project's AGPL-3.0 license. The clients'
`physical-media/LICENSES.txt` includes the audio notice.

## Emulator components

Emufii includes native emulator components, including Dolphin under
GPL-2.0-or-later. The pinned source, adaptations and build instructions are
recorded in `native/cores/dolphin/`. External emulators are also supported and
remain separate applications. Bundled components retain their own notices and
corresponding-source obligations.

Every native library of the Android package is listed with its licence, source
revision and notice file in `docs/third-party-licenses.md`. The notices ship
in the APK under `assets/licenses/` and are shown in the credits, with a
written offer of the corresponding source (`SOURCE-OFFER.txt`).

### WiiDS companion

Companion telemetry and local artwork generation are adapted from
Maddex712/WiiDS, commit `c13ad40e4d93d54ec49514223f9fd6347a20df99`, under GPL-3.0.
Credits include Maddex712 and WiiDS contributors, dorPXP (DriftDroid), patchzyy
(WiiCompiled), WitherBlitz (NSMB Wii), LagoLunatic (gclib), Jasper St. Pierre and
noclip.website contributors, and Pillow contributors. Full upstream notices and
the source inventory are retained in `native/companions/wiids/`; licence texts
also ship in the APK under `assets/licenses/`.

The companion keeps Emufii's Dolphin runtime and multiplayer protocol. It reads
snapshots without changing emulated memory. Companion artwork is generated
locally from the player's disc; Nintendo artwork, music, fonts, mod payloads and
translated game functions are not added to the distribution by this integration.

The adapted WiiDS companions also include Sunshine's collision-map framing,
Brawl's battle/results presentation, and Galaxy's original planet presentation
and resource baker. Sunshine layout references credit doldecomp/sms (CC0-1.0);
Galaxy layout references credit SMGCommunity/Petari. Their notices, original
source pins and adaptation hashes are recorded in `native/companions/wiids/`;
complete notices are accessible from the companion credits in the application.
All companion functions remain available independently of Spark+ cosmetics.

## Android displays

Leap adapts the display selector and listener pattern from
[melonDS Android](https://github.com/rafaelvcaetano/melonDS-android) by
rafaelvcaetano and contributors. In November 2026 Emufii contributors
changed physical panel detection and reattachment in `HleGameActivity.kt`.
See [GNU GPL version 3](app-android/app/src/main/assets/licenses/melonDS-GPL-3.0.txt).

## Replacement firmware and player files

The Nintendo DS engines use Gilead Kutnick's FreeBIOS replacement for
ARM7 and ARM9 under BSD-2-Clause and the melonDS DLDI driver. See the
[DS notices](app-android/app/src/main/assets/licenses/melonDS-NOTICES.txt)
and [FreeBIOS terms](app-android/app/src/main/assets/licenses/FreeBIOS-BSD.txt).
Dolphin uses a replacement DSP ROM and generated coefficients. The
[Dolphin notices](app-android/app/src/main/assets/licenses/Dolphin-NOTICES.txt)
credit their authors. The source kit includes the assembly and build recipes.

Players supply their own games, original console firmware where required
and personal decryption keys. For example, Wii banner extraction reads
key material from the player's local files. A separate emulator manages
its own system files.
