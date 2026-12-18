# Physical media asset provenance

## Included: CD jewel case and optical disc

The meshes and PBR textures in `models/grab3d-cd.source.glb` were created by
**Grab3D**, from the **Cozy Electronics Kit**, and released under
[CC0 1.0 Universal](https://creativecommons.org/publicdomain/zero/1.0/).

- Original listing: https://grab3d.com/models/electronics/cd/
- Original download: https://grab3d.com/dl/cd/cd.glb
- Retrieved: 2026-10-29
- Upstream publication date: 2026-10-26
- Original file size: 710,840 bytes
- Original SHA-256: `f5f4379b5a949115e48c243ce02cde7a7dccf628c97d6cd9ab048caeaa6228a6`
- License evidence: the listing declares CC0; the source GLB root node's
  `extras.license` is `CC0-1.0` and `extras.source` is `grab3d.com`.

CC0 permits copying, adaptation and redistribution, including commercial use,
without an attribution requirement. Credit is retained here for provenance.
The license text is included at `models/CC0-1.0.txt`.

`models/cd-animated.glb` and `models/cd-disc.glb` are adaptations of that existing
asset, not newly modelled substitutes. The original disconnected optical-disc
and mirror-ring geometry was separated from the tray, original UVs were retained,
axes were normalized, and the closed lid pose was baked. The runtime derivatives
intentionally omit all high-resolution image maps: the six source 2048-pixel maps
would otherwise decode to approximately 96 MiB before GPU upload. Neutral PBR
materials now distinguish dark case plastic, clear glass, paper, and silver
optical media; Emufii applies the selected game's artwork separately. The
unmodified source GLB retains all original PBR maps for reproducibility.
No game artwork or console
logos are included in these models. The deterministic conversion is in
`../tools/adapt-cd.mjs`.

See `models/README.md` for the coordinate and animation contract.

## Included: European Nintendo DS case reference reconstruction

`models/ds-eu.glb` and `../tools/build-ds-eu.mjs` reconstruct the visible mechanical
features of the clear European NTR-006 case from Multicherry's photographs:

- [Inside empty](https://commons.wikimedia.org/wiki/File:Nintendo_DS_game_case_(Euro_type)_(inside_empty).jpg)
- [Inside filled](https://commons.wikimedia.org/wiki/File:Nintendo_DS_game_case_(Euro_type)_(inside_filled).jpg)
- [Outside closed](https://commons.wikimedia.org/wiki/File:Nintendo_DS_game_case_(Euro_type)_(outside_closed).jpg)

Photo author: **Multicherry**, 15 August 2021. License:
[Creative Commons Attribution-ShareAlike 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
The reconstructed asset and its geometry-generation source are released under
the same CC BY-SA 4.0 license. Changes: photographs were used as geometric
references to create original indexed 3D surfaces, articulation, and materials;
no photographic pixels are embedded in the model. The model is a reconstruction,
not manufacturer CAD or a measured scan. See `models/ds-eu-reference.md` for
observations, uncertain dimensions, and the runtime animation contract.
The license text is preserved at `models/CC-BY-SA-4.0.txt`.

## Included: existing DS game card

`models/ds-card.glb` adapts **Nitendo DS Cartridge Super Mario 64**, by
**satchii_** (account **stachiii_**), under
[Creative Commons Attribution 4.0](https://creativecommons.org/licenses/by/4.0/).

- Original model: https://sketchfab.com/3d-models/nitendo-ds-cartridge-super-mario-64-2a768cba31054846817bcf2465611e21
- Creator: https://sketchfab.com/stachiii_
- Official source SHA-256: `abca13592080d1163de1f8afa29e869a93d3bcbc1a2225ecf47e2abdd639c18c`
- Obtained through the official download button after sign-in on 2026-10-29.

Changes: retain one complete original 5,004-triangle card; resize PBR atlases
to 1024 px; remove the front illustration and the rear wordmark from the texture atlases; normalize axes and nominal
dimensions; add a clipped label mesh for the selected game. Original mesh
details, UVs and contact colours are preserved.
The result has 5,047 triangles. `stachiii-ds-prepared.source.glb` is explicitly a
prepared derivative with the same licence, not an unmodified official download.
See `models/ds-card-source.md` and `../tools/adapt-ds-card.mjs` for reproduction.
The CC BY 4.0 legal text accompanies the asset and the clients' LICENSES.txt.

## Included: PS2 PAL, OEM 3DS case and 3DS card reconstructions

`models/ps2-pal.glb`, `models/3ds-oem.glb` and `models/3ds-card.glb` are original
Emufii reference reconstructions under the repository's AGPL-3.0 license.
Their geometry generators are retained in `../tools/`. These are detailed
models of the visible mechanisms, not manufacturer CAD or metrology scans.
The following documents record the exact references, observed features,
nominal dimensions, estimates and articulation contracts:

- `models/ps2-pal.md`: blue PAL case, original Sony-case photographs,
  off-centre disc recess, slotted hub, memory-card holder, manual clips,
  double living hinge, closure and sleeve.
- `models/3ds-reference.md`: perforated white OEM case, Panmer and eStarland
  photographs, true panel openings, clips, keyed cartridge cradle and sleeve.
- `models/gamecards-reference.md`: 3DS CTR-005 card, clipped label, welded
  shell halves, asymmetric key, contact ribs and moulded identification.

Reference photographs are used to observe physical geometry; their pixels are
not included. Tiny mould lettering and unmeasured depths are not represented as
factory-exact. The source package includes geometry generators in `tools/`
and the selected models in `assets/models/`.

Game-specific covers, cartridge illustrations and batch codes are supplied by
the player's artwork sources, not bundled into these reconstructed models.

## Evaluated but not included

The following existing models were considered before creating any missing
packaging geometry. They are **not shipped** with Emufii; do not attribute them
as included assets or imply their geometry was used.

| Model | Creator / license reported by original source | Reason not included |
| --- | --- | --- |
| [DVD Case & Sleeve](https://blendswap.com/blend/5611) | blurredmotion / CC0 | Download requires sign-in; source explicitly says interior is not modelled |
| [DVD/PS2/Wii case](https://sketchfab.com/3d-models/dvdps2wii-case-60c2e703f9764cd6885811452802b3aa) | MacDrawz / CC BY 4.0 | Official GLB downloaded and inspected: one connected closed exterior, no interior, hub, clips, disc or hinge pivots |
| [3DS Game Cartridge](https://sketchfab.com/3d-models/950a6bf7c4094a84af0d7409d0e76c16) | JodieWebster / CC BY 4.0 | Downloaded and rendered; square corners, rectangular label and missing moulded rear details |
| [3ds Cartridge](https://sketchfab.com/3d-models/3d5df6a7a4104f5ea3cc161bf85a4077) | Alexiant / CC BY 4.0 | Downloaded and rendered; STL geometry lacks UVs, label contour and rear markings |
| [3DS-Style Game Box](https://www.fab.com/listings/1d58e941-0c43-4b7b-bd26-0707b7530a0c) | LJuan / Fab paid asset | Not purchased; preview used only to compare available options |
| [PS2 game case with disc](https://www.cgtrader.com/3d-models/electronics/other/ps2-game-case-with-disc-3d-model) | realPAWSKI / paid asset | Not purchased; reconstruction instead uses photographs of the real case |
| [Switch case and card](https://www.blenderkit.com/asset-gallery-detail/8f414675-2cd9-4ff6-988d-dec118effbe1/) | Jacopo Visentin / royalty-free | An earlier prototype used this asset. The current generator builds the case and card independently. |

Checked on 2026-10-29. The Sketchfab licenses and downloadable status were
verified through the public model metadata and official download pages. No protected viewer meshes were
scraped and no authentication requirement was bypassed. Searches for DS/3DS
retail boxes mostly found storage accessories rather than usable opening game
cases. The reconstructed cases are not conversions of the rejected candidates.
Source/package searches of MyVLibrary, LibretroWebXR, RetroVR and TheRetroRoom
did not identify a reusable detailed DS/3DS case. The MIT `ugc-to-gltf` converter
contains no models; no unlicensed EmuVR bundle was extracted.

## Wii, Wii U, PSP and Switch retail models

* **Switch case and card** by Emufii contributors — the folding case, clips, card shell, label surface and contacts are generated from dimensions by [build-switch.mjs](../tools/build-switch.mjs). No external 3D model or game artwork is included in these two assets.
* **PSP UMD** by **Cutlass Digital** — [original](https://sketchfab.com/3d-models/psp-umd-c7948faaa2f14d65a0c701cebbf93729), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Rescaled, reoriented and rematerialized; includes replaceable disc print. The PSP retail case and the Wii case are separate Emufii reference reconstructions. The Wii optical disc reuses the credited CD disc geometry above.
* [Reconstruction references, original checksums and adaptation details](models/retail-wii-psp-switch.md).
* The Wii U case reuses Emufii's Wii geometry with a cyan-blue resin sampled from Nintendo's replacement case photograph.
* The Android caddy overlay uses the adapted Cutlass Digital model credited above.

## Nintendo GameCube

Emufii reconstructed the Western single-disc case and designed the tray relief using concentric rings and raised ribs. The mini-disc adapts the Grab3D CC0 mesh credited above. Nintendo owns the GameCube name. [Photo references and rebuild instructions](models/gamecube-retail.md).

The booklet shown in the lid of eight North American titles has a plain cover drawn at run time (`src/gc-booklets.js`): paper, a frame and the game's title. No booklet scan or publisher illustration is bundled.

## NES, Super Nintendo and Nintendo 64

* **NES Cartridge** by **HippoStance** — [original](https://sketchfab.com/3d-models/nes-cartridge-e3c8de99be1740ae8fa551aa9b2596d2), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Adapted scale and material, removed game-specific print, reduced texture resolution and added a replaceable label and contacts.
* **N64 cartridge shell redux** by **jmsaltzman** — [original](https://www.thingiverse.com/thing:5153622), [author's download mirror](https://gamepayne.com/3D-Prints/), CC0 / Public Domain Dedication, as supplied in the archive's LICENSE.txt. Adapted front and rear STL shells, dissolved coplanar faces, assigned ABS material and added label, screw heads and contacts. The source is a printable reproduction, including its modified internal fasteners.
* The PAL Super Nintendo cartridge, the three folding cartons and their cardboard inserts are Emufii reference reconstructions. Nintendo owns the console marks; game scans and illustrations remain the property of their respective rights holders.
* [References, dimensions, source checksums and rebuild instructions](models/nintendo-cardboard.md).

## Game Boy and Game Boy Advance

Emufii reconstructed the PAL cartons, inserts and cartridges from physical
references. The box and label surfaces use replaceable artwork. Nintendo owns
the moulded identifying marks. [References, dimensions and rebuild instructions](models/handheld-cardboard.md).

## Viewer references and embedded profiles

The viewer includes Three.js 0.186.1 under MIT. See `THREE-LICENSE.txt` for the
library licence. Its geometry and utility code acknowledges the following work.

- Triangle closest-point calculation, from Real-Time Collision Detection by Christer Ericson, published by Morgan Kaufmann Publishers, © 2005 Elsevier Inc.
- Matrix inversion is based on [gl-matrix](https://github.com/toji/gl-matrix). Its MIT terms appear below.
- Ray-to-segment distance references [David Eberly, Geometric Tools, © 1998–2018](https://github.com/pmjoniak/GeometricTools/blob/master/GTEngine/Include/Mathematics/GteDistRaySegment.h), distributed under the [Boost Software License 1.0](https://www.boost.org/LICENSE_1_0.txt).
- Vertex tangents reference [Eric Lengyel’s tangent space calculation](https://terathon.com/blog/tangent-space.html).
- Ray-to-triangle intersection refers to [Woop, Benthin and Wald, JCGT 2013](https://jcgt.org/published/0002/01/05/), Appendix A.
- UUID generation references [Jeff Ward’s 2014 Stack Overflow answer](https://stackoverflow.com/a/21963136). Three.js uses a lookup table and random 32-bit values. The [original contribution](https://stackoverflow.com/posts/21963136/revisions) falls under [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/). [Later contributions](https://stackoverflow.com/help/licensing) from May 2, 2018 onward are under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).

### gl-matrix

Copyright (c) 2015-2025, Brandon Jones, Colin MacKenzie IV.

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in
all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
THE SOFTWARE.

### sRGB colour profile

The JPEG texture in `models/ds-card.glb` carries the sRGB profile credit
“Google Inc. 2016”. The model preparation renders through a browser canvas.
[Skia’s ICC writer](https://github.com/google/skia/blob/main/src/encode/SkICC.cpp)
uses that credit. The [Skia licence](https://github.com/google/skia/blob/main/LICENSE)
is reproduced below.

Copyright (c) 2011 Google Inc. All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions are
met:

  * Redistributions of source code must retain the above copyright
    notice, this list of conditions and the following disclaimer.

  * Redistributions in binary form must reproduce the above copyright
    notice, this list of conditions and the following disclaimer in
    the documentation and/or other materials provided with the
    distribution.

  * Neither the name of the copyright holder nor the names of its
    contributors may be used to endorse or promote products derived
    from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS
"AS IS" AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT
LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR
A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT
OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT
LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE,
DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY
THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
