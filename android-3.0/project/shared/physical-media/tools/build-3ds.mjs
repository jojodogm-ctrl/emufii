/** Nintendo 3DS OEM perforated case. Photo-referenced reconstruction, not factory CAD.
 * See assets/models/3ds-reference.md. Coordinates below are millimetres.
 * node tools/build-3ds.mjs
 */
import * as T from 'three';
import { mergeGeometries, mergeVertices } from 'three/addons/utils/BufferGeometryUtils.js';
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js';
import { writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';

const output = new URL('../assets/models/', import.meta.url);
const root = new T.Group(); root.name = 'nintendo_3ds_case';
const body = new T.Group(); body.name = 'case_body'; root.add(body);
const spine = new T.Group(); spine.name = 'case_spine'; spine.position.x = -67.5; spine.rotation.y = Math.PI / 2; root.add(spine);
const lid = new T.Group(); lid.name = 'case_lid'; lid.position.x = -12; lid.rotation.y = Math.PI / 2; spine.add(lid);
const plastic = new T.MeshStandardMaterial({ color: 0xffffff, roughness: .33, metalness: 0 }); plastic.name = 'white_polypropylene';
// The retail case is bright white: toned down with the other plastics over a dark library, it read as grey.
plastic.userData.keepWhite = true;
const detail = plastic.clone(); detail.roughness = .42; detail.name = 'moulded_relief';
const sleeve = new T.MeshPhysicalMaterial({ color: 0xffffff, roughness: .13, transparent: true, opacity: .065,
  depthWrite: false, side: T.DoubleSide, clearcoat: 1, clearcoatRoughness: .1 }); sleeve.name = 'clear_outer_sleeve';
const buckets = new Map();
function shape(w, h, r = 1, x = 0, y = 0, Type = T.Shape) {
  const a = x - w / 2, b = y - h / 2, p = new Type(); r = Math.min(r, w / 2, h / 2);
  p.moveTo(a + r, b); p.lineTo(a + w - r, b); p.quadraticCurveTo(a + w, b, a + w, b + r);
  p.lineTo(a + w, b + h - r); p.quadraticCurveTo(a + w, b + h, a + w - r, b + h);
  p.lineTo(a + r, b + h); p.quadraticCurveTo(a, b + h, a, b + h - r);
  p.lineTo(a, b + r); p.quadraticCurveTo(a, b, a + r, b); p.closePath(); return p;
}
function extrude(p, depth, bevel = .12) {
  return new T.ExtrudeGeometry(p, { depth, steps: 1, curveSegments: 5,
    bevelEnabled: bevel > 0, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 1 });
}
function add(parent, name, geometry, x = 0, y = 0, z = 0, material = plastic, rotation = 0) {
  geometry.applyMatrix4(new T.Matrix4().makeRotationZ(rotation).setPosition(x, y, z));
  if (geometry.index) geometry = geometry.toNonIndexed();
  geometry.deleteAttribute('uv');
  const key = `${parent.name}:${material.name}`;
  if (!buckets.has(key)) buckets.set(key, { parent, material, parts: [], names: [] });
  buckets.get(key).parts.push(geometry); buckets.get(key).names.push(name);
}
function slab(parent, name, w, h, d, x, y, z, r = .5, mat = plastic) {
  add(parent, name, extrude(shape(w, h, r), d, Math.min(.12, d / 3)), x, y, z, mat);
}
function frame(parent, name, w, h, thick, depth, x, y, z, r = 1.5, mat = plastic) {
  const p = shape(w, h, r); p.holes.push(shape(w - 2 * thick, h - 2 * thick, Math.max(.3, r - thick), 0, 0, T.Path));
  add(parent, name, extrude(p, depth, .09), x, y, z, mat);
}
function line(parent, name, points, thickness, depth, z, mat = plastic) {
  // One continuous rib contour, not overlapping capped segments. Coplanar caps
  // produced dark speckles at the stepped latch joins in the Blender audit.
  const vertices = points.map(([x, y]) => new T.Vector2(x, y));
  const normals = vertices.slice(1).map((p, i) => {
    const d = p.clone().sub(vertices[i]).normalize(); return new T.Vector2(-d.y, d.x);
  });
  const left = [], right = [];
  for (let i = 0; i < vertices.length; i++) {
    const before = normals[Math.max(0, i - 1)], after = normals[Math.min(normals.length - 1, i)];
    const offset = before.clone().add(after).normalize();
    offset.multiplyScalar(thickness / (2 * offset.dot(after)));
    left.push(vertices[i].clone().add(offset)); right.push(vertices[i].clone().sub(offset));
  }
  add(parent, name, extrude(new T.Shape([...left, ...right.reverse()]), depth, .07), 0, 0, z, mat);
}
function poly(points) { const p = new T.Shape(); p.moveTo(...points[0]); for (const v of points.slice(1)) p.lineTo(...v); p.closePath(); return p; }
function manualClipOutline(Type = T.Shape) {
  // Broad, rounded shoulder at the root and a narrower inward-facing tongue.
  // The reference silhouette is chiefly made by its curved height, not posts.
  const p = new Type();
  p.moveTo(-12, -5.2);
  p.bezierCurveTo(-9.2, -5.2, -9.1, -7.4, -5.7, -7.4);
  p.bezierCurveTo(-2.0, -7.4, -1.5, -4.8, 2.3, -4.8);
  p.lineTo(10.1, -4.8); p.quadraticCurveTo(11.4, -4.8, 11.4, -3.5);
  p.lineTo(11.4, 3.5); p.quadraticCurveTo(11.4, 4.8, 10.1, 4.8);
  p.lineTo(2.3, 4.8);
  p.bezierCurveTo(-1.5, 4.8, -2.0, 7.4, -5.7, 7.4);
  p.bezierCurveTo(-9.1, 7.4, -9.2, 5.2, -12, 5.2);
  p.closePath(); return p;
}
function manualClipOpening() {
  const p = new T.Path();
  p.moveTo(-9.3, -3.1);
  p.bezierCurveTo(-7.7, -3.1, -7.8, -5.2, -5.6, -5.2);
  p.bezierCurveTo(-3.2, -5.2, -3.0, -2.7, .7, -2.7);
  p.lineTo(8.6, -2.7); p.quadraticCurveTo(9.2, -2.7, 9.2, -2.1);
  p.lineTo(9.2, 2.1); p.quadraticCurveTo(9.2, 2.7, 8.6, 2.7);
  p.lineTo(.7, 2.7);
  p.bezierCurveTo(-3.0, 2.7, -3.2, 5.2, -5.6, 5.2);
  p.bezierCurveTo(-7.8, 5.2, -7.7, 3.1, -9.3, 3.1);
  p.closePath(); return p;
}
function springHeight(x) {
  const smooth = t => { t = T.MathUtils.clamp(t, 0, 1); return t * t * (3 - 2 * t); };
  if (x < -5.7) return .86 + 3.35 * smooth((x + 12) / 6.3);
  if (x < 5.8) return 4.21 - 2.45 * smooth((x + 5.7) / 11.5);
  return 1.76 + 1.02 * smooth((x - 5.8) / 5.6);
}
function subdivideSpring(input) {
  const source = input.attributes.position, normal = input.attributes.normal;
  const points = [], normals = [];
  function split(a, b, c) {
    const triangle = [a, b, c];
    const length = triangle.map((v, i) => {
      const next = triangle[(i + 1) % 3]; return (v[0] - next[0]) ** 2 + (v[1] - next[1]) ** 2 + (v[2] - next[2]) ** 2;
    });
    const longest = Math.max(...length);
    if (longest <= 1.25 ** 2) {
      for (const v of triangle) { points.push(...v.slice(0, 3)); normals.push(...v.slice(3)); }
      return;
    }
    const edge = length.indexOf(longest), p = triangle[edge], q = triangle[(edge + 1) % 3], r = triangle[(edge + 2) % 3];
    const middle = p.map((value, i) => (value + q[i]) / 2);
    split(p, middle, r); split(middle, q, r);
  }
  for (let i = 0; i < source.count; i += 3) {
    split(...[i, i + 1, i + 2].map(j => [source.getX(j), source.getY(j), source.getZ(j), normal.getX(j), normal.getY(j), normal.getZ(j)]));
  }
  input.dispose();
  const result = new T.BufferGeometry();
  result.setAttribute('position', new T.Float32BufferAttribute(points, 3));
  result.setAttribute('normal', new T.Float32BufferAttribute(normals, 3));
  return result;
}
function manualSpring() {
  const outline = manualClipOutline(); outline.holes.push(manualClipOpening());
  // Subdivide cap triangles as well as contour edges before bending. Smooth
  // normals alone cannot turn a long, flat polygon into the reference's arch.
  const g = subdivideSpring(new T.ExtrudeGeometry(outline, { depth: .65, steps: 1, curveSegments: 18,
    bevelEnabled: true, bevelSize: .18, bevelThickness: .12, bevelSegments: 2 }));
  const positions = g.attributes.position, normals = g.attributes.normal;
  for (let i = 0; i < positions.count; i++) {
    const x = positions.getX(i), slope = (springHeight(x + .01) - springHeight(x - .01)) / .02;
    positions.setZ(i, positions.getZ(i) + springHeight(x));
    // Inverse-transpose of the curved-height deformation, preserving smooth
    // highlight flow along the real spring instead of faceting the arch.
    const normal = new T.Vector3(normals.getX(i) - slope * normals.getZ(i), normals.getY(i), normals.getZ(i)).normalize();
    normals.setXYZ(i, normal.x, normal.y, normal.z);
  }
  return g;
}

// The OEM case has actual openings through the moulding: twelve in the lid,
// eight in the tray, plus its two retaining-clip windows. These are not decals.
for (const [part, cx] of [[body, 0], [lid, -67.5]]) {
  const panel = shape(134.2, 121.2, 3.6, cx, 0);
  for (let row = 0; row < 4; row++) for (let col = 0; col < 3; col++) {
    if (part === body && row >= 2 && col >= 1) continue;
    panel.holes.push(shape(13.2, 16.0, 2.0, cx + (col - 1) * 25.1, 39.9 - row * 26.2, T.Path));
  }
  // Thin U-shaped booklet springs grow from the outer rim of the left panel.
  if (part === lid) for (const y of [-39, 39]) {
    const cut = new T.Path(manualClipOutline().getPoints(18).map(p => new T.Vector2(cx - 48 + p.x * .91, y + p.y * .94)));
    panel.holes.push(cut);
  }
  add(part, 'perforated_moulded_panel', extrude(panel, .86, .13));
  // Half-height outer wall with a second, narrower mating lip, rounded corners.
  frame(part, 'outer_rounded_case_wall', 134.2, 121.2, 1.05, 5.04, cx, 0, .85, 3.6);
  // The tray tongue slips inside the lid wall. Stagger the two inner rails
  // radially so they can overlap without two coincident faces at closure.
  const lipInset = part === body ? 0 : 1.5;
  frame(part, 'mating_lip_shoulder', 132.6, 119.6, 1.3 + lipInset / 2, .25, cx, 0, 4.98, 2.6);
  frame(part, 'inner_mating_lip', 130.6 - lipInset, 117.6 - lipInset, .52, 1.13, cx, 0, 5.15, 2.2);
  // Breaks in this rim clear the two flexures at the hinge end.
  for (const y of [-56.4, 56.4]) {
    const x = cx + (part === body ? -64.5 : 64.5);
    slab(part, 'hinge_end_stop', 3.3, 4.6, 4.0, x, y, 1, .65);
  }
  for (const x of [-51.4, 51.4]) for (const y of [-1, 1]) {
    const g = extrude(poly([[0, 0], [1.05, 0], [.65, 4.2], [0, 4.2]]), 2.9, .08);
    add(part, 'perimeter_reinforcement_web', g, cx + x, y * 54.1, 1, plastic, y < 0 ? Math.PI : 0);
  }
  // Sleeve left and right heat welds, and open ends; the dynamic cover sits inside.
  add(part, 'external_clear_sleeve', new T.PlaneGeometry(131, 117.5), cx, 0, -.44, sleeve);
  for (const side of [-1, 1]) slab(part, 'sleeve_heat_weld', .45, 116.8, .12, cx + side * 65.1, 0, -.52, .18, sleeve);
}
// The spine is a third moving panel, joined by two thin polypropylene flexures.
slab(spine, 'spine_flat_web', 10.4, 119.8, .65, -6, 0, 0, 1.5);
for (const x of [-11.65, -.35]) slab(spine, 'full_height_living_hinge', .7, 115.8, .28, x, 0, -.04, .24);
for (const y of [-58.1, 58.1]) slab(spine, 'spine_end_bridge', 11.5, 3, 1.55, -6, y, .1, .8);
add(spine, 'spine_clear_sleeve', new T.PlaneGeometry(11.6, 117.5), -6, 0, -.44, sleeve);

// Two cantilevered, bowed manual ears from the user's close-up reference.
// Both are continuous thin mouldings rooted in the panel: no rectangular posts.
for (const y of [-39, 39]) {
  add(lid, 'booklet_curved_spring_ear', manualSpring(), -115.5, y, 0);
}

// Cartridge opening is below centre, to the right. Its retaining cradle has an
// L-key for the 3DS anti-DS insertion tab and large opposing thumb recesses.
const cardX = 11.3, cardY = -25.4;
// The footprint has a solid moulded recess under the card, shallow enough to show its lip.
slab(body, 'card_well_floor', 36.5, 39.4, .6, cardX, cardY, .85, 1.5);
// Four independently curved rails avoid an invalid overlapping-hole triangulation.
for (const y of [-1, 1]) {
  slab(body, 'card_retaining_top_bottom_rail', 42.8, 4.0, 3.0, cardX, cardY + y * 21.3, 1.3, 1.4);
}
for (const side of [-1, 1]) for (const y of [-1, 1]) {
  slab(body, 'card_side_rail', 4, 11.6, 2.8, cardX + side * 20.1, cardY + y * 14.6, 1.3, 1.1);
  slab(body, 'card_corner_retention_hook', 4.6, 4.0, .9, cardX + side * 17.7, cardY + y * 16.4, 4.1, .7);
}
// The projecting right shoulder matches the cartridge's anti-DS key.
slab(body, '3ds_key_shoulder_stop', 7.2, 2.0, 2.82, cardX + 17.2, cardY + 16.8, 1.3, .5);
for (const side of [-1, 1]) {
  const a = side > 0 ? Math.PI / 2 : -Math.PI / 2;
  const path = new T.Shape(); path.absarc(0, 0, 8.4, a, a + Math.PI, false);
  path.absarc(0, 0, 7.2, a + Math.PI, a, true); path.closePath();
  add(body, 'thumb_release_crescent', extrude(path, .75, .08), cardX + side * 20.7, cardY, 1.15);
}
// Shallow sunken identification panels on the inner shell.
for (const y of [-40, 40]) frame(body, 'outer_identification_recess', 15.5, 19.3, .38, .10, 49.2, y, .9, 2.0, detail);

// Outer-edge locking architecture: two long stepped ribs, paired snap hooks,
// matching receiver loops and a centrally recessed finger grip.
for (const y of [-45, 45]) {
  line(body, 'stepped_latch_support', [[62, y - 13], [57, y - 13], [57, y - 4], [60, y - 4], [60, y + 4], [57, y + 4], [57, y + 13], [62, y + 13]], .9, 3.4, .9);
  slab(body, 'snap_hook_upright', 1.8, 6.1, 4.2, 62.5, y, .9, .5);
  slab(body, 'snap_hook_lip', 3.0, 5.5, .8, 61.7, y, 4.5, .45);
  frame(lid, 'snap_receiver_loop', 5.1, 8.6, .95, 3.4, -131.1, y, .9, .7);
  for (const dy of [-10.5, 10.5]) slab(body, 'latch_strengthening_web', 5.2, .9, 2.8, 61, y + dy, .9, .3);
}
for (const y of [-20, 20]) slab(body, 'finger_grip_stop', 3, 1.0, 3.3, 63.1, y, 1, .3);

// Mould parting line is a geometric seam around the outer edge, not an outline shader.
for (const [part, cx] of [[body, 0], [lid, -67.5]]) frame(part, 'mould_parting_line', 134.0, 121, .22, .14, cx, 0, 2.8, 3.5, detail);

let triangles = 0;
for (const { parent, material, parts, names } of buckets.values()) {
  const merged = mergeGeometries(parts, false); const geometry = mergeVertices(merged, 1e-6);
  geometry.scale(.001, .001, .001); triangles += geometry.index.count / 3;
  const mesh = new T.Mesh(geometry, material); mesh.name = `${parent.name}_${material.name}`;
  mesh.userData.features = [...new Set(names)]; parent.add(mesh);
}
spine.position.multiplyScalar(.001); lid.position.multiplyScalar(.001);
root.userData = {
  provenance: 'Photo-referenced reconstruction of the perforated OEM 3DS case; not manufacturer CAD or a measured scan.',
  reference: 'https://www.panmer.com/products/nintendo-3ds-official-replacement-game-case-1-5-10',
  secondaryReference: 'https://www.estarland.com/product-description/Nintendo3DS/3DS-OEM-Replacement-Game-Case-by-Nintendo/82309',
  manualClipReference: 'User-provided close-up, 2026-10-29; references/3ds-manual-clip-user-reference.png',
  manualClipConstruction: 'Continuous thin curved spring ears; arched root, descending neck, upturned free tip and matching through-cutout. Height inferred from the reference view.',
  dimensionsMm: { width: 135, height: 122, depth: 12 }, estimatedFeatureToleranceMm: 1.5,
  mediaHomeM: [cardX / 1000, cardY / 1000, .0038],
  frontPlane: { parent: 'case_lid', center: [-.0675, 0, -.00024], size: [.129, .116], normal: '-Z' },
  backPlane: { parent: 'case_body', center: [0, 0, -.00024], size: [.129, .116], normal: '-Z' },
  spinePlane: { parent: 'case_spine', center: [-.006, 0, -.00024], size: [.0108, .116], normal: '-Z' },
  closedAngles: { case_spine: Math.PI / 2, case_lid: Math.PI / 2 }, flatOpenAngles: { case_spine: 0, case_lid: 0 },
  triangles,
};
globalThis.FileReader ??= class { readAsArrayBuffer(blob) { blob.arrayBuffer().then(result => { this.result = result; this.onloadend?.(); }); } };
const data = Buffer.from(await new GLTFExporter().parseAsync(root, { binary: true }));
await writeFile(new URL('3ds-oem.glb', output), data);
console.log(JSON.stringify({ file: '3ds-oem.glb', bytes: data.length, triangles, sha256: createHash('sha256').update(data).digest('hex') }));
