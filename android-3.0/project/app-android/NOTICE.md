# Third-Party Notices: Android application

## Shelf platform labels

Emufii draws loading and fallback sleeves using the platform name in
Figtree. Platform names and marks belong to their respective owners.

## WiiDS companion in TEST builds

These companion credits and file paths apply to TEST builds with WiiDS enabled.
The Android 3.0.0 release excludes the companion and its artwork tools.

GPL-3.0 code adapted from Maddex712/WiiDS at
`c13ad40e4d93d54ec49514223f9fd6347a20df99`. The companion credits WiiDS contributors,
DriftDroid/dorPXP, WiiCompiled/patchzyy, NSMB Wii/WitherBlitz, gclib/LagoLunatic,
noclip.website/Jasper St. Pierre and contributors, and Pillow contributors.
Complete licence texts and notices ship under `assets/licenses/`. Sources and
adaptation inventory are in `native/companions/wiids/`.

Artwork is generated locally from the player's own disc, not included in this
companion's distribution. The existing native Dolphin and multiplayer protocol
remain in use; no WiiDS recompiled game binaries are included.

Third-party content shipped in the APK. Emufii's own licence, the copyright and
the full list of attributions are in the `NOTICE.md` and `LICENSE` at the
repository root.

Emufii is under AGPL-3.0 since 2026-08-09, replacing the Apache-2.0 that held
from 2026-07-28. Versions up to and including 1.10.8 stay under Apache-2.0.

The adapted WiiDS companions also include Sunshine's collision-map framing,
Brawl's battle/results presentation, and Galaxy's original planet presentation
and resource baker. Sunshine layout references credit doldecomp/sms (CC0-1.0);
Galaxy layout references credit SMGCommunity/Petari. Their notices, original
source pins and adaptation hashes are recorded in `native/companions/wiids/`;
complete notices are accessible from the companion credits in the application.
All companion functions remain available independently of Spark+ cosmetics.

## WireGuard (session network layer)

- Source: https://github.com/WireGuard/wireguard-android
- Artifact: `com.wireguard.android:tunnel`

Emufii uses the Apache-2.0 tunnel library's `GoBackend` through Android's
`VpnService`. Its `libwg-go.so` contains the Apache-2.0 Android bridge,
wireguard-go (MIT) and BSD-3-Clause components. The same archive ships
two standalone wireguard-tools programs
(`libwg.so` and `libwg-quick.so`, GPL-2.0). The `wg` executable includes a
reduced libmnl under LGPL-2.1-or-later. See the
[WireGuard notices](app/src/main/assets/licenses/WireGuard-NOTICES.txt) and
[Android credits](app/src/main/assets/licenses/Android-JVM-NOTICES.txt).

## Interface

AndroidX and Jetpack Compose, Coil, Haze, Backdrop and Shapes use the Apache
License 2.0. The additional JVM notices are in `assets/licenses/Android-JVM-NOTICES.txt`.
OkHttp's Public Suffix List is under MPL-2.0. The corresponding source is
included in `licenses/okhttp-4.12.0/public_suffix_list.dat`. Run
`python licenses/okhttp-4.12.0/verify.py <apk>` to check both rule tables.

The manual viewer includes PDF.js under Apache-2.0 and unmodified Liberation
Sans 2.1.5 under the SIL Open Font License 1.1. See
`assets/physical-media/PDFJS-NOTICES.txt` and the licence texts alongside
the character maps, fonts and decoders.

## Jingle pack matching

RE2/J (`com.google.re2j:re2j`), under the BSD 3-Clause License, matches the
optional patterns in community jingle indexes. The license ships with the APK
at `assets/licenses/RE2J-BSD.txt`.

## CHD decompression

Aircompressor (`io.airlift:aircompressor`), under Apache License 2.0, provides
the pure-Java Zstandard decoder for PS2 CHDs. XZ for Java 1.10
(`org.tukaani:xz`, 0BSD) provides their LZMA decoder. Emufii decompresses only the
hunks needed for `SYSTEM.CNF` and the boot ELF; no game image is extracted or
redistributed.

## Case catalogue identifiers

The Android release builds `assets/physical-media/catalogue/` and the
regional music index from the [reviewed catalogue](../shared/release-catalogue/README.md).
The compatibility badges and online title service use the same release keys.
The No-Intro extracts from libretro-database, including the NES, Super Nintendo
and Nintendo 64 CRC32 keys, are adapted under CC BY-SA 4.0. Disc identifiers,
Switch titles, PS2 serials and metadata are credited separately in
[`GameData-NOTICES.txt`](app/src/main/assets/licenses/GameData-NOTICES.txt).

## Figtree

Under SIL Open Font License 1.1. The licence text travels with the APK, at
`assets/FIGTREE-OFL.txt`, as the OFL requires of every copy of the font
software. Full attribution in the `NOTICE.md` at the repository root.

---

## Earlier networking code

Until 2026-07-28, Emufii shipped code derived from ZerotierFix (kaaass, GPL v2)
and ZeroTier One (BSL 1.1): Java stubs `com.zerotier.sdk.*` and a
`libZeroTierOneJNI.so`. That link is where the obligation to distribute Emufii
under GPL v2 came from.

All of that code was removed when the app moved to WireGuard: the `zt/` package,
the `com.zerotier.sdk.*` stubs, both `.so` files (6.7 MB) and the licence files
that came with them.

The project adopted Apache-2.0 and then AGPL-3.0 on 2026-08-09.
See the [project notices](../NOTICE.md) for the version history and the
source offer for online services. Each bundled component retains its
own licence.
