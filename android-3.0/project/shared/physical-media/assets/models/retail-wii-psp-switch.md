# Wii, Wii U, PSP and Nintendo Switch retail media

[build-switch.mjs](../../tools/build-switch.mjs) generates the Switch case and card from dimensions. [blender-retail.py](../../tools/blender-retail.py) generates the Wii, Wii U and PSP models. Wii and Wii U use the credited optical disc (`cd-disc.glb`). The viewer supplies each game’s artwork.

| Runtime model | Source and adaptation |
| --- | --- |
| switch-retail.glb, switch-card.glb | Original Emufii design. A two-hinge translucent case, a sprung card holder, paper clips and an asymmetric shell with a blank label, contact board and raised contacts. The generator takes no mesh, texture, trademark or manufacturer artwork as input. |
| psp-umd.glb | **Cutlass Digital**, [PSP UMD](https://sketchfab.com/3d-models/psp-umd-c7948faaa2f14d65a0c701cebbf93729), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Original caddy, optical disc, access window, white UMD medallion and centre mouldings. Normalized the scale and display orientation; replaced materials and the source decal with a dynamic annular print. |
| wii-retail.glb | Original photo reconstruction of the solid white single-disc variant, from [open OEM replacement case photographs](https://www.ebay.com/itm/174944304887). Split hub with openings on both sides, stepped and interrupted disc rim, two raised booklet springs, edge latches and a double living hinge. The [MacDrawz DVD/PS2/Wii mesh](https://sketchfab.com/3d-models/dvdps2wii-case-60c2e703f9764cd6885811452802b3aa) was a closed exterior without the required interior. |
| wiiu-retail.glb | The 135 × 190 × 14 mm Wii single-disc mould with cyan-blue polypropylene. It retains the Wii pivots, rim, manual springs, disc hub, transparent sleeve weld and artwork planes. [Nintendo Europe packaging guidelines, p. 25](https://repo.mariocube.com/Marketing/Europe/GUIDELINES/MarketingGL_v4_062015.pdf#page=25) · Nintendo replacement case photo · [Replacement case dimensions](https://www.walvisproducts.fr/a-56765874/boitiers-blu-ray-jeux/boitier-de-jeu-pour-nintendo-wii-u-couleur-bleu-epaisseur-14-mm/) |
| psp-retail.glb | Original reconstruction referenced to [Bradium's open replacement case photograph](https://www.bradium.com.au/products/replacement-case-for-sony-psp-games) and [Retro Game Fan's views](https://retrogamefan.com/products/replacement-game-case-for-sony-psp-1-pack-umd-disc-storage-case-clear-brand-new-loose). Slotted manual clip, shaped UMD cradle with two rails, opposing catches and a central guide. [LJuan's case and UMD socket](https://www.fab.com/listings/44998262-8a21-4b28-bbe3-3c0e31ff1f55) was also considered. |

The two hand-built cases represent the pictured tooling, not manufacturer CAD or every regional/eco variant. Interior dimensions and moulded lettering are photo-based estimates. Photos are not embedded or used as textures.

The Wii U resin uses approximately sRGB `#009BCD`, estimated from Nintendo's replacement case photo. The green *New Super Luigi U* case is an edition-specific variant.

The generator sets up the Wii, Wii U and PSP cases with frame 1 closed and frame 80 open. The Android viewer uses the exported pivots and geometry directly.

The UMD caddy has a plain white centre cap. To refresh the Android overlay, call `render_shell` from `tools/render-umd-shell.py` immediately after that export in the disposable working scene. Its transparent annulus reveals the selected game's artwork.

## Rebuild

From `shared/physical-media`, run `npm ci` and `node tools/build-switch.mjs`. The case follows the display size of the [viewer profile](../../src/profiles.js). Compare the [105 × 168 × 10 mm replacement case](https://genesysdtp.com/nintendoswitchclr1d10mm.htm) and [31 × 21 × 3 mm card](https://consolemods.org/wiki/Dimensions_for_Game_Cartridges). Allowances for the sleeve, catches, decorative details and seat depth are visual estimates. The shelf build uses the closed generated case.

For the remaining models, use a dedicated Blender 4.5 scene. Load the generator and call `build_retail(output_directory, psp_umd_glb)`. The function replaces that scene and verifies the UMD source checksum. Runtime viewers only need the committed GLBs.

* UMD: official free Sketchfab GLB, SHA-256 `e1035641671794374648d65049fa813ab0e93a2373caa4a69f9939153becc3be`.

The UMD, Wii, Wii U and PSP cases were generated with Blender 4.5.15 LTS. The exports use metres, +Y up and dynamic face/label surfaces. Front, back and spine use separate faces. Full wraps are sliced using the console print proportions. The Wii and Wii U disc can rotate on insertion. The PSP carries its disc inside its caddy throughout.
