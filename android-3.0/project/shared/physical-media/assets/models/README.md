# CD case model

The release includes the optical disc and jewel case meshes. To regenerate them, run
`node tools/adapt-cd.mjs` from `shared/physical-media` in a working copy.
The generator reads `assets/models/grab3d-cd.source.glb` locally and checks its SHA-256.
The source is Grab3D's Cozy Electronics Kit CD, under [CC0](CC0-1.0.txt).
See [model credits](../LICENSES.md) for the original source and adaptation details.

`cd-animated.glb` uses metres with +X right, +Y up and +Z toward the viewer.
Keep `case_body` fixed and rotate the `case_lid` hinge around Y from zero to
−105 degrees to open the cover. The insert and clear cover follow the hinge.
Lift `media` along +Z to clear the hub before moving the disc. `cd-disc.glb`
contains the removable media alone. The 120 mm disc has a 15 mm centre hole.
Both exports drop the source texture atlas and accept replacement artwork.

For the other Node.js generators in this directory, install the locked package
dependencies with `npm ci` in `shared/physical-media`. The project already
contains the exported meshes required for the Android build. Rebuilding an
individual model is optional and can replace a file in the working copy.
