# Android 3.0.0 third-party software and media

This inventory covers version code 168 for ARM64. Start at the root of the
source ZIP. `SOURCE-INDEX.md` lists the source archives and their build
guides. `android-3.0-arm64.sha256` lists the 26 native files in the reference
APK. `README.md` explains extraction, rebuilding with local changes, and
signing your own build. The Android project revision is recorded in
`sources.json` under `project`.

Emufii is distributed under the [GNU Affero General Public License, version 3](../LICENSE).
Third-party components retain their own terms. See the [project notices](../NOTICE.md),
[Android notices](../app-android/NOTICE.md) and [full licence texts](../app-android/app/src/main/assets/licenses/).
In the app, open **Licences and source code** under **Credits**.
The [written source offer](../app-android/app/src/main/assets/licenses/SOURCE-OFFER.txt)
also gives a contact address. The Android source ZIP covers the client.
Use **Online services source code** in About for the running service.

## Android beta additions

The [Game Link build](../native/cores/link/README.md) adds two libraries
to the reference inventory. Emufii's adapters use AGPL-3.0. The API header
is covered by the MIT notice in `SameBoy-NOTICES.txt`.

| Library | Source | Third-party licences | Notices |
| --- | --- | --- | --- |
| `libemufii_gb_link.so` | SameBoy `aa158a889a48`, including its replacement DMG and CGB boot ROMs | MIT | `SameBoy-NOTICES.txt` |
| `libemufii_gba_link.so` | mGBA `26b7884bc25a`, including its serial lockstep driver, inih and Blip Buffer, plus the [mGBAX wireless adapter](https://github.com/GamesExObscura/mGBAX/tree/9647971da375f1dd88b7bf9095f663b7187c9687) adapted in `native/cores/link/wireless.{c,h}` | MPL-2.0, BSD-3-Clause, LGPL-2.1-or-later | `mGBA-NOTICES.txt`, `LGPL-2.1.txt` |

Include both source trees, the boot program sources and the Android build
scripts with the corresponding source distribution for the beta.

## ARM64 inventory

The table gives source revision prefixes, dependency versions or the
containing project revision, principal licences and notice filenames.
The notices include additional component terms. After extraction, see
`cores/android-core-sources.json` for full core revisions and patch hashes.
The DS and music archives record their own revisions in their build guides.

| APK files | Source | Principal terms | Notices |
| --- | --- | --- | --- |
| `libmelonjni.so` | GOLD, melonDS `48f0c0e55279` with patches | GPL-3.0-or-later | `melonDS-NOTICES.txt` |
| `libemufii_hle_broker.so` | Android project, `ds-hle-runtime` | GPL-3.0-or-later | `melonDS-NOTICES.txt` |
| `libemufii_silver_core.so` | SILVER with JNI, melonDS `6f17f8a1d54b` with changes | GPL-3.0-or-later | `melonDS-NOTICES.txt` |
| `libemufii_kart_runner.so` | Kart, melonDS `6466bcd7cefc` with changes | GPL-3.0-or-later, BSD, MIT | `melonDS-NOTICES.txt`, `FreeBIOS-BSD.txt`, `libslirp-BSD-3-Clause.txt` |
| `libemufii_dolphin.so` | Dolphin `e8c42467964d` with project changes | GPL-2.0-or-later, GPL-3.0, LGPL and component terms | `Dolphin-NOTICES.txt` |
| `libemufii_atrac.so` | PPSSPP `1cd06ff11dd7`, FFmpeg ATRAC readers | LGPL-2.1-or-later | `PSP-ATRAC-LGPL-2.1.txt` |
| `libemufii_music.so` | Android project, vgmstream `d9875b1fff30`, libchdr `72db197125ab` and the ATRAC readers above | AGPL-3.0, ISC, BSD, MIT, LGPL and component terms | `GameMusic-NOTICES.txt`, `vgmstream-ISC.txt`, `libchdr-BSD.txt`, `zstd-BSD.txt`, `PSP-ATRAC-LGPL-2.1.txt` |
| `libemufii_retro.so` | Android project with JNI and libretro headers, Zstandard 1.5.6 and AdrenoTools | AGPL-3.0, GPL-3.0-only, MIT, BSD | `Emufii-AGPL-3.0.txt`, `BlastEm-NOTICES.txt`, `zstd-BSD.txt`, `N64-Vulkan.txt` |
| `libemufii_ui.so` | Android project | AGPL-3.0 | `Emufii-AGPL-3.0.txt` |
| `libfceumm_libretro.so` | FCEUmm `e0f3086a8104` with nes_ntsc and PIC16C5x | GPL-2.0-or-later, LGPL-2.1-or-later, BSD-3-Clause | `FCEUmm-NOTICES.txt` |
| `libmednafen_supafaust_libretro.so` | Supafaust `642d1d1b6684` | GPL-2.0-or-later | `Supafaust-NOTICES.txt` |
| `libmgba_libretro.so` | mGBA `26b7884bc25a` with Blip Buffer | MPL-2.0, LGPL-2.1-or-later | `mGBA-NOTICES.txt`, `LGPL-2.1.txt` |
| `libblastem_libretro.so` | BlastEm `1935a96634f8` with original display glyphs | GPL-3.0-or-later, BSD, MIT | `BlastEm-NOTICES.txt` |
| `libmupen64plus_next_libretro.so`, `libmupen64plus_jingle_libretro.so` | Mupen64Plus-Next `15bada859065` with patches, cxd4, paraLLEl-RDP, CEN64 and SSE2NEON components. Adds paraLLEl-RSP and GNU lightning in the jingle variant | GPL version 2 with later versions where specified, MIT, BSD, CC0, zlib, Info-ZIP, BSL-1.0, LGPL-3.0-or-later | `Mupen64Plus-NOTICES.txt`, `N64-jingle-RSP.txt` |
| `libemufii_turnip.so` | Mesa Turnip `e9a83d530cce` | MIT, BSD, Apache-2.0, SGI-B-2.0 and component terms | `N64-Vulkan.txt` and `mesa/` |
| `libfile_redirect_hook.so`, `libgsl_alloc_hook.so`, `libhook_impl.so`, `libmain_hook.so` | libadrenotools `8fae8ce254df` and liblinkernsbypass `aa3975893d83` | BSD-2-Clause | `N64-Vulkan.txt` |
| `libandroidx.graphics.path.so` | AndroidX Graphics Path 1.0.1 | Apache-2.0 | `Filament-NOTICES.txt`, `Apache-2.0.txt` |
| `libfilament-jni.so` | Filament 1.77.3 with Emufii’s EGL frame timing changes | Apache-2.0 with separate terms for FXAA, G3D and bundled libraries | `Filament-NOTICES.txt`, `filament-egl/NOTICE` |
| `libgltfio-jni.so` | Filament 1.77.3, original glTF library | Apache-2.0 and component terms | `Filament-NOTICES.txt` |
| `libwg-go.so` | WireGuard tunnel 1.0.20260102, wireguard-go `f333402bd9cb` | Apache-2.0 (Android bridge), MIT and BSD | `WireGuard-NOTICES.txt`, `Android-JVM-NOTICES.txt` |
| `libwg.so`, `libwg-quick.so` | Standalone tools from the same tunnel archive, wireguard-tools `e2ecaaa73914` | GPL-2.0 with HACL* (GPL-2.0 or MIT), reduced libmnl in wg under LGPL-2.1-or-later | `WireGuard-NOTICES.txt`, `Android-JVM-NOTICES.txt`, `GPL-2.0.txt`, `LGPL-2.1.txt` |

To rebuild `libfilament-jni.so`, follow `filament-egl/README.md` in
`filament-egl-source.tar.gz`. Its patch changes three Android backend
files. The build links a modified `libbackend.a` into the JNI library.
Keep `android-native-sources.tar.gz` and `android-dependencies-source.tar.gz`
as the original inputs. Their reference hashes and notices describe the
upstream build. The supplement gives the final JNI digest. The glTF
library stays unchanged.

The DS engines use Gilead Kutnick's FreeBIOS (BSD-2-Clause), ChaN's FatFs
(FatFs licence), Weiyi Wang's Teakra (MIT) and the shared melonDS DLDI
driver. See [the DS notices](../app-android/app/src/main/assets/licenses/melonDS-NOTICES.txt),
`silver-v2-source/notices/freebios` and `dldi-source/BUILD.md`.

Leap uses the [melonDS Android](https://github.com/rafaelvcaetano/melonDS-android)
display selector and listener pattern by rafaelvcaetano and contributors
under GNU GPL version 3. In November 2026 Emufii contributors adapted
physical panel detection and reattachment in `HleGameActivity.kt`.
See `melonDS-GPL-3.0.txt` and `melonDS-NOTICES.txt`.

For GC and Wii system resources, including Dolphin's replacement
DSP ROM, see `resources/BUILD.md`. The embedded Dolphin code
reads Wii banners and generates GC audio. Externally installed
emulators have their own licences. Music support depends on the selected
decoders and the user's files. See `music-source/BUILD.md` for excluded
formats and the player-supplied key paths.

## Other code and assets

The [Android library notices](../app-android/app/src/main/assets/licenses/Android-JVM-NOTICES.txt)
cover the Apache-2.0 dependencies, XZ for Java (0BSD) and the OkHttp Public
Suffix List (MPL-2.0). See also the notices for Apache Commons, RE2/J,
WireGuard, LLVM and the [Figtree font](../app-android/app/src/main/assets/FIGTREE-OFL.txt).
The manual viewer and case renderer also include material from PDF.js
and Three.js. The APK includes their dependency, font, decoder and CMap
notices in `assets/physical-media/`. The locked packages supply those
files when the viewer is built.
The [model, sound and viewer credits](../shared/physical-media/assets/LICENSES.md)
identify authors, adaptations and reuse terms. The [release catalogue](../shared/release-catalogue/README.md)
and [game data notices](../app-android/app/src/main/assets/licenses/GameData-NOTICES.txt)
describe the sources of title and compatibility data. These include CC BY-SA
material. Keep the applicable attribution and share-alike terms with adaptations.

The release uses local audio by default. If you enter a jingle repository,
the app can download its index and matching tracks automatically. Use a
source you have permission to access. The project's licence does not grant
rights to redistribute third-party audio, artwork or games.

## Redistribution

Keep the applicable notices, licence texts and modification credits with
copies. Provide corresponding sources and build instructions for covered
components as their licences require. Recheck the contents of your signed
APK against the source package you distribute and verify that the source
downloads work for recipients. A changed binary will differ from the
reference checksum. Signing a build with your own certificate gives it a
different update identity.
