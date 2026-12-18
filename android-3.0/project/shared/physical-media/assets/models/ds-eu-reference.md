# European Nintendo DS case

[Multicherry's photographs](../LICENSES.md) of 15 August 2021 show the NTR-006
case empty, loaded and closed. Emufii reconstructed the tray, DS and expansion
slots, lid clips, folding spine, sleeve and material properties from those views.
The reconstruction and its geometry generator carry the same
[CC BY-SA 4.0 licence](CC-BY-SA-4.0.txt). The photographs remain external.

The nominal 135 × 122 × 20 mm envelope is an estimate. The model spans 290 mm
when fully open, about 5 mm more than the open width reported in the
[European packaging survey](https://paderetro.com/2014/03/24/tout-savoir-sur-les-jeux-nintendo-ds-euro/).
Interior clearances are approximate.

Follow the [Node.js setup](README.md) and run `node tools/build-ds-eu.mjs`
from `shared/physical-media`. Keep `ds-frost-normal.png` in the model directory
and `ds-edge-diffusion.mjs` next to the generator. The resulting `ds-eu.glb`
has 19,446 triangles. In metres, the closed body lies along +X and +Y with
the front facing +Z. Unfold by reducing the Y rotations of both `case_spine`
and `case_lid` from π/2 to zero. Attach the separately loaded card to
`media_home`. The front and rear artwork anchors each take a 128 × 115 mm
panel and the spine takes an 18 × 115 mm strip.
