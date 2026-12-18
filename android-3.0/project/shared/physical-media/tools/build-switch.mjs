import { writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import * as T from 'three';
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js';
import { mergeGeometries, mergeVertices } from 'three/addons/utils/BufferGeometryUtils.js';

const width = 104.6, height = 169, depth = 9.3;
const cardY = -54;

function part(parent, name, x = 0, angle = 0) {
  const node = new T.Group();
  node.name = name;
  node.position.x = x / 1000;
  node.rotation.y = angle;
  parent?.add(node);
  return node;
}

function material(name, color, roughness, opacity = 1, metalness = 0) {
  const transparent = opacity < 1;
  return new T.MeshStandardMaterial({ name, color, roughness, metalness, transparent, opacity, depthWrite: !transparent });
}

function rounded(w, h, r) {
  const p = new T.Shape(), x = w / 2, y = h / 2;
  p.moveTo(-x + r, -y);
  p.lineTo(x - r, -y); p.quadraticCurveTo(x, -y, x, -y + r);
  p.lineTo(x, y - r); p.quadraticCurveTo(x, y, x - r, y);
  p.lineTo(-x + r, y); p.quadraticCurveTo(-x, y, -x, y - r);
  p.lineTo(-x, -y + r); p.quadraticCurveTo(-x, -y, -x + r, -y);
  p.closePath();
  return p;
}

function mould(parent, resin) {
  const sections = [];
  function add(shape, x, y, z, thickness, bevel = .08) {
    const g = new T.ExtrudeGeometry(shape, {
      depth: thickness, bevelEnabled: bevel > 0, bevelSize: bevel, bevelThickness: bevel, bevelSegments: 1, curveSegments: 4,
    });
    g.deleteAttribute('uv');
    sections.push(g.translate(x, y, z));
  }
  function pad(x, y, z, w, h, d, r, bevel) {
    add(rounded(w, h, r), x, y, z, d, bevel);
  }
  function rim(x, y, z, w, h, d, r, wall, bevel) {
    const shape = rounded(w, h, r);
    shape.holes.push(rounded(w - wall * 2, h - wall * 2, r - wall));
    add(shape, x, y, z, d, bevel);
  }
  function finish() {
    const geometry = mergeVertices(mergeGeometries(sections), 1e-5);
    geometry.scale(.001, .001, .001);
    const mesh = new T.Mesh(geometry, resin);
    mesh.name = parent.name + '_' + resin.name;
    parent.add(mesh);
    return mesh;
  }
  return { add, pad, rim, finish };
}

function makeCase() {
  const root = part(null, 'switch-retail');
  const body = part(root, 'case_body');
  const spine = part(root, 'case_spine', -width / 2, Math.PI / 2);
  const lid = part(spine, 'case_lid', -depth, Math.PI / 2);
  const resin = material('frosted_shell', 0xe7edf2, .38, .52);
  const edge = material('edge', 0xc3cdd5, .28, .82);
  const sleeve = material('sleeve', 0xffffff, .16, .055);
  const flex = mould(spine, resin);
  flex.pad(-depth / 2, 0, 0, depth - .12, height - 1, .7, .5);
  for (const x of [-1.4, -depth + 1.4]) flex.pad(x, 0, .7, .6, height - 5, .3, .25);
  flex.finish();
  for (const [panel, x, dir] of [[body, 0, 1], [lid, -width / 2, -1]]) {
    const base = mould(panel, resin);
    base.pad(x, 0, 0, width - .22, height - .2, .82, 2.5);
    base.finish();
    const sides = mould(panel, edge);
    sides.rim(x, 0, .74, width - .22, height - .2, depth / 2 - .84, 2.5, 1.02);
    sides.rim(x, 0, 1, width - .18, height - .16, .18, 2.5, .63, .04);
    for (const y of [-51, 51]) {
      sides.pad(x + dir * 50.55, y, .86, 1.12, 12, 3.48, .46);
      sides.pad(x + dir * 49.9, y, 3.77, .5, 8, .57, .2);
    }
    for (let i = -4; i <= 4; i++) sides.pad(x + dir * 52.15, i * 1.85, 1.66, .32, .52, 2.36, .12, .04);
    sides.finish();
    const film = mould(panel, sleeve);
    film.pad(x, 0, -.35, width - .8, height - 2.6, .08, 1.8, .02);
    film.finish();
  }
  const socket = mould(body, edge);
  socket.rim(0, cardY, .87, 30, 39, .48, 4, .72);
  for (const sign of [-1, 1]) {
    socket.pad(sign * 8, cardY, 1, 3, 29, .75, .8);
    socket.pad(sign * 11.39, cardY, .88, 1.02, 17, 3.9, .48);
    socket.pad(sign * 10.79, cardY, 4.93, 1.62, 9.5, .55, .55);
    for (const end of [-1, 1]) {
      socket.pad(sign * 7.8, cardY + end * 16.37, .88, 5.9, .92, 3.47, .38);
      socket.pad(sign * 11.3, cardY + end * 13.05, .88, .93, 5, 3.47, .41);
    }
  }
  socket.finish().userData.interiorOnly = true;
  const clips = mould(lid, edge);
  for (const y of [-41, 41]) {
    clips.pad(-101.43, y, .86, 1.1, 14, 3.08, .5);
    clips.pad(-96.4, y, 3.46, 10.4, 12, .52, 1.96);
    clips.rim(-96.4, y, 4.02, 8.3, 9.1, .24, 1.6, .44);
  }
  clips.finish().userData.interiorOnly = true;
  const paper = (parent, x, w) => ({
    parent: parent.name, center: [x / 1000, 0, -.00022], normal: '-Z', size: [w / 1000, .162],
  });
  root.userData = {
    dimensionsMm: { width, height, depth },
    frontPlane: paper(lid, -width / 2, 100), backPlane: paper(body, 0, 100),
    spinePlane: paper(spine, -depth / 2, depth - 1.4),
    closedAngles: { case_spine: Math.PI / 2, case_lid: Math.PI / 2 },
    mediaHomeM: [0, cardY / 1000, .00335],
  };
  return root;
}

function makeCard() {
  const root = part(null, 'media');
  const resin = material('graphite', 0x303437, .42);
  const shell = mould(root, resin);
  const outline = new T.Shape();
  outline.moveTo(-10.4, -15.4);
  outline.lineTo(10.4, -15.4); outline.lineTo(10.4, 11.9);
  outline.lineTo(7, 15.4); outline.lineTo(-9.4, 15.4);
  outline.quadraticCurveTo(-10.4, 15.4, -10.4, 14.4);
  outline.closePath();
  shell.add(outline, 0, 0, -1.32, 2.48, .1);
  shell.rim(0, -.7, 1.2, 19.46, 25.76, .2, .95, .48, .05);
  shell.finish();
  const base = mould(root, material('substrate', 0x17342b, .52));
  base.pad(0, -8.56, -1.5, 19.7, 12.76, .21, .22, .025);
  base.finish();
  const contacts = mould(root, material('contacts', 0xe4b55e, .25, 1, .77));
  for (let i = 0; i < 16; ++i) {
    contacts.pad((i - 7.5) * 1.18, -8.47, -1.54, .77, i % 5 === 0 ? 11.8 : 10.4, .05, .15, .015);
  }
  contacts.finish();
  const label = new T.ShapeGeometry(rounded(18.14, 24.44, .64), 5);
  const { position, uv } = label.attributes;
  for (let i = 0; i < uv.count; ++i) uv.setXY(i, .5 + position.getX(i) / 18.14, .5 - position.getY(i) / 24.44);
  const print = new T.Mesh(label.translate(0, -.7, 1.31).scale(.001, .001, .001), material('label', 0xf3f3f3, .68));
  print.name = 'media_label';
  root.add(print);
  return root;
}

export async function buildSwitch() {
  globalThis.FileReader ??= class {
    readAsArrayBuffer(blob) { blob.arrayBuffer().then(result => { this.result = result; this.onloadend?.(); }); }
  };
  const files = {};
  for (const [name, model] of [['switch-retail', makeCase()], ['switch-card', makeCard()]]) {
    files[name] = Buffer.from(await new GLTFExporter().parseAsync(model, { binary: true }));
  }
  return files;
}

if (fileURLToPath(import.meta.url) === process.argv[1]) {
  for (const [name, data] of Object.entries(await buildSwitch())) {
    await writeFile(new URL('../assets/models/' + name + '.glb', import.meta.url), data);
  }
}
