# NES, SNES and N64 packaging

Emufii reconstructed the PAL SNES shell, the folding cartons
and the inserts from photographs. The three cartons have separately
movable tuck tabs, dust flaps and cardboard inserts. The viewer adds
the cover and label artwork. See [credits](../LICENSES.md) for the
changes made to each imported mesh.

The Android project contains the exported GLBs. To repeat the optional
mesh import, obtain the following models separately and check the original
download SHA-256 values before using them.

* [HippoStance, NES Cartridge](https://sketchfab.com/3d-models/nes-cartridge-e3c8de99be1740ae8fa551aa9b2596d2)
  under [CC BY 4.0](CC-BY-4.0.txt). The GLB digest is
  `8340dcebffbf419f0a345aeb741a30f7d530b20c5a99a3e1a3d4fa35adfb55f8`.
* [jmsaltzman, N64 cartridge shell redux](https://www.thingiverse.com/thing:5153622)
  under [CC0](CC0-1.0.txt). The [archive](https://gamepayne.com/gallery/N64%20cartridge%20shell%20redux%20-%205153622.zip)
  digest is `dc0ce87a40a5b14ba1fc4c705ac290ce5606d31c7144a3f8e57d421f1475772c`.
  Point the generator at the extracted directory containing
  `Shell_-_Front_case.stl` and `Shell_-_Back_case.stl`.

Use a separate working copy and a disposable Blender 4.5 scene.
The generator clears the active scene and writes the three card
and three carton meshes. Set the paths in Blender's Python console.

```python
from pathlib import Path
import runpy
root = Path("/checkout/shared/physical-media")
generator = runpy.run_path(str(root / "tools/blender-cardboard.py"))
generator["build"](root / "assets/models", "/sources/nes_cartridge.glb", "/sources/n64/files")
```

The generator imports helpers from `tools/blender-retail.py`.

A script then finishes the N64 cartridge, with Python alone: it rebuilds the
shell normals and places the rear plate in its recess.

```sh
python3 tools/n64-card.py n64-card.glb assets/models/n64-card.glb
```
