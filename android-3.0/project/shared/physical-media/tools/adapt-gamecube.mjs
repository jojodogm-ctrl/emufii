import { NodeIO } from '@gltf-transform/core';

const io = new NodeIO(), doc = await io.read('assets/models/cd-disc.glb');
// Retain the hub, clear annulus, edge bevel and original triangulation of the CC0 disc.
// A uniform 2/3 scale would leave a 10 mm hole, too small for the hub.
const src = [7.5, 10.4, 11.6, 17, 21.5, 40, 59.7, 60];
const dst = [7.5, 9.4, 10, 13, 17, 28, 39.7, 40];
function radius(r) {
  const i = Math.max(1, src.findIndex(v => v >= r - .001));
  return dst[i - 1] + (r - src[i - 1]) * (dst[i] - dst[i - 1]) / (src[i] - src[i - 1]);
}
for (const mesh of doc.getRoot().listMeshes()) for (const p of mesh.listPrimitives()) {
  const pos = p.getAttribute('POSITION'), v = [];
  for (let i = 0; i < pos.getCount(); i++) {
    pos.getElement(i, v);
    const r = Math.hypot(v[0], v[1]) * 1000, factor = radius(r) / r;
    pos.setElement(i, [v[0] * factor, v[1] * factor, (v[2] - .000125) * 1.2 / 1.45]);
  }
}
await io.write('assets/models/gc-disc.glb', doc);
