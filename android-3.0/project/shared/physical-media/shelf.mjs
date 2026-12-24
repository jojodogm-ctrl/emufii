import fs from 'node:fs/promises';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';
import { retailSizes } from './src/retail-formats.js';
import { caseShellMaterials } from './src/shell-colors.js';
import { Document, MathUtils, NodeIO } from '@gltf-transform/core';
import { dedup, flatten, join, prune } from '@gltf-transform/functions';
import { KHRMaterialsUnlit } from '@gltf-transform/extensions';

const root = path.dirname(fileURLToPath(import.meta.url));

// The library carousel shows each case closed, a few hundred pixels tall, a dozen at a time.
const cases = {
  nes: 'nes-carton', snes: 'snes-carton', n64: 'n64-carton', gb: 'gb-carton', gba: 'gba-carton',
  gamecube: 'gc-retail', wii: 'wii-retail', wiiu: 'wiiu-retail', psp: 'psp-retail',
  switch: 'switch-retail', ps2: 'ps2-pal', ds: 'ds-eu', three_ds: '3ds-oem',
};

function whitePng() {
  const crc = (buf) => {
    let c = ~0;
    for (const b of buf) { c ^= b; for (let k = 0; k < 8; k++) c = (c >>> 1) ^ (0xedb88320 & -(c & 1)); }
    return ~c >>> 0;
  };
  const chunk = (type, data) => {
    const body = Buffer.concat([Buffer.from(type), data]);
    const out = Buffer.alloc(body.length + 8);
    out.writeUInt32BE(data.length, 0); body.copy(out, 4); out.writeUInt32BE(crc(body), body.length + 4);
    return out;
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(2, 0); header.writeUInt32BE(2, 4); header[8] = 8; header[9] = 2;
  const raw = Buffer.from([0, 255, 255, 255, 255, 255, 255, 0, 255, 255, 255, 255, 255, 255]);
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', header), chunk('IDAT', zlib.deflateSync(raw)), chunk('IEND', Buffer.alloc(0))]);
}

function quad(document, buffer, width, height, material) {
  const w = width / 2, h = height / 2;
  const accessor = (type, array) => document.createAccessor().setType(type).setArray(array).setBuffer(buffer);
  const primitive = document.createPrimitive()
    .setAttribute('POSITION', accessor('VEC3', new Float32Array([-w, -h, 0, w, -h, 0, w, h, 0, -w, h, 0])))
    .setAttribute('NORMAL', accessor('VEC3', new Float32Array([0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1])))
    .setAttribute('TEXCOORD_0', accessor('VEC2', new Float32Array([0, 1, 1, 1, 1, 0, 0, 0])))
    .setIndices(accessor('SCALAR', new Uint16Array([0, 1, 2, 0, 2, 3])))
    .setMaterial(material);
  return document.createMesh().addPrimitive(primitive);
}

async function shelfCase(io, name, android) {
  const document = await io.read(path.join(root, 'assets/models', `${name}.glb`));
  const scene = document.getRoot().getDefaultScene() || document.getRoot().listScenes()[0];
  const top = scene.listChildren()[0];
  const spec = top.getExtras();
  const nodes = new Map(document.getRoot().listNodes().map(node => [node.getName(), node]));
  const buffer = document.getRoot().listBuffers()[0];

  for (const [pivot, angle] of Object.entries(spec.closedAngles || {})) {
    nodes.get(pivot)?.setRotation([0, Math.sin(angle / 2), 0, Math.cos(angle / 2)]);
  }

  // The carousel lights the closed Wii shell less than the open case viewer does.
  if (name === 'wii-retail') {
    const resin = document.getRoot().listMaterials().find(material => material.getName() === 'white polypropylene');
    resin?.setEmissiveFactor([.28, .28, .28]);
  }

  // Printed art shows its own colours: lit as paper, the sheen of the light washes it out.
  const unlit = document.createExtension(KHRMaterialsUnlit).createUnlit();
  const placeholder = document.createTexture('artwork').setMimeType('image/png').setImage(whitePng());
  for (const key of ['front', 'back', 'spine']) {
    // The material's name is how the app finds the face to print a game's cover on.
    const paper = document.createMaterial(`artwork_${key}`).setBaseColorTexture(placeholder).setExtension('KHR_materials_unlit', unlit);
    const existing = spec.artwork?.[key] && nodes.get(spec.artwork[key]);
    if (existing?.getMesh()) {
      for (const primitive of existing.getMesh().listPrimitives()) {
        if (name === 'gba-carton') paper.setBaseColorTexture(primitive.getMaterial().getBaseColorTexture());
        primitive.setMaterial(paper);
        // These faces were authored with v = 1 at the top; glTF puts v = 0 there.
        const uv = primitive.getAttribute('TEXCOORD_0');
        if (spec.packaging !== 'cardboard') for (let i = 0, el = []; i < uv.getCount(); i++) { uv.getElement(i, el); uv.setElement(i, [el[0], 1 - el[1]]); }
      }
      continue;
    }
    const slot = spec[`${key}Plane`];
    if (!slot) continue;
    const parent = nodes.get(slot.parent);
    const face = document.createNode(`artwork_${key}`).setMesh(quad(document, buffer, ...slot.size, paper)).setTranslation(slot.center);
    if (slot.normal === '-Z') face.setRotation([0, 1, 0, 0]);
    parent.addChild(face);
  }

  // A closed DS shell turns as one piece. Bake its different wall densities into
  // vertices so the shelf can join all the frosted parts in one transparent draw.
  // Otherwise their distance order swaps as the case turns on the carousel.
  const smoke = document.getRoot().listMaterials().filter(m => m.getExtras().authoredTranslucency && !m.getExtras().frostedExterior);
  if (smoke.length) {
    const resin = smoke[0].clone().setName('satin_smoked_shell').setBaseColorFactor([1, 1, 1, 1]).setRoughnessFactor(.49);
    for (const mesh of document.getRoot().listMeshes()) for (const primitive of mesh.listPrimitives()) {
      const material = primitive.getMaterial();
      if (!smoke.includes(material)) continue;
      const rgba = material.getBaseColorFactor().map(v => Math.round(255 * v));
      const count = primitive.getAttribute('POSITION').getCount();
      const colors = new Uint8Array(count * 4);
      for (let i = 0; i < count; i++) colors.set(rgba, 4 * i);
      const attribute = document.createAccessor().setType('VEC4').setNormalized(true).setArray(colors).setBuffer(buffer);
      primitive.setAttribute('COLOR_0', attribute).setMaterial(resin);
    }
  }
  // The GameCube tray, relief and springs are entirely inside its opaque closed shell.
  for (const node of document.getRoot().listNodes()) if (node.getExtras().interiorOnly) node.dispose();
  // The clear outer sleeve hazes the print at carousel size.
  for (const mesh of document.getRoot().listMeshes()) {
    for (const primitive of mesh.listPrimitives()) if (/sleeve/.test(primitive.getMaterial()?.getName() || '')) primitive.dispose();
  }
  await document.transform(
    flatten(),
    join({ keepNamed: false }),
    dedup({ propertyTypes: ['Accessor', 'Mesh', 'Texture'] }),
    prune(),
  );
  top.setExtras({ closedBounds: spec.closedBounds, dimensionsMm: spec.dimensionsMm });
  budget(name, document);
  if (android) {
    for (const material of document.getRoot().listMaterials()) {
      if (material.getAlphaMode() !== 'BLEND' || material.getExtras().authoredTranslucency) continue;
      const rgba = material.getBaseColorFactor();
      if (MathUtils.eq(rgba, [1, 1, 1, 1])) continue;
      const [r, g, b, alpha] = rgba;
      if (alpha >= .35) material.setAlphaMode('OPAQUE');
      material.setBaseColorFactor([r, g, b, alpha >= .35 ? 1 : 1 - (1 - alpha) * .45]);
    }
  }
  const shell = caseShellMaterials(name);
  const colors = Object.fromEntries(document.getRoot().listMaterials()
    .filter(material => shell.includes(material.getName()) || material.getName() === 'satin_smoked_shell')
    .map(material => [material.getName(), {
      factor: material.getBaseColorFactor(),
      tint: Boolean(material.getExtras().authoredTranslucency),
    }]));
  return { binary: await io.writeBinary(document), colors };
}

// What one carousel case may cost: a row draws a dozen of them every frame, on both screens' shared GPU budget. The
// ceilings are today's heaviest cases, which the Thor draws on time; a new console's box past them is cut down in
// its model, not found slow in the app.
const BUDGET = { triangles: 70000, draws: 10, blended: 3 };

function budget(name, document) {
  let triangles = 0, draws = 0, blended = 0;
  for (const mesh of document.getRoot().listMeshes()) for (const primitive of mesh.listPrimitives()) {
    draws++;
    triangles += (primitive.getIndices() || primitive.getAttribute('POSITION')).getCount() / 3;
    if (primitive.getMaterial()?.getAlphaMode() === 'BLEND') blended++;
  }
  const cost = { triangles, draws, blended };
  const over = Object.keys(BUDGET).filter(key => cost[key] > BUDGET[key]);
  if (over.length) {
    throw new Error(`Shelf case ${name} is over the carousel's budget: ${over.map(key => `${cost[key]} ${key} (at most ${BUDGET[key]})`).join(', ')}`);
  }
}

export async function buildRetailCases(output, { android = false } = {}) {
  const io = new NodeIO().registerExtensions([KHRMaterialsUnlit]);
  await fs.mkdir(output, { recursive: true });
  for (const [format, dimensions] of Object.entries(retailSizes)) {
    const [w, h, d] = dimensions.map(mm => mm / 1000);
    const doc = new Document();
    const buffer = doc.createBuffer();
    const body = doc.createNode('case_body');
    doc.createScene().addChild(body);
    const spine = doc.createNode('case_spine').setTranslation([-w / 2, 0, -d / 2]);
    const lid = doc.createNode('case_lid').setTranslation([0, 0, d]);
    body.addChild(spine);
    spine.addChild(lid);
    const edge = doc.createMaterial('shell').setBaseColorFactor([.20, .22, .24, 1]).setRoughnessFactor(.82).setDoubleSided(true);
    const placeholder = doc.createTexture('paper').setMimeType('image/png').setImage(whitePng());
    const unlit = doc.createExtension(KHRMaterialsUnlit).createUnlit();
    const panel = (parent, name, width, height, center, rotation, print = false) => {
      const mat = print ? doc.createMaterial('artwork_' + name).setBaseColorTexture(placeholder).setExtension('KHR_materials_unlit', unlit) : edge;
      parent.addChild(doc.createNode(name).setMesh(quad(doc, buffer, width, height, mat)).setTranslation(center).setRotation(rotation));
    };
    const identity = [0, 0, 0, 1];
    const back = [0, 1, 0, 0];
    const q = Math.SQRT1_2;
    panel(body, 'back', w, h, [0, 0, -d/2], back, true);
    panel(body, 'tray', w, h, [0, 0, -d/2 + .0002], identity);
    panel(body, 'edge', d, h, [w/2, 0, 0], [0, q, 0, q]);
    panel(body, 'top', w, d, [0, h/2, 0], [-q, 0, 0, q]);
    panel(body, 'bottom', w, d, [0, -h/2, 0], [q, 0, 0, q]);
    panel(spine, 'spine', d, h, [0, 0, d/2], [0, -q, 0, q], true);
    panel(lid, 'front', w, h, [w/2, 0, 0], identity, true);
    panel(lid, 'liner', w, h, [w/2, 0, -.0002], back);
    body.setExtras({ dimensionsMm: { width: dimensions[0] }, artwork: { front: 'front', back: 'back', spine: 'spine' },
      articulation: { openRadians: -2.65, spineWeight: .15, lidWeight: .85 }, mediaHome: [0, 0, 0],
      booklet: { center: [w/2, 0, -.001], size: [w*.84, h*.84], thickness: .001, cover: -1 } });
    budget(format, doc);
    const name = 'retail-' + format;
    await fs.writeFile(path.join(output, name + '.glb'), await io.writeBinary(doc));
    if (android) {
      const colors = { shell: { factor: edge.getBaseColorFactor(), tint: false } };
      await fs.writeFile(path.join(output, name + '.colors.json'), JSON.stringify(colors));
    }
  }
}

export async function buildShelf(output, { android = false } = {}) {
  const io = new NodeIO().registerExtensions([KHRMaterialsUnlit]);
  await fs.mkdir(output, { recursive: true });
  for (const [console, name] of Object.entries(cases)) {
    const { binary, colors } = await shelfCase(io, name, android);
    await fs.writeFile(path.join(output, `${console}.glb`), binary);
    if (android) await fs.writeFile(path.join(output, `${console}.colors.json`), JSON.stringify(colors));
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  await buildShelf(path.resolve(process.argv[2] || path.join(root, 'dist/shelf')));
}
