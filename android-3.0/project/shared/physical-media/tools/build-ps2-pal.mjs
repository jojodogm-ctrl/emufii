import * as THREE from 'three';
import { mergeGeometries, mergeVertices } from 'three/addons/utils/BufferGeometryUtils.js';
import { writeFile, mkdir } from 'node:fs/promises';
import { createHash } from 'node:crypto';

const destination = new URL('../assets/models/ps2-pal.glb', import.meta.url);
const root = new THREE.Group(); root.name = 'ps2_pal_case';
const body = new THREE.Group(); body.name = 'case_body'; root.add(body);
const spine = new THREE.Group(); spine.name = 'case_spine'; spine.position.set(-67.5, 0, -6.5); root.add(spine);
const lid = new THREE.Group(); lid.name = 'case_lid'; lid.position.set(0, 0, 13); spine.add(lid);
const blue = new THREE.MeshStandardMaterial({ color: '#3555b5', roughness: .48, metalness: 0 }); blue.name = 'ps2_blue_polypropylene';
const polished = new THREE.MeshStandardMaterial({ color: '#3555b5', roughness: .30, metalness: 0 }); polished.name = 'ps2_polished_edges';
const sleeve = new THREE.MeshStandardMaterial({ color: '#f6fbff', roughness: .13, metalness: 0, transparent: true, opacity: .075, side: THREE.DoubleSide, depthWrite: false }); sleeve.name = 'clear_outer_sleeve';
const paper = new THREE.MeshStandardMaterial({ color: '#f4f3ef', roughness: .72, metalness: 0 }); paper.name = 'artwork_paper';
const mediaHome = new THREE.Group(); mediaHome.name = 'media_home'; mediaHome.position.set(0, -27.5, -2.3); root.add(mediaHome);
const solidByParent = new Map();

function add(parent, geometry, material = blue, x = 0, y = 0, z = 0, name) {
  const mesh = new THREE.Mesh(geometry, material); mesh.position.set(x, y, z);
  mesh.name = name || 'moulded_detail'; parent.add(mesh);
  if (!name) {
    if (!solidByParent.has(parent)) solidByParent.set(parent, new Map());
    const groups = solidByParent.get(parent);
    if (!groups.has(material)) groups.set(material, []);
    groups.get(material).push(mesh);
  }
  return mesh;
}

function contour(width, height, radius, x = 0, y = 0) {
  const p = new THREE.Shape(); const left = x - width / 2, right = x + width / 2, bottom = y - height / 2, top = y + height / 2;
  p.moveTo(left + radius, bottom); p.lineTo(right - radius, bottom);
  p.quadraticCurveTo(right, bottom, right, bottom + radius); p.lineTo(right, top - radius);
  p.quadraticCurveTo(right, top, right - radius, top); p.lineTo(left + radius, top);
  p.quadraticCurveTo(left, top, left, top - radius); p.lineTo(left, bottom + radius);
  p.quadraticCurveTo(left, bottom, left + radius, bottom);
  return p;
}

function capsule(x1, y1, x2, y2, radius) {
  const dx = x2 - x1, dy = y2 - y1, angle = Math.atan2(dy, dx);
  const shape = new THREE.Path();
  shape.absarc(x2, y2, radius, angle - Math.PI / 2, angle + Math.PI / 2, false);
  shape.absarc(x1, y1, radius, angle + Math.PI / 2, angle + Math.PI * 1.5, false); shape.closePath();
  return shape;
}

function extrude(shape, thickness, bevel = .15) {
  return new THREE.ExtrudeGeometry(shape, { depth: thickness, bevelEnabled: bevel > 0, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 3, steps: 1, curveSegments: 12 });
}

function block(parent, width, height, depth, x, y, z, radius = .4, material = blue) {
  return add(parent, extrude(contour(width - .2, height - .2, radius), Math.max(.05, depth - .2), .1), material, x, y, z - depth / 2 + .1);
}

function shellPlate(parent, centerX, z, holes = []) {
  const shape = contour(134.6, 189.6, 2.6, centerX);
  shape.holes.push(...holes);
  add(parent, extrude(shape, .8, .2), blue, 0, 0, z);
}

