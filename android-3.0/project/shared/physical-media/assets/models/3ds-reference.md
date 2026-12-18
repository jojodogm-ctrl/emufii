# Perforated Nintendo 3DS case

The [Panmer](https://www.panmer.com/products/nintendo-3ds-official-replacement-game-case-1-5-10)
and [eStarland](https://www.estarland.com/product-description/Nintendo3DS/3DS-OEM-Replacement-Game-Case-by-Nintendo/82309)
photos informed this reconstruction of a perforated white retail case.
Clip curvature and latch details are estimates.

Follow the [Node.js setup](README.md) and run `node tools/build-3ds.mjs`
from `shared/physical-media`. The tool exports `3ds-oem.glb`.
The case has 44,122 triangles and a nominal 135 × 122 × 12 mm envelope.
Keep `case_body` stationary and reduce the Y rotations of `case_spine` and
`case_lid` from π/2 to zero for a flat opening. The `mediaHomeM` field
positions the separate card in metres relative to the tray.
