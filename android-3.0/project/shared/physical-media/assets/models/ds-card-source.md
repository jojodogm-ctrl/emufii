# DS cartridge: retained author asset

The runtime `ds-card.glb` is an adaptation of **Nitendo DS Cartridge Super Mario 64**
by **stachiii_**, released under **Creative Commons Attribution 4.0 International**.

- Model: https://sketchfab.com/3d-models/2a768cba31054846817bcf2465611e21
- Author: https://sketchfab.com/stachiii_
- License: https://creativecommons.org/licenses/by/4.0/
- Official public metadata: https://api.sketchfab.com/v3/models/2a768cba31054846817bcf2465611e21
- Official download obtained after sign-in on Sketchfab:
  2026-10-29. No viewer extraction was used.
- Official downloaded GLB size: **19,311,484 bytes**.
- Official SHA-256:
  `abca13592080d1163de1f8afa29e869a93d3bcbc1a2225ecf47e2abdd639c18c`.

The model author describes modelling their own old cartridge and providing 4K
textures. The source has four displayed instances of the same **5,004-triangle**
card. All triangles of one original card, its UVs, normals and tangents are
retained. The author's normal map preserves the rear model code,
shell seams, front recess, scratches and connector details. The original gold
contacts, green PCB colours, roughness and occlusion are retained.

## Adaptations

1. Retain one of the four duplicate cards.
2. Resize the three embedded PBR atlases from 4096 to 1024 pixels. This reduces
   decoded image memory from about 192 MiB to 12 MiB before mipmaps.
3. Remove the printed Mario illustration from the front-face base-colour island.
   The front normal and ORM maps retain the paper and plastic texture.
   On the rear, interpolate between the unmarked plastic above and below the
   wordmark in each atlas. The model code and contacts remain visible.
4. Add a neutral, clipped-corner `media_label` mesh for the selected game's
   dynamic texture. Its UVs follow glTF convention: `flipY = false`.
5. Rotate the original X/Z card plane to X/Y, center the body and normalize its
   outer size to 33 × 35 × 3.8 mm. The author's original bounds were approximately
   33.687 × 35.091 × 1.758 mm, so depth was corrected explicitly.

The result is **5,047 triangles in two draw calls**. The four embedded images
supply base colour, roughness and metallic values, normals and occlusion.
The model needs no external images at runtime.
The front artwork plane is at Z = 0.001912 m. `media.userData.labelPlane` contains
the precise center/size, and `media_label` is independently replaceable.

`stachiii-ds-prepared.source.glb` retains the single author's card in its original
coordinates, with original geometry/UVs and the optimized neutral PBR atlases.
It is a compact **prepared derivative**, not falsely labelled an untouched
official download. Its extras retain author, license, original source URL and
the official checksum. The full original download remains outside the app
bundle; it is not needed to regenerate the runtime derivative.

Rebuild from the prepared source:

```sh
node shared/physical-media/tools/adapt-ds-card.mjs
```

Re-prepare from the exact authenticated original download, verified against its
pinned checksum:

```sh
node shared/physical-media/tools/adapt-ds-card.mjs --source /path/to/nitendo_ds_cartridge_super_mario_64.glb
```

The adaptation script uses an isolated headless browser for glTF texture/export
support.

## Other 3DS sources compared

- **3DS Game Cartridge**, JodieWebster, CC BY 4.0:
  https://sketchfab.com/3d-models/950a6bf7c4094a84af0d7409d0e76c16
  Official GLB SHA-256:
  `45f004cdfa3cb8b2db9b5a02fd5fe6d0846f03f37efba842fa5d920156bcf63a`.
  The source was downloaded and rendered: square corners, rectangular label,
  missing moulded logo detail and limited shell construction made it less
  faithful than the independently reconstructed CTR-005.
- **3ds Cartridge**, Alexiant, CC BY 4.0:
  https://sketchfab.com/3d-models/3d5df6a7a4104f5ea3cc161bf85a4077
  Official GLB SHA-256:
  `62e8b530c6fd908d1322b48f2def200fa5d8d2c34d18ad184b301ce479e15891`.
  This 1,938-triangle STL-derived mesh has no UVs or textures, lacks rear moulded
  stamps, and uses a rectangular label. It too was downloaded and rendered before
  choosing the more detailed reconstruction. Its geometry is not shipped.

The 3DS fallback is documented separately in `gamecards-reference.md`. Neither
unused author's geometry is attributed as included in that reconstruction.