function ringGeometry(inner, outer, thickness, segments = 144) {
  const profile = [[inner, 0], [inner, thickness], [outer, thickness], [outer, 0], [inner, 0]];
  const geometry = new THREE.LatheGeometry(profile.reverse().map(([r, z]) => new THREE.Vector2(r, z)), segments);
  geometry.rotateX(Math.PI / 2); return geometry;
}

function rim(parent, width, height, x, z, thickness, depth, opening = false) {
  const outer = contour(width, height, 2.4, x); outer.holes.push(contour(width - thickness * 2, height - thickness * 2, 1.4, x));
  const geometry = extrude(outer, depth, .15);
  if (opening) {
    const positions = geometry.attributes.position;
    for (let i = 0; i < positions.count; i++) {
      const px = positions.getX(i), py = positions.getY(i);
      if (px > x + width / 2 - thickness - .5 && Math.abs(py) < 57) {
        const dip = Math.pow(Math.sin(Math.PI * (py + 57) / 114), .3);
        positions.setZ(i, positions.getZ(i) * (1 - .59 * dip));
      }
    }
    geometry.computeVertexNormals();
  }
  add(parent, geometry, polished, 0, 0, z);
}

const bodyHoles = [];
const centerOpening = new THREE.Path(); centerOpening.absarc(0, -27.5, 20.1, 0, Math.PI * 2, false); bodyHoles.push(centerOpening);
for (const y of [46, 75]) bodyHoles.push(capsule(-28.5, y - 1.2, -28.5, y + 1.2, 1.1));
for (const y of [39, 84]) bodyHoles.push(contour(4.6, 1.4, .6, 19, y));
shellPlate(body, 0, -6.8, bodyHoles);
rim(body, 134.6, 189.6, 0, -5.8, 1.35, 5.8, true);
rim(body, 131.8, 186.8, 0, -5.8, .6, 4.5, true);

const lidHoles = [contour(23.5, 7, 3, 115, 83), contour(23.5, 7, 3, 115, -83)];
shellPlate(lid, 67.5, -.5, lidHoles);
rim(lid, 133.4, 188.4, 67.5, -6.25, 1.15, 5.9, true);
rim(lid, 130.5, 185.5, 67.5, -4.95, .55, 4.6, true);

for (const [y, sign] of [[83, 1], [-83, -1]]) {
  const profile = new THREE.Shape();
  profile.moveTo(101, -.35); profile.bezierCurveTo(105, -1, 108, -4.4, 114, -4.5);
  profile.bezierCurveTo(119, -4.5, 125, -2.5, 126.5, -1.2); profile.lineTo(126.5, -.3);
  profile.bezierCurveTo(121, -1.1, 119, -3.2, 114, -3.35); profile.bezierCurveTo(108, -3.3, 106, -.2, 101, .5); profile.closePath();
  const geometry = extrude(profile, 6.2, .22);
  geometry.rotateX(Math.PI / 2); geometry.translate(0, y + 3.1, 0);
  add(lid, geometry, polished);
  for (const dx of [0, 2.7]) block(lid, 1.15, 3.5, 1.3, 102 + dx, y - sign * .8, -1.15, .3);
}

function cardCorner(x, y, sx, sy) {
  const shape = new THREE.Shape();
  shape.moveTo(0, sy * 13.5); shape.lineTo(0, sy * 2.8);
  shape.quadraticCurveTo(0, 0, sx * 2.8, 0); shape.lineTo(sx * 13, 0);
  shape.lineTo(sx * 13, sy * 1.1); shape.lineTo(sx * 2.9, sy * 1.1);
  shape.quadraticCurveTo(sx * 1.1, sy * 1.1, sx * 1.1, sy * 2.9);
  shape.lineTo(sx * 1.1, sy * 13.5); shape.closePath();
  add(body, extrude(shape, 4.3, .23), polished, x, y, -5.5);
  block(body, 9.6, 1.8, .8, x + sx * 7.3, y + sy * .6, -1.1, .4, polished);
}
cardCorner(-28.5, 83.5, 1, -1); cardCorner(28.5, 83.5, -1, -1);
cardCorner(-28.5, 40, 1, 1); cardCorner(28.5, 40, -1, 1);
for (const y of [46, 75]) {
  block(body, 2.3, 5.8, 3.8, -28.5, y, -3.7, .4, polished);
  block(body, 3.9, 2.1, 1.4, -29.2, y, -1.5, .35, polished);
}

