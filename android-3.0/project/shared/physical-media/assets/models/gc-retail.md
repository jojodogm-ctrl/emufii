# GameCube single-disc case

Emufii reconstructed the Western black retail case from
[interior views](https://www.ebay.com/itm/167377347655) and
[booklet retainer photographs](https://www.ebay.ca/itm/167727899912).
The nominal 135 × 190 × 14 mm dimensions are estimates.
The 80 mm disc adapts [Grab3D's CC0 geometry](../LICENSES.md)
while preserving a 15 mm centre opening. The viewer draws the
booklet cover at runtime using `src/gc-booklets.js`.

Emufii designed the relief below the tray. Two concentric rings
and six rounded ribs rise 0.21 mm above the inner surface.
The `tray_relief` function in [the case generator](../../tools/blender-gamecube.py)
constructs the triangles directly. The `moulded_disc_ribs` mesh is
attached to the body and hidden from the closed shelf model. It
requires no external artwork. The spine retains the case's model
identification. The console manufacturer retains ownership of the name.

The Android build uses `gc-disc.glb` and `gc-retail.glb` directly.
For a source edit, use a separate working copy and follow the
[Node.js setup](README.md). From `shared/physical-media`, run

```sh
node tools/adapt-cd.mjs
node tools/adapt-gamecube.mjs
```

The second command regenerates `assets/models/gc-disc.glb` from the
120 mm disc. To rebuild the case, use a disposable Blender 4.5 scene.
The generator clears the working scene. In Blender's Python console,
set `root` to the absolute package directory and run

```python
from pathlib import Path
import runpy
root = Path("/checkout/shared/physical-media")
generator = runpy.run_path(str(root / "tools/blender-gamecube.py"))
generator["build_gamecube"](root / "assets/models", root / "gc-retail.blend")
```

Keep `tools/blender-retail.py` next to the generator. The generator saves the editable shell and exports the runtime model from the same scene.
