/** Adapt Grab3D's CC0 CD model without remodelling its case or optical disc.
 * Runtime derivatives omit source image maps: Emufii provides per-game artwork.
 * Run: node shared/physical-media/tools/adapt-cd.mjs [--download]
 * No third-party dependencies. Coordinates are metres throughout.
 */
import { readFile, writeFile, mkdir } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { createHash } from 'node:crypto';

const directory = new URL('../assets/models/', import.meta.url);
const sourceFile = new URL('grab3d-cd.source.glb', directory);
const sourceUrl = 'https://grab3d.com/dl/cd/cd.glb';
await mkdir(directory, { recursive: true });
if (process.argv.includes('--download')) {
  const response = await fetch(sourceUrl);
  if (!response.ok) throw new Error(`Source download: HTTP ${response.status}`);
  await writeFile(sourceFile, Buffer.from(await response.arrayBuffer()));
}
const source = await readFile(sourceFile);
if (source.toString('utf8', 0, 4) !== 'glTF' || source.readUInt32LE(4) !== 2) {
  throw new Error('Expected a glTF 2.0 binary');
}
const jsonLength = source.readUInt32LE(12);
const input = JSON.parse(source.toString('utf8', 20, 20 + jsonLength));
const binary = source.subarray(28 + jsonLength);
const sourceSha256 = createHash('sha256').update(source).digest('hex');
const expectedSha256 = 'f5f4379b5a949115e48c243ce02cde7a7dccf628c97d6cd9ab048caeaa6228a6';
if (sourceSha256 !== expectedSha256) throw new Error('Unreviewed upstream asset: SHA-256 differs');

function readAccessor(index) {
  const a = input.accessors[index];
  const view = input.bufferViews[a.bufferView];
  const width = { SCALAR: 1, VEC2: 2, VEC3: 3 }[a.type];
  const bytes = { 5123: 2, 5125: 4, 5126: 4 }[a.componentType];
  if (!width || !bytes || a.sparse) throw new Error('Unsupported source accessor');
  return Array.from({ length: a.count }, (_, i) => Array.from({ length: width }, (_, j) => {
    const offset = (view.byteOffset || 0) + (a.byteOffset || 0) +
      i * (view.byteStride || width * bytes) + j * bytes;
    return a.componentType === 5126 ? binary.readFloatLE(offset) :
      a.componentType === 5123 ? binary.readUInt16LE(offset) : binary.readUInt32LE(offset);
  }));
}

// Weld only for connectivity discovery; preserve original vertices, normals and UVs.
function connectedComponents(positions, indices) {
  const parents = positions.map((_, index) => index);
  const root = i => parents[i] === i ? i : (parents[i] = root(parents[i]));
  const join = (a, b) => { parents[root(a)] = root(b); };
  const verticesByPosition = new Map();
  positions.forEach((p, i) => {
    const key = p.map(v => Math.round(v * 1e6)).join(',');
    if (verticesByPosition.has(key)) join(i, verticesByPosition.get(key));
    else verticesByPosition.set(key, i);
  });
  for (let i = 0; i < indices.length; i += 3) {
    join(indices[i], indices[i + 1]);
    join(indices[i], indices[i + 2]);
  }
  const components = new Map();
  for (let i = 0; i < indices.length; i += 3) {
    const key = root(indices[i]);
    if (!components.has(key)) components.set(key, []);
    components.get(key).push(...indices.slice(i, i + 3));
  }
  return [...components.values()].sort((a, b) => b.length - a.length);
}

const bodyPrimitive = input.meshes[0].primitives[0];
const components = connectedComponents(
  readAccessor(bodyPrimitive.attributes.POSITION), readAccessor(bodyPrimitive.indices).flat());
if (components[0].length !== 2016 * 3 || components[1].length !== 512 * 3 || components.length !== 18) {
  throw new Error('Source topology differs: disc component identification needs review');
}
const mediaIndices = [...components[0], ...components[1]];
const bodyIndices = components.slice(2).flat();
// Cyclic axis permutation is a proper rotation: source XYZ -> target YZX.
// Source is lying flat; target stands upright, with the case front toward +Z.
const axes = ([x, y, z]) => [z, x, y];
const closed = 105 * Math.PI / 180;
const rotateClosed = ([x, y, z]) => [x,
  y * Math.cos(closed) - z * Math.sin(closed),
  y * Math.sin(closed) + z * Math.cos(closed)];
const glassTranslation = input.nodes[1].translation;
const hinge = [-0.0675, 0, 0.0052];
const mediaZ = 0.0066;