// The photographed Amaray hub has three flexing arms and six through-slots.
const hubShape = new THREE.Shape(); hubShape.absarc(0, 0, 20.2, 0, Math.PI * 2, false);
for (let arm = 0; arm < 3; arm++) {
  const angle = -Math.PI / 2 + arm * Math.PI * 2 / 3;
  for (const side of [-1, 1]) {
    const tangent = side * 5.7;
    const point = radius => [Math.cos(angle) * radius - Math.sin(angle) * tangent, Math.sin(angle) * radius + Math.cos(angle) * tangent];
    const [x1, y1] = point(5.2), [x2, y2] = point(17.4);
    hubShape.holes.push(capsule(x1, y1, x2, y2, .56));
  }
}
function refineSurface(geometry, maximumEdge) {
  const values = { position: [], normal: [], uv: [] }; const source = geometry.index ? geometry.toNonIndexed() : geometry;
  function split(vertices, depth = 0) {
    const lengths = vertices.map((v, i) => v.position.reduce((sum, n, axis) => sum + (n - vertices[(i + 1) % 3].position[axis]) ** 2, 0));
    const longest = Math.max(...lengths); const edge = lengths.indexOf(longest);
    if (depth < 9 && longest > maximumEdge ** 2) {
      const next = (edge + 1) % 3, other = (edge + 2) % 3;
      const middle = Object.fromEntries(Object.keys(values).map(key => [key, vertices[edge][key].map((v, i) => (v + vertices[next][key][i]) / 2)]));
      split([vertices[edge], middle, vertices[other]], depth + 1); split([middle, vertices[next], vertices[other]], depth + 1);
    } else for (const vertex of vertices) for (const key of Object.keys(values)) values[key].push(...vertex[key]);
  }
  for (let i = 0; i < source.attributes.position.count; i += 3) {
    split([0, 1, 2].map(offset => Object.fromEntries(Object.keys(values).map(key => {
      const attribute = source.attributes[key]; return [key, Array.from(attribute.array.slice((i + offset) * attribute.itemSize, (i + offset + 1) * attribute.itemSize))];
    }))));
  }
  const result = new THREE.BufferGeometry();
  for (const key of Object.keys(values)) result.setAttribute(key, new THREE.Float32BufferAttribute(values[key], key === 'uv' ? 2 : 3));
  return mergeVertices(result, .00001);
}
const flexure = refineSurface(extrude(hubShape, .8, .08), 3.5);
const flexPositions = flexure.attributes.position;
for (let i = 0; i < flexPositions.count; i++) {
  const x = flexPositions.getX(i), y = flexPositions.getY(i); let amount = 0;
  for (let arm = 0; arm < 3; arm++) {
    const angle = -Math.PI / 2 + arm * Math.PI * 2 / 3;
    const along = x * Math.cos(angle) + y * Math.sin(angle), across = -x * Math.sin(angle) + y * Math.cos(angle);
    if (Math.abs(across) < 5.2 && along > -3.5) amount = Math.max(amount, THREE.MathUtils.smoothstep(18 - along, 0, 12));
  }
  flexPositions.setZ(i, flexPositions.getZ(i) + amount * 2.1);
}
flexure.computeVertexNormals(); add(body, flexure, blue, 0, -27.5, -6.8, 'hub_three_arm_flexure');
const pushTriangle = new THREE.Shape(); pushTriangle.moveTo(0, 6.7); pushTriangle.lineTo(-5.8, -3.35); pushTriangle.lineTo(5.8, -3.35); pushTriangle.closePath();
add(body, extrude(pushTriangle, .5, .25), polished, 0, -27.5, -2.85, 'hub_push_triangle');

