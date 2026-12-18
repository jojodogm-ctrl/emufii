# Profile frames

Android and desktop package `frames.json` and the PNGs at the top level of this directory. The avatar fills a centered circle with a diameter of 75% of the image width. Each PNG matches the selected artwork in the [gallery](../../mockups/profile-frames/README.md). Keep [the coordinator list](../../coordinator/frames.json) in sync with the catalogue.

The retired frames live in `legacy/`. For those designs, `node build.mjs` writes the Sakura SVG and `node render.mjs` renders the SVGs in `src/` to 512 × 512 PNGs in `legacy/` using Edge.

## Archived motion studies

Each study has one static PNG in the gallery and two animated WebPs, with the suffixes `-a` and `-b`. The gallery loads only the static artwork. The archived WebPs for Vermilion, Kickflip and The Observer contain the complete frame. The others are transparent overlays.

Run `npm ci` here, then `npm run animate` to rebuild the previews. To render a single pair, run `npm run animate -- vermilion`. The Observer lives in the mockup directory. Set `FRAME_OUTPUT` to an existing directory to inspect a render without replacing gallery files.
