# Emufii Android 3.0.0 distribution notices

Copyright © 2026 Emufii contributors

The Emufii application and service code use the [GNU Affero General Public License, version 3](https://github.com/jojodogm-ctrl/emufii/blob/HEAD/LICENSE). Versions through 1.10.8 retain the Apache License, version 2.0. The software is provided without warranty to the extent allowed by law. Third-party components retain the terms in their respective notices. The in-app copy of the project licence is `Emufii-AGPL-3.0.txt`.

This guide covers the Android ARM64 distribution, build 168. Open **Settings → About → Credits → Licences and source code** for the 51 notices and the written offer (`SOURCE-OFFER.txt`). The APK stores the texts under `assets/licenses/`, `assets/physical-media/`, `assets/dolphin-sys/` and `assets/FIGTREE-OFL.txt`. File names below refer to these directories.

The release APK excludes the WiiDS companion. Embedded Dolphin reads Wii banners and generates GameCube audio previews. See `GPL-3.0.txt` for the GPLv3 licence text.

## Source and redistribution

Download the [complete source ZIP for Android 3.0.0 build 168](https://raw.githubusercontent.com/jojodogm-ctrl/emufii/main/releases/v3.0.0/Emufii-3.0.0-168-sources.zip). Use the ZIP's `README.md`, `SOURCE-INDEX.md` and `prepare.py` to verify and unpack it. The Android project contains `docs/third-party-licenses.md`, which maps each native library to its sources and notices. The ZIP lists the digests of the 26 native files in `android-3.0-arm64.sha256`.

Keep the applicable copyright notices, licence texts, change records and source materials with a redistribution. The kit includes build recipes for the modified components and instructions for rebuilding the app with replacement libraries. Use your own certificate to sign a personal build.

To get the sources of the running online services, open **Settings → About → Online services source code**. Its manifest identifies the code provided for the running service. If you operate a modified version covered by AGPL section 13, prominently offer the corresponding source of that version to remote users at no charge. Provide your own infrastructure and credentials.

For a copy of the source covered by the written offer, email [contact@emufii.com](mailto:contact@emufii.com) with the version and build number. Downloads are free for at least three years after the last distribution of the version. Physical copies cost at most the cost of making and sending them.

## Emulation and audio

| Component and authors | Terms and changes | Where to look |
| --- | --- | --- |
| melonDS team and Emufii contributors | The Leap engine, host broker, standard DS engine and Kart runner use modified melonDS code under GPL-3.0-or-later. The kit includes assembly for the common DLDI driver and credits for the MIT-licensed Kart helpers. | `melonDS-NOTICES.txt`, `melonDS-GPL-3.0.txt`, `dldi-source/BUILD.md` |
| rafaelvcaetano and melonDS Android contributors | Leap adapts the [display selector](https://github.com/rafaelvcaetano/melonDS-android/blob/35966ed037be3d8af68e77e31b13bfabc6e1c9c0/app/src/main/java/me/magnum/melonds/impl/layout/SecondaryDisplaySelector.kt) and listener pattern from [melonDS Android](https://github.com/rafaelvcaetano/melonDS-android). Emufii contributors changed physical panel detection and reattachment in November 2026. | [GNU GPL version 3](https://github.com/rafaelvcaetano/melonDS-android/blob/35966ed037be3d8af68e77e31b13bfabc6e1c9c0/LICENSE), `melonDS-GPL-3.0.txt` |
| Dolphin Emulator Project, Yann Collet and tiny-AES-c contributors | The DS code includes Dolphin code emitters under GPL-2.0-or-later, xxHash under BSD-2-Clause and tiny-AES-c under the Unlicense. | `melonDS-NOTICES.txt`, `GPL-2.0.txt` |
| Gilead Kutnick, Weiyi Wang, ChaN and libslirp contributors | FreeBIOS replaces the DS ARM7 and ARM9 BIOS under BSD-2-Clause. Teakra uses MIT. FatFs has its own terms. Kart includes libslirp under BSD-3-Clause and MIT. | `FreeBIOS-BSD.txt`, `Teakra-MIT.txt`, `FatFs.txt`, `libslirp-BSD-3-Clause.txt` |
| Dolphin Emulator Project and contributors | Dolphin code under GPL-2.0-or-later with GPLv3, LGPL and other components. Emufii modifies local banner and audio readers, supplies a free replacement DSP ROM and generates its coefficients. The notices also cover the JSON, rendering, compression, font and networking dependencies. | `Dolphin-NOTICES.txt`, `GPL-2.0.txt`, `LGPL-2.1.txt`, `resources/BUILD.md` |
| Microsoft Corp | Dolphin's texture reader uses definitions adapted from DirectXTex DDS.h. Copyright (c) 2017 Microsoft Corp. [MIT licence](https://github.com/microsoft/DirectXTex/blob/06b6eedc5e89984e3cc7f914e6b6f4d8530b677c/LICENSE). | `Dolphin-NOTICES.txt` |
| Emufii, WiiDS and Libretro contributors | The retro bridge combines Emufii code (AGPL-3.0), GPL components (GPL-3.0-only), MIT libretro headers and BSD dependencies. | `GPL-3.0.txt`, `BlastEm-NOTICES.txt`, `zstd-BSD.txt`, `N64-Vulkan.txt` |
| FCEUmm, Supafaust and Libretro contributors | GPL-2.0-or-later with nes_ntsc under LGPL-2.1-or-later and Tony La Porta’s PIC16C5x code under BSD-3-Clause. | `FCEUmm-NOTICES.txt`, `Supafaust-NOTICES.txt` |
| Mupen64Plus-Next and Libretro contributors | The core uses GPL version 2. Most files allow later versions. The build includes cxd4 (CC0), paraLLEl-RDP and SSE2NEON (MIT), CEN64 components (BSD-3-Clause), and code under zlib, Info-ZIP and Boost terms. The jingle variant adds paraLLEl-RSP (MIT) and GNU lightning (LGPL-3.0-or-later). | `Mupen64Plus-NOTICES.txt`, `N64-jingle-RSP.txt` |
| mGBA and BlastEm contributors | mGBA uses MPL-2.0 with Blip Buffer under LGPL-2.1-or-later. BlastEm uses GPL-3.0-or-later with BSD and MIT components. The Android build uses original display glyphs. | `mGBA-NOTICES.txt`, `BlastEm-NOTICES.txt` |
| vgmstream, libchdr, Zstandard, PPSSPP and FFmpeg contributors | Game audio uses vgmstream (ISC), libchdr and Zstandard (BSD-3-Clause), miniz (MIT), public-domain, CC0, MIT-0 and 0BSD code, and ATRAC readers (LGPL-2.1-or-later). | `GameMusic-NOTICES.txt`, `vgmstream-ISC.txt`, `libchdr-BSD.txt`, `zstd-BSD.txt`, `PSP-ATRAC-LGPL-2.1.txt` |

## Network, graphics and interface

- **WireGuard.** The Android library and its native bridge use Apache-2.0. The Go backend uses MIT with BSD-3-Clause components. The standalone tools use GPL-2.0. The `wg` executable includes a reduced libmnl under LGPL-2.1-or-later. The ARM64 build also includes HACL* code. See `WireGuard-NOTICES.txt` and `Android-JVM-NOTICES.txt` for the tunnel, Curve25519 and tool credits. WireGuard is a registered trademark of Jason A. Donenfeld.
- **Online services.** See the service source archive for DS integration credits and a list of adapted modules. Express and qrcode use MIT. See the service dependency lock for MIT, ISC and BSD-3-Clause packages installed separately.
- **Android and Kotlin.** AndroidX, Compose, Media3, Kotlin, Haze, Coil, OkHttp, Okio, Guava, Aircompressor and Apache Commons use Apache-2.0. The OkHttp Public Suffix List uses MPL-2.0. XZ for Java uses 0BSD and RE2/J uses BSD-3-Clause. See `Android-JVM-NOTICES.txt`, `Apache-2.0.txt`, `Apache-Commons-NOTICES.txt` and `RE2J-BSD.txt`. The LLVM exception to Apache-2.0 appears in `LLVM-libcxx-NOTICES.txt`.
- **Rendering.** Filament and AndroidX Graphics Path use Apache-2.0 with additional component terms. Emufii modified Filament's Android EGL frame timing. The glTF library is unchanged. The notices cover NVIDIA FXAA, Morgan McGuire’s G3D adaptations, screen-space ray tracing by Morgan McGuire and Michael Mara, xxHash, SPIR-V and Basis components. See `Filament-NOTICES.txt` and the kit's `filament-egl-source.tar.gz`.
- **Vulkan.** Mesa Turnip includes MIT, BSD, Apache-2.0, Boost Software License 1.0 and SGI-B-2.0 components. AdrenoTools and liblinkernsbypass use BSD-2-Clause. See `N64-Vulkan.txt`, `mesa/Apache-2.0`, `mesa/BSL-1.0`, `mesa/MIT` and `mesa/SGI-B-2.0`.

## Media and data

- **Viewer.** Three.js and gl-matrix use MIT. See `physical-media/LICENSES.txt` for additional credits including Christer Ericson, David Eberly, Jeff Ward and Skia. PDF.js uses Apache-2.0 with MIT components. Adobe CMaps and the Foxit fonts use BSD-3-Clause. See `THREE-LICENSE.txt`, `PDFJS-LICENSE.txt`, `PDFJS-NOTICES.txt`, `cmaps/LICENSE` and `standard_fonts/LICENSE_FOXIT`.
- **Document decoders.** JBIG2, OpenJPEG, qcms and the PDF.js integrations carry BSD-3-Clause, Apache-2.0, BSD-2-Clause and MIT terms. See `wasm/LICENSE_JBIG2`, `wasm/LICENSE_OPENJPEG`, `wasm/LICENSE_QCMS`, `wasm/LICENSE_PDFJS_JBIG2`, `wasm/LICENSE_PDFJS_OPENJPEG` and `wasm/LICENSE_PDFJS_QCMS`.
- **Fonts.** Figtree by Erik Kennedy and Liberation Sans use SIL OFL 1.1. Droid Sans uses Apache-2.0. Bitstream Vera Mono has its own terms. See `FIGTREE-OFL.txt`, `standard_fonts/LICENSE_LIBERATION`, `GC/font-licenses.txt` and `Resources/OSD_Font_VeraMono_Copyright.txt`.
- **Case models.** The CD case and disc from Grab3D and the Nintendo 64 shell from jmsaltzman use [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/). The DS card by satchii_, PSP UMD by Cutlass Digital and NES cartridge by HippoStance use [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The European DS case reconstruction based on Multicherry's photographs uses [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). See `physical-media/LICENSES.txt` for original links, credits and adaptations. The eleven synthesized startup sounds use the project's AGPL-3.0 terms.
- **Catalogue.** Adapted No-Intro data from libretro-database and adapted Wikipedia service selections use CC BY-SA 4.0. Wikidata uses CC0. Switch title data from titledb uses MIT. PCSX2 identifiers and Dolphin settings use GPL-3.0-or-later and GPL-2.0-or-later respectively. See `GameData-NOTICES.txt` for contributors, source revisions, changes and licence links.

The project licence does not grant rights to the Emufii name or logo, third-party trademarks, games, console firmware, artwork, manuals or music. Separately installed emulators and optional services have their own terms.