for (let arm = 0; arm < 3; arm++) {
  const angle = -Math.PI / 2 + arm * Math.PI * 2 / 3;
  const profile = [[6.8, 0], [6.9, 2], [7.7, 2.45], [8, 2], [7.4, 1.4], [7.4, 0], [6.8, 0]];
  const geometry = new THREE.LatheGeometry(profile.reverse().map(([r, z]) => new THREE.Vector2(r, z)), 28, angle + .33, 1.42);
  geometry.rotateX(Math.PI / 2);
  add(body, geometry, polished, 0, -27.5, -3.5);
}

function mouldedDiscRim() {
  const profile = [[59.9, 0], [59.9, .6], [60.6, 1.55], [61.2, 2.7], [61.8, 2.8], [62.3, 2.2], [63, .6], [64, .1]];
  const vertices = [], indices = [], uvs = []; const segments = 240;
  for (let i = 0; i <= segments; i++) {
    const angle = i / segments * Math.PI * 2;
    const relief = Math.pow(Math.max(0, Math.cos(4 * angle - Math.PI)), 12);
    for (let j = 0; j < profile.length; j++) {
      const [r, z] = profile[j];
      vertices.push(r * Math.cos(angle), r * Math.sin(angle), z * (1 - relief * .68)); uvs.push(i / segments, j / (profile.length - 1));
      if (i < segments && j < profile.length - 1) {
        const a = i * profile.length + j, b = a + profile.length;
        indices.push(a, a + 1, b, b, a + 1, b + 1);
      }
    }
  }
  const g = new THREE.BufferGeometry(); g.setAttribute('position', new THREE.Float32BufferAttribute(vertices, 3));
  g.setAttribute('uv', new THREE.Float32BufferAttribute(uvs, 2)); g.setIndex(indices); g.computeVertexNormals(); return g;
}
add(body, mouldedDiscRim(), polished, 0, -27.5, -5.8, 'disc_recess_four_finger_reliefs');
add(body, ringGeometry(57.9, 58.45, .42), polished, 0, -27.5, -5.7);
add(body, ringGeometry(20, 20.3, .14), polished, 0, -27.5, -5.77);

for (const y of [-64, 64]) {
  block(body, 1.3, 8.2, 4.8, 64.2, y, -2.9, .5, polished);
  block(body, 2.6, 5.4, 1.1, 63.75, y, -.65, .45, polished);
  for (const offset of [-6, 6]) block(body, 2.5, 1.25, 2.2, 64.8, y + offset, -3.6, .4);
  const socket = contour(2.6, 9, .7, 132, y); socket.holes.push(contour(1.2, 6.5, .5, 132, y));
  add(lid, extrude(socket, 2.1, .12), polished, 0, 0, -5.2);
}
for (const y of [-91.5, 91.5]) {
  const pin = new THREE.CylinderGeometry(.95, 1.1, 1.8, 20); pin.rotateX(Math.PI / 2);
  add(body, pin, polished, 63.8, y, -4.7);
  for (const x of [-20, 20]) block(body, .8, 2.7, 2.1, x, y, -4.5, .2);
}

block(spine, .8, 188, 12, -.25, 0, 6.5, .25);
for (const z of [.45, 12.55]) {
  block(spine, .62, 186.8, .72, .18, 0, z, .2, polished);
  block(spine, .26, 183, .26, .55, 0, z, .1, polished);
}
for (const y of [-93, 93]) block(spine, 1.3, 1.4, 12.1, -.1, y, 6.5, .3, polished);

