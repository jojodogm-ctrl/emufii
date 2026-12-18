# Game Boy and Game Boy Advance packaging

Emufii reconstructed folded cardboard cartons and central paperboard
inserts from European packaging. References include the
[Game Boy carton](https://collection.sciencemuseumgroup.org.uk/objects/co8184146/nintendo-game-boy-game-pak-pac-man),
a [Game Boy insert](https://www.silentmodding.com/en/game-boy-classic-color-gamebox-inlay-pal.html)
and a [Game Boy Advance insert](https://www.silentmodding.com/en/game-boy-advance-gamebox-inlay-pal.html).
The carton models measure approximately 125 × 125 × 25 mm.
The viewer applies the printed artwork. The GBA fallback uses
`gba-silver.png`.

The exported files are `gb-carton.glb`, `gba-carton.glb`,
`gb-card.glb` and `gba-card.glb`. For an optional rebuild, use a separate
working copy and a disposable Blender 4.5 scene. The generator clears
the active scene, exports the four GLBs and creates editable scenes
in the second output directory. Set the paths in Blender's Python console.

```python
from pathlib import Path
import runpy
root = Path("/checkout/shared/physical-media")
generator = runpy.run_path(str(root / "tools/blender-handheld.py"))
generator["build"](root / "assets/models", root / "review-scenes")
```

Keep `tools/blender-cardboard.py` and `tools/blender-retail.py`
next to the generator.