function build({ discOnly = false } = {}) {
  // The source combines dark tray and silver disc in one texture atlas. Give
  // their separate runtime meshes independent neutral PBR materials instead.
  // This avoids decoding six 2048px source maps (~96 MiB) on each mobile launch.
  const mediaMaterial = { name: 'optical_media_silver', doubleSided: true,
    pbrMetallicRoughness: { baseColorFactor: [.78, .82, .88, 1], metallicFactor: .92, roughnessFactor: .18 } };
  const materials = discOnly ? [mediaMaterial] : [
    mediaMaterial,
    structuredClone(input.materials[1]),
    { name: 'case_insert_paper', doubleSided: true,
      pbrMetallicRoughness: { baseColorFactor: [.92, .94, .96, 1], metallicFactor: 0, roughnessFactor: .74 } },
    { name: 'case_body_plastic', doubleSided: true,
      pbrMetallicRoughness: { baseColorFactor: [.018, .024, .032, 1], metallicFactor: .05, roughnessFactor: .42 } },
  ];
  const output = {
    asset: { version: '2.0', generator: 'Emufii adapt-cd.mjs; source: Grab3D',
      copyright: 'Grab3D, CC0-1.0; adapted for Emufii' },
    scene: 0, scenes: [{ nodes: [0] }], nodes: [], meshes: [], accessors: [], bufferViews: [],
    buffers: [], materials,
  };
  const chunks = [];
  let size = 0;
  const addView = (bytes, target) => {
    const padding = (4 - size % 4) % 4;
    if (padding) { chunks.push(Buffer.alloc(padding)); size += padding; }
    const view = { buffer: 0, byteOffset: size, byteLength: bytes.length };
    if (target) view.target = target;
    output.bufferViews.push(view);
    chunks.push(bytes); size += bytes.length;
    return output.bufferViews.length - 1;
  };
  function accessor(values, type, indices = false) {
    const data = indices ? new Uint16Array(values.flat()) : new Float32Array(values.flat());
    const a = { bufferView: addView(Buffer.from(data.buffer), indices ? 34963 : 34962),
      componentType: indices ? 5123 : 5126, count: values.length, type };
    if (type === 'VEC3') {
      a.min = [0, 1, 2].map(axis => Math.min(...values.map(v => v[axis])));
      a.max = [0, 1, 2].map(axis => Math.max(...values.map(v => v[axis])));
    }
    output.accessors.push(a);
    return output.accessors.length - 1;
  }
  function mesh(name, primitive, selectedIndices, positionTransform, normalTransform, material = primitive.material) {
    const positions = readAccessor(primitive.attributes.POSITION);
    const normals = readAccessor(primitive.attributes.NORMAL);
    const uvs = readAccessor(primitive.attributes.TEXCOORD_0);
    const selected = selectedIndices || readAccessor(primitive.indices).flat();
    const used = [...new Set(selected)];
    const mapping = new Map(used.map((old, index) => [old, index]));
    const result = { attributes: {
      POSITION: accessor(used.map(i => positionTransform(positions[i])), 'VEC3'),
      NORMAL: accessor(used.map(i => normalTransform(normals[i])), 'VEC3'),
      TEXCOORD_0: accessor(used.map(i => uvs[i]), 'VEC2'),
    }, indices: accessor(selected.map(i => [mapping.get(i)]), 'SCALAR', true), material };
    output.meshes.push({ name, primitives: [result] });
    return output.meshes.length - 1;
  }
  const metadata = {
    license: 'CC0-1.0', source: 'https://grab3d.com/models/electronics/cd/', sourceSha256,
    units: 'metres', axes: 'X right, Y up, Z toward viewer; front is +Z',
    modifications: 'Separated original disc and inner ring; rebased geometry; baked closed lid pose; preserved UVs; omitted high-resolution image maps and substituted neutral PBR materials for mobile memory budget',
  };
  const mediaMesh = mesh('media', bodyPrimitive, mediaIndices,
    p => { const v = axes(p); v[2] -= mediaZ; return v; }, axes);
  if (discOnly) {
    output.nodes.push({ name: 'media', mesh: mediaMesh, extras: {
      ...metadata, diameter: 0.12, thickness: 0.00145,
      note: 'Original Grab3D optical disc, including mirror ring; centered on optical-disc plane',
    } });
  } else {
    const bodyMesh = mesh('case_body', bodyPrimitive, bodyIndices, axes, axes, 3);
    const lidMesh = mesh('case_lid_insert', input.meshes[2].primitives[0], null,
      p => axes(rotateClosed(p)), p => axes(rotateClosed(p)));
    const glassMesh = mesh('case_lid_glass', input.meshes[1].primitives[0], null,
      p => axes(rotateClosed(p.map((v, i) => v + glassTranslation[i]))), p => axes(rotateClosed(p)));
    output.nodes.push(
      { name: 'jewel_case', children: [1, 2, 5], extras: {
        ...metadata, closedBounds: { width: 0.142, height: 0.125, depth: 0.0104 },
        lidPivot: hinge, lidClosedRadians: 0, lidOpenRadians: -closed,
        lidRotationAxis: 'Y', mediaHome: [0, 0, mediaZ],
        frontArtwork: { parent: 'case_lid', center: [0.068, 0, 0.0041], width: 0.1195, height: 0.1195, normal: '+Z' },
      } },
      { name: 'case_body', mesh: bodyMesh },
      { name: 'case_lid', translation: hinge, children: [3, 4] },
      { name: 'case_lid_insert', mesh: lidMesh },
      { name: 'case_lid_glass', mesh: glassMesh },
      { name: 'media', mesh: mediaMesh, translation: [0, 0, mediaZ] },
    );
  }
  const binaryPadding = (4 - size % 4) % 4;
  if (binaryPadding) { chunks.push(Buffer.alloc(binaryPadding)); size += binaryPadding; }
  output.buffers.push({ byteLength: size });
  const rawJson = Buffer.from(JSON.stringify(output));
  const json = Buffer.concat([rawJson, Buffer.alloc((4 - rawJson.length % 4) % 4, 32)]);
  const header = Buffer.alloc(20);
  header.write('glTF'); header.writeUInt32LE(2, 4); header.writeUInt32LE(28 + json.length + size, 8);
  header.writeUInt32LE(json.length, 12); header.writeUInt32LE(0x4e4f534a, 16);
  const binaryHeader = Buffer.alloc(8);
  binaryHeader.writeUInt32LE(size); binaryHeader.writeUInt32LE(0x004e4942, 4);
  return Buffer.concat([header, json, binaryHeader, ...chunks]);
}

for (const [name, options] of [['cd-animated.glb', {}], ['cd-disc.glb', { discOnly: true }]]) {
  const bytes = build(options);
  await writeFile(new URL(name, directory), bytes);
  console.log(`${fileURLToPath(new URL(name, directory))}: ${bytes.length} bytes, SHA-256 ${createHash('sha256').update(bytes).digest('hex')}`);
}