function artwork(parent, name, width, height, x, y, z, rotateY = 0) {
  const mesh = add(parent, new THREE.PlaneGeometry(width, height), paper, x, y, z, name); mesh.rotation.y = rotateY;
  mesh.userData = { artworkSlot: name.slice(8), uv: 'full image, upright, v=1 top', replaceMaterial: true }; return mesh;
}
artwork(lid, 'artwork_front', 128, 182, 67.5, 0, .56);
artwork(body, 'artwork_back', 128, 182, 0, 0, -7.08, Math.PI);
artwork(spine, 'artwork_spine', 12.5, 182, -.72, 0, 6.5, -Math.PI / 2);
for (const [parent, x, z, flip, name] of [[lid, 67.5, .72, false, 'sleeve_front'], [body, 0, -7.24, true, 'sleeve_back']]) {
  const sheet = add(parent, new THREE.PlaneGeometry(131.5, 185.5, 12, 18), sleeve, x, 0, z, name);
  if (flip) sheet.rotation.y = Math.PI;
  const pos = sheet.geometry.attributes.position;
  for (let i = 0; i < pos.count; i++) {
    const edge = Math.pow(Math.abs(pos.getX(i)) / 65.75, 12);
    pos.setZ(i, .11 * (1 - edge) + .015 * Math.sin(pos.getY(i) * .3));
  }
  sheet.geometry.computeVertexNormals();
  for (const side of [-1, 1]) {
    const seam = add(parent, new THREE.PlaneGeometry(.45, 185), sleeve, x + side * 65.3, 0, z + (flip ? -.03 : .03), `${name}_weld_${side}`);
    if (flip) seam.rotation.y = Math.PI;
  }
}
const spineSleeve = add(spine, new THREE.PlaneGeometry(12.6, 185.5), sleeve, -.87, 0, 6.5, 'sleeve_spine'); spineSleeve.rotation.y = -Math.PI / 2;

for (const [parent, materials] of solidByParent) for (const [material, meshes] of materials) {
  const geometries = meshes.map(mesh => { mesh.updateMatrix(); const g = mesh.geometry.clone(); g.applyMatrix4(mesh.matrix); return g.index ? g.toNonIndexed() : g; });
  const combined = mergeGeometries(geometries); combined.deleteAttribute('uv');
  for (const mesh of meshes) { parent.remove(mesh); mesh.geometry.dispose(); }
  const mesh = new THREE.Mesh(combined, material); mesh.name = `${parent.name}_${material === polished ? 'edge_moulding' : 'shell'}`; parent.add(mesh);
  for (const geometry of geometries) geometry.dispose();
}

root.userData = {
  license: 'AGPL-3.0-or-later', reconstruction: 'Photo-referenced PS2 PAL blue Amaray-style case; not factory CAD',
  units: 'metres', axes: 'X right, Y up, Z toward cover front',
  closedBounds: { width: .135, height: .190, depth: .014 },
  reference: 'https://www.ebay.co.uk/itm/147353558446',
  referencePhoto: 'https://i.ebayimg.com/images/g/Ro8AAeSw65JqIuM6/s-l1600.webp',
  dimensionsSource: 'https://www.mediareplication.co.uk/products/playstation-ps2-replacement-game-case-blue',
  lidPivot: [-.0675, 0, .0065], spinePivot: [-.0675, 0, -.0065],
  articulation: { spine: 'case_spine', lid: 'case_lid', axis: 'Y', openRadians: -2.85, spineWeight: .5, lidWeight: .5 },
  mediaHome: [0, -.0275, -.0023], mediaDiameter: .12,
  artwork: { front: 'artwork_front', back: 'artwork_back', spine: 'artwork_spine' },
  detailPolicy: 'Through-slots, moulded lips, four memory-card corners, two booklet clips and paired live-hinge seams use geometry. Unmeasured microdimensions are estimates. Mold stamps and logos are deliberately omitted.',
};

const output = { asset: { version: '2.0', generator: 'Emufii build-ps2-pal.mjs', copyright: 'Emufii contributors; original reference-based reconstruction, AGPL-3.0-or-later' }, scene: 0, scenes: [{ nodes: [0] }], nodes: [], meshes: [], materials: [], accessors: [], bufferViews: [], buffers: [] };
const chunks = []; let byteLength = 0; let triangles = 0;
function accessor(array, itemSize, index = false) {
  const padding = (4 - byteLength % 4) % 4; if (padding) { chunks.push(Buffer.alloc(padding)); byteLength += padding; }
  const values = index ? new Uint32Array(array) : new Float32Array(array); const bytes = Buffer.from(values.buffer);
  const bufferView = output.bufferViews.length; output.bufferViews.push({ buffer: 0, byteOffset: byteLength, byteLength: bytes.length, target: index ? 34963 : 34962 }); chunks.push(bytes); byteLength += bytes.length;
  const result = { bufferView, componentType: index ? 5125 : 5126, count: array.length / itemSize, type: { 1: 'SCALAR', 2: 'VEC2', 3: 'VEC3' }[itemSize] };
  if (itemSize === 3) {
    result.min = [Infinity, Infinity, Infinity]; result.max = [-Infinity, -Infinity, -Infinity];
    for (let i = 0; i < array.length; i++) { const axis = i % 3; result.min[axis] = Math.min(result.min[axis], array[i]); result.max[axis] = Math.max(result.max[axis], array[i]); }
  }
  output.accessors.push(result); return output.accessors.length - 1;
}
const materialIndices = new Map();
function materialIndex(material) {
  if (materialIndices.has(material)) return materialIndices.get(material);
  const value = { name: material.name, pbrMetallicRoughness: { baseColorFactor: [...material.color.toArray(), material.opacity], roughnessFactor: material.roughness, metallicFactor: material.metalness }, doubleSided: material.side === THREE.DoubleSide };
  if (material.transparent) value.alphaMode = 'BLEND';
  const index = output.materials.length; output.materials.push(value); materialIndices.set(material, index); return index;
}
function serialize(object) {
  const index = output.nodes.length; const node = { name: object.name }; output.nodes.push(node);
  if (object.position.lengthSq()) node.translation = object.position.toArray().map(v => v / 1000);
  if (object.quaternion.angleTo(new THREE.Quaternion()) > 1e-8) node.rotation = object.quaternion.toArray();
  if (Object.keys(object.userData).length) node.extras = object.userData;
  if (object.isMesh) {
    const geometry = mergeVertices(object.geometry, .00001); const positions = Float32Array.from(geometry.attributes.position.array, value => value / 1000);
    if (![...positions, ...geometry.attributes.normal.array].every(Number.isFinite)) throw new Error(`Non-finite geometry: ${object.name}`);
    const primitive = { attributes: { POSITION: accessor(positions, 3), NORMAL: accessor(geometry.attributes.normal.array, 3) }, material: materialIndex(object.material) };
    if (geometry.attributes.uv) primitive.attributes.TEXCOORD_0 = accessor(geometry.attributes.uv.array, 2);
    if (geometry.index) primitive.indices = accessor(geometry.index.array, 1, true);
    triangles += (geometry.index?.count || geometry.attributes.position.count) / 3;
    node.mesh = output.meshes.length; output.meshes.push({ name: object.name, primitives: [primitive] });
  }
  if (object.children.length) node.children = object.children.map(serialize);
  return index;
}
serialize(root);
const tail = (4 - byteLength % 4) % 4; if (tail) { chunks.push(Buffer.alloc(tail)); byteLength += tail; }
output.buffers.push({ byteLength }); output.extras = { triangles, referenceVerified: '2026-10-29', photographicMicrodimensions: 'estimated, not metrology' };
const raw = Buffer.from(JSON.stringify(output)); const json = Buffer.concat([raw, Buffer.alloc((4 - raw.length % 4) % 4, 32)]);
const header = Buffer.alloc(20); header.write('glTF'); header.writeUInt32LE(2, 4); header.writeUInt32LE(28 + json.length + byteLength, 8); header.writeUInt32LE(json.length, 12); header.writeUInt32LE(0x4e4f534a, 16);
const binaryHeader = Buffer.alloc(8); binaryHeader.writeUInt32LE(byteLength); binaryHeader.writeUInt32LE(0x004e4942, 4);
const bytes = Buffer.concat([header, json, binaryHeader, ...chunks]);
await mkdir(new URL('../assets/models/', import.meta.url), { recursive: true }); await writeFile(destination, bytes);
console.log(JSON.stringify({ file: destination.pathname, bytes: bytes.length, triangles, meshes: output.meshes.length, sha256: createHash('sha256').update(bytes).digest('hex') }, null, 2));
