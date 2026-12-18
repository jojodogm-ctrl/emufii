/**
 * Nintendo DS European NTR-006 case, reference reconstruction, NOT factory CAD.
 * Geometry traced from Multicherry's CC-BY-SA-4.0 inside/closed photographs.
 * See assets/models/ds-eu-reference.md for dimensions, observations and limits.
 * All construction coordinates below are millimetres; exported GLB is metres.
 * Run: node shared/physical-media/tools/build-ds-eu.mjs
 */
import * as T from 'three';
import { mergeGeometries, mergeVertices } from 'three/addons/utils/BufferGeometryUtils.js';
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js';
import { NodeIO } from '@gltf-transform/core';
import { ALL_EXTENSIONS } from '@gltf-transform/extensions';
import { bakeEdgeDiffusion, splitWall } from './ds-edge-diffusion.mjs';
import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';

const output = new URL('../assets/models/', import.meta.url);
const nominal = { width: 135, height: 122, depth: 20, wall: 1.05 };
const photo = 'https://commons.wikimedia.org/wiki/File:Nintendo_DS_game_case_(Euro_type)_(inside_empty).jpg';
const root = new T.Group(); root.name = 'ds_eu_case';
root.userData = {
  provenance: 'Reference reconstruction; not Nintendo manufacturing CAD or a scan.',
  reference: photo, referenceAuthor: 'Multicherry', license: 'CC-BY-SA-4.0',
  dimensionsMm: nominal, estimatedFeatureToleranceMm: 1.5,
  mediaHomeM: [-0.0035, -0.032, 0.00395], mediaDimensionsM: [0.033, 0.035, 0.0038],
  frontPlane: { parent: 'case_lid', center: [-0.0675, 0, -0.0002], size: [0.128, 0.115], normal: '-Z' },
  backPlane: { parent: 'case_body', center: [0, 0, -0.0002], size: [0.128, 0.115], normal: '-Z' },
  spinePlane: { parent: 'case_spine', center: [-0.010, 0, -0.0002], size: [0.018, 0.115], normal: '-Z' },
  closedAngles: { case_spine: Math.PI / 2, case_lid: Math.PI / 2 },
  flatOpenAngles: { case_spine: 0, case_lid: 0 },
};
const body = new T.Group(); body.name = 'case_body'; root.add(body);
const spine = new T.Group(); spine.name = 'case_spine';
spine.position.x = -67.5; spine.rotation.y = Math.PI / 2; root.add(spine);
const lid = new T.Group(); lid.name = 'case_lid';
lid.position.x = -20; lid.rotation.y = Math.PI / 2; spine.add(lid);

// The photographed NTR-006 has lightly smoked, satin walls. The thicker ribs
// scatter more light; the film in front of the printed jacket stays clear.
const pp = new T.MeshPhysicalMaterial({ color: 0xd4d2cb, roughness: .56,
  metalness: 0, transparent: true, opacity: .31, transmission: 0,
  thickness: 0, ior: 1.49, clearcoat: .10, clearcoatRoughness: .38,
  side: T.DoubleSide, depthWrite: false }); pp.name = 'translucent_polypropylene';
pp.userData.authoredTranslucency = true;
const rim = pp.clone(); rim.name = 'thick_polypropylene'; rim.color.setHex(0xe2dfd7); rim.opacity = .49; rim.roughness = .44;
const emboss = rim.clone(); emboss.name = 'moulded_raised_markings'; emboss.opacity = .47; emboss.roughness = .48;
const exterior = new T.MeshPhysicalMaterial({ color: 0xc5c8c4, roughness: .72,
  transmission: .43, thickness: .0025, ior: 1.49, side: T.FrontSide, transparent: true, opacity: .82 });
exterior.name = 'frosted_exterior_edges';
exterior.userData.frostedExterior = true;
const sleeve = new T.MeshPhysicalMaterial({ color: 0xffffff, metalness: 0,
  roughness: .12, transparent: true, opacity: .065, transmission: 0,
  clearcoat: 1, clearcoatRoughness: .1, side: T.DoubleSide, depthWrite: false });
sleeve.name = 'external_clear_artwork_sleeve';
const buckets = new Map();
function add(parent, name, geometry, material = rim, x = 0, y = 0, z = 0, rz = 0) {
  const matrix = new T.Matrix4().makeRotationZ(rz); matrix.setPosition(x, y, z);
  geometry.applyMatrix4(matrix);
  if (geometry.index) geometry = geometry.toNonIndexed();
  const key = `${parent.name}:${material.name}`;
  if (!buckets.has(key)) buckets.set(key, { parent, material, parts: [], names: [] });
  buckets.get(key).parts.push(geometry); buckets.get(key).names.push(name);
}
function roundPath(w, h, r = 1, x = 0, y = 0, Shape = T.Shape) {
  r = Math.min(r, w / 2, h / 2); const a = x - w / 2, b = y - h / 2;
  const p = new Shape(); p.moveTo(a + r, b);
  p.lineTo(a + w - r, b); p.quadraticCurveTo(a + w, b, a + w, b + r);
  p.lineTo(a + w, b + h - r); p.quadraticCurveTo(a + w, b + h, a + w - r, b + h);
  p.lineTo(a + r, b + h); p.quadraticCurveTo(a, b + h, a, b + h - r);
  p.lineTo(a, b + r); p.quadraticCurveTo(a, b, a + r, b); p.closePath(); return p;
}
function extrude(shape, depth, bevel = .16) {
  return new T.ExtrudeGeometry(shape, { depth, steps: 1, curveSegments: 6,
    bevelEnabled: bevel > 0, bevelSegments: 1, bevelSize: bevel, bevelThickness: bevel });
}
function slab(parent, name, w, h, d, x, y, z, r = .5, material = rim) {
  add(parent, name, extrude(roundPath(w, h, r), d, Math.min(.15, d / 4)), material, x, y, z);
}
function frame(parent, name, w, h, thickness, depth, x, y, z, radius = 1.5, material = rim) {
  const s = roundPath(w, h, radius);
  s.holes.push(roundPath(w - 2 * thickness, h - 2 * thickness,
    Math.max(.3, radius - thickness), 0, 0, T.Path));
  add(parent, name, extrude(s, depth, .12), material, x, y, z);
}
function polygon(points) { const s = new T.Shape(); s.moveTo(...points[0]); for (const p of points.slice(1)) s.lineTo(...p); s.closePath(); return s; }
function strip(parent, name, points, width, depth, z, material = rim) {
  // Individual segments share endpoints; radiused ends avoid sharp unrealistic ribs.
  for (let i = 1; i < points.length; i++) {
    const [ax, ay] = points[i - 1], [bx, by] = points[i];
    const length = Math.hypot(bx - ax, by - ay) + width;
    const g = material === emboss
      ? new T.BoxGeometry(length, width, depth).translate(0,0,depth/2)
      : extrude(roundPath(length, width, width / 2), depth, .08);
    add(parent, `${name}_${i}`, g, material, (ax + bx) / 2, (ay + by) / 2, z, Math.atan2(by - ay, bx - ax));
  }
}
function circleRing(parent, name, radius, thickness, x, y, z) {
  const s = new T.Shape(); s.absarc(0, 0, radius, 0, Math.PI * 2, false);
  const hole = new T.Path(); hole.absarc(0, 0, radius - thickness, 0, Math.PI * 2, true); s.holes.push(hole);
  add(parent, name, extrude(s, .09, 0), emboss, x, y, z);
}

// 1. The right tray has real through-windows for four card retainers and two GBA tabs.
const base = roundPath(135, 122, 3.1);
for (const x of [-20.6, 13.6]) for (const y of [-18.1, -45.9])
  base.holes.push(roundPath(4.5, 6.5, .8, x, y, T.Path));
for (const x of [-31.2, 24.2]) base.holes.push(roundPath(4.1, 13.1, .9, x, 39.2, T.Path));
add(body, 'rear_panel_with_six_retainer_windows', extrude(base, nominal.wall, .12), pp);

// 2. Asymmetric perimeter. Recessed free edge provides finger access around the central latch.
const wall = new T.Shape();
wall.moveTo(-65.4, -60.1); wall.lineTo(62.4, -60.1);
wall.quadraticCurveTo(66.3, -60.1, 66.3, -56.2);
wall.lineTo(66.3, -37); wall.lineTo(63.7, -34.8); wall.lineTo(63.7, -12.5);
wall.lineTo(66.3, -10.5); wall.lineTo(66.3, 10.5);
wall.lineTo(63.7, 12.5); wall.lineTo(63.7, 34.8); wall.lineTo(66.3, 37);
wall.lineTo(66.3, 56.2); wall.quadraticCurveTo(66.3, 60.1, 62.4, 60.1);
wall.lineTo(-65.4, 60.1); wall.lineTo(-65.4, 58.7); wall.lineTo(61.5, 58.7);
wall.quadraticCurveTo(64.9, 58.7, 64.9, 55.3);
wall.lineTo(64.9, 37.7); wall.lineTo(62.3, 35.5); wall.lineTo(62.3, 11.8);
wall.lineTo(64.9, 9.8); wall.lineTo(64.9, -9.8); wall.lineTo(62.3, -11.8);
wall.lineTo(62.3, -35.5); wall.lineTo(64.9, -37.7); wall.lineTo(64.9, -55.3);
wall.quadraticCurveTo(64.9, -58.7, 61.5, -58.7);
wall.lineTo(-65.4, -58.7); wall.closePath();
function addWall(parent, name, shape, depth, centreX, panel) {
  const geometry = extrude(shape,depth,.12).translate(0,0,1.05);
  const [inner,outer] = splitWall(geometry,centreX,panel);
  add(parent,name,inner,rim);
  add(parent,name+'_exterior',outer,exterior);
  geometry.dispose();
}
// The two lips meet at the closed seam; an open slot here exposed the catches directly.
addWall(body,'tray_contoured_perimeter',wall,8.86,0,0);
slab(body, 'tray_spine_edge_low_rail', 1.2, 116, 2.5, -66.0, 0, 1.05);
// Top/bottom nesting lip, interrupted at the genuine central finger depression.
for (const y of [-59.2, 59.2]) {
  slab(body, 'long_side_nesting_lip', 38, .75, 1.05, -45, y, 8.25, .3);
  slab(body, 'short_side_nesting_lip', 25, .75, 1.05, 48, y, 8.25, .3);
  slab(body, 'side_finger_depression', 40, 1.4, 5.4, 0, y, 1.1, .4);
}
// Three triangular strengthening gussets at each free-edge corner.
for (const sign of [-1, 1]) for (const y of [44.1, 49.3, 54.5]) {
  const g = extrude(polygon([[0,0],[3.2,0],[3.2,5.8]]), .85, .05);
  g.rotateX(Math.PI / 2);
  add(body, 'free_edge_corner_gusset', g, rim, 61.4, sign * y, 1.15);
}

// 3. Authentic lower DS cradle: open at right for thumb access, 2x3 reinforcement grid.
const cx = -3.5, cy = -32;
const cradle = new T.Shape();
cradle.moveTo(21, -10); cradle.lineTo(21, -18.3); cradle.quadraticCurveTo(21,-23,16,-23);
cradle.lineTo(-18,-23); cradle.quadraticCurveTo(-23,-23,-23,-18);
cradle.lineTo(-23,18); cradle.quadraticCurveTo(-23,23,-18,23);
cradle.lineTo(16,23); cradle.quadraticCurveTo(21,23,21,18.3); cradle.lineTo(21,10);
cradle.lineTo(17.5,10); cradle.lineTo(17.5,17.2); cradle.quadraticCurveTo(17.5,19.5,15.1,19.5);
cradle.lineTo(-16.8,19.5); cradle.quadraticCurveTo(-19.5,19.5,-19.5,16.8);
cradle.lineTo(-19.5,-16.8); cradle.quadraticCurveTo(-19.5,-19.5,-16.8,-19.5);
cradle.lineTo(15.1,-19.5); cradle.quadraticCurveTo(17.5,-19.5,17.5,-17.2);
cradle.lineTo(17.5,-10); cradle.closePath();
add(body, 'ds_cradle_open_right_profile', extrude(cradle, 3.6, .45), rim, cx, cy, 1.1);
for (const x of [-6.9, 6.9]) slab(body, 'ds_cradle_vertical_grid', .78, 46, 1.0, cx + x, cy, 1.1, .2);
for (const y of [-12, 0, 12]) slab(body, 'ds_cradle_horizontal_grid', 38, .78, 1.0, cx, cy + y, 1.1, .2);
// Four raised catches bend inwards over the card corners. Their cutouts are in base above.
for (const x of [-20.6, 13.6]) for (const y of [-18.1, -45.9]) {
  slab(body, 'ds_retaining_flexure_root', 1.5, 7.2, 4.1, x + (x < cx ? -1.8 : 1.8), y, 1.15, .45);
  slab(body, 'ds_retaining_hook', 3.3, 4.2, .9, x + (x < cx ? -.2 : .2), y, 4.65, .5);
}
// Thumb recess is an open crescent continuation of the card well, not a separate cylinder.
const thumb = new T.Shape(); thumb.moveTo(0, -9.1); thumb.lineTo(8, -9.1);
thumb.quadraticCurveTo(13.4,-9.1,13.4,-3.6); thumb.lineTo(13.4,3.6);
thumb.quadraticCurveTo(13.4,9.1,8,9.1); thumb.lineTo(0,9.1);
thumb.lineTo(0,8.5); thumb.lineTo(8,8.5); thumb.quadraticCurveTo(12.8,8.5,12.8,3.6);
thumb.lineTo(12.8,-3.6); thumb.quadraticCurveTo(12.8,-8.5,8,-8.5); thumb.lineTo(0,-8.5); thumb.closePath();
add(body, 'card_thumb_recess_outline', extrude(thumb, .14, .05), emboss, cx+20,cy,1.13);
add(body, 'card_release_triangle', extrude(polygon([[0,0],[5.1,5.6],[5.1,-5.6]]), .12, .02), emboss, cx+23.5,cy,1.15);

// 4. Upper GBA / memory-expansion-pak bracket is a pair of L sections, open along its centre.
for (const [x, sign] of [[-32.9, 1], [25.9, -1]]) {
  slab(body, 'gba_vertical_wall', 1.65, 24, 4.9, x, 33.1, 1.05, .5);
  slab(body, 'gba_bottom_ledge', 13.8, 2.1, 4.9, x + sign*6.1, 21.7, 1.05, .65);
  slab(body, 'gba_tab_flexure', 1.3, 13.5, 5.4, x - sign*1.5, 39.2, 1.05, .4);
  slab(body, 'gba_retaining_hook', 3.5, 9.4, .9, x, 39.2, 5.7, .6);
}

// 5. Genuine rectangular central latch + opposite shallow socket, and hinge-side loop.
frame(body, 'free_edge_latch_frame', 14.3, 17.4, 1.45, 5.6, 59.3, .8, 1.05, .9);
slab(body, 'free_edge_latch_tongue', 3.0, 18.9, 7.7, 65.5, .8, 1.05, .45);
slab(body, 'latch_overcentre_tooth', 2.4, 12.0, 1.2, 64.3, .8, 8.3, .4);
frame(body, 'hinge_side_rectangular_loop', 7.2, 17.5, 1.0, 3.0, -59.0, 1.5, 1.05, .8);
circleRing(body, 'hinge_loop_mould_ejector', 1.8,.22,-59,1.5,1.07);

// 6. Left lid: large D-shaped openings behind the two flexing manual clips.
function clipWindow(x, y) {
  const p = new T.Path(); p.moveTo(x-16,y-12); p.lineTo(x+11,y-12);
  p.quadraticCurveTo(x+17,y-11,x+17,y); p.quadraticCurveTo(x+17,y+11,x+11,y+12);
  p.lineTo(x-16,y+12); p.closePath(); return p;
}
const front = roundPath(135,122,3.1,-67.5,0);
for (const y of [-31,31]) front.holes.push(clipWindow(-109,y));
add(lid, 'front_panel_manual_clip_cutouts', extrude(front,nominal.wall,.12), pp);
// Lid's complete shallow nesting rim with reduced free-edge sections opposite tray notches.
const lr = roundPath(133.2,120.2,2.5,-67.5,0);
lr.holes.push(roundPath(130.3,117.3,1.4,-67.5,0,T.Path));
addWall(lid,'lid_nesting_perimeter',lr,8.86,-67.5,1);
// Two formed PP clip tongues: curved D edge and an actual inner flexure window.
for (const y of [-31,31]) {
  const c = new T.Shape(); c.moveTo(-126,y-9.1); c.lineTo(-106,y-9.1);
  c.quadraticCurveTo(-101,y-9.1,-101,y-4.5); c.lineTo(-101,y+9.1);
  c.lineTo(-125,y+9.1); c.lineTo(-126,y-9.1); c.closePath();
  c.holes.push(roundPath(14.9,9.7,.9,-115,y,T.Path));
  add(lid,'manual_clip_formed_tongue',extrude(c,1.15,.18),rim,0,0,6.55);
  slab(lid,'manual_clip_anchored_root',2.6,20.2,6.5,-126,y,1.05,.7);
  // Inner horizontal spring finger visible in the reference opening.
  slab(lid,'manual_clip_inner_spring',13,2.0,.9,-115,y-1,6.6,.7);
  slab(lid,'manual_clip_free_lip',1.6,16.5,1.8,-101.6,y+.7,5.9,.7);
}
slab(lid,'booklet_upper_stop',74,3.0,2.45,-54,53.7,1.05,1.4);
slab(lid,'booklet_lower_stop',39,2.4,1.8,-67,-58.5,1.05,1.1);
slab(lid,'booklet_inner_vertical_stop',3.3,27.0,3.8,-9.1,.1,1.05,1.3);
frame(lid,'lid_latch_receiving_frame',8.6,19.5,1.3,6.4,-131.2,.8,1.05,1.0);
for(const y of [-3.6,5.2]) slab(lid,'lid_latch_interlock_bar',5.1,1.3,1.5,-131,y,6.6,.5);

// 7. Spine is a broad PP strip between two continuous thin living hinges.
slab(spine,'spine_strip',18.1,119.0,.78,-10,0,0,1.1,pp);
for(const x of [-19.55,-.45]) slab(spine,'continuous_living_hinge_membrane',.9,117.5,.30,x,0,.02,.35,pp);
for(const x of [-18.7,-1.3]) slab(spine,'hinge_transition_seam',.55,117.0,.45,x,0,.2,.22,rim);
circleRing(spine,'upper_spine_ejector',2.05,.24,-10,32, .81);
circleRing(spine,'lower_spine_ejector',2.05,.24,-10,-32,.81);

// 8. Clear outer sleeve: open top/bottom, separate from the moulded panel, welded at free edges.
for (const [part,x,w] of [[body,0,130.5],[lid,-67.5,130.5],[spine,-10,18.6]]) {
  add(part,'clear_artwork_sleeve',new T.PlaneGeometry(w,117),sleeve,x,0,-.42);
  if(part!==spine) for(const edge of [-1,1]) slab(part,'sleeve_heat_weld',.5,116,.10,x+edge*(w/2),0,-.44,.2,sleeve);
}

// Own simple outline alphabet for tiny raised manufacturing codes: no external font texture.
const glyph = {
 '0':[[[0,0],[0,1],[.6,1],[.6,0],[0,0]]], '1':[[[.15,.8],[.3,1],[.3,0]]],
 '2':[[[0,.8],[.1,1],[.5,1],[.6,.8],[.6,.65],[0,0],[.6,0]]],
 '3':[[[0,1],[.6,1],[.6,0],[0,0]],[[.2,.5],[.6,.5]]],
 '4':[[[.5,0],[.5,1],[0,.35],[.65,.35]]], '5':[[[.6,1],[0,1],[0,.5],[.55,.5],[.6,0],[0,0]]],
 '6':[[[.6,1],[0,1],[0,0],[.6,0],[.6,.5],[0,.5]]], '7':[[[0,1],[.6,1],[.15,0]]],
 '8':[[[0,0],[0,1],[.6,1],[.6,0],[0,0]],[[0,.5],[.6,.5]]],
 '9':[[[.6,.5],[0,.5],[0,1],[.6,1],[.6,0]]],
 'A':[[[0,0],[.3,1],[.6,0]],[[.13,.4],[.47,.4]]],
 'B':[[[0,0],[0,1],[.45,1],[.6,.8],[.45,.5],[0,.5]],[[.45,.5],[.6,.3],[.45,0],[0,0]]],
 'C':[[[.6,.9],[.45,1],[.15,1],[0,.8],[0,.2],[.15,0],[.45,0],[.6,.1]]],
 'D':[[[0,0],[0,1],[.35,1],[.6,.75],[.6,.25],[.35,0],[0,0]]],
 'E':[[[.6,1],[0,1],[0,0],[.6,0]],[[0,.5],[.45,.5]]],
 'G':[[[.6,.9],[.4,1],[.1,1],[0,.8],[0,.2],[.1,0],[.6,0],[.6,.45],[.3,.45]]],
 'I':[[[.3,0],[.3,1]]], 'L':[[[0,1],[0,0],[.6,0]]],
 'M':[[[0,0],[0,1],[.3,.5],[.6,1],[.6,0]]],
 'N':[[[0,0],[0,1],[.6,0],[.6,1]]], 'O':[[[.1,0],[0,.2],[0,.8],[.1,1],[.5,1],[.6,.8],[.6,.2],[.5,0],[.1,0]]],
 'P':[[[0,0],[0,1],[.5,1],[.6,.8],[.6,.6],[.5,.5],[0,.5]]],
 'R':[[[0,0],[0,1],[.5,1],[.6,.8],[.6,.6],[.5,.5],[0,.5]],[[.3,.5],[.6,0]]],
 'S':[[[.6,.9],[.45,1],[.15,1],[0,.8],[.1,.55],[.5,.45],[.6,.2],[.45,0],[.15,0],[0,.1]]],
 'T':[[[0,1],[.6,1]],[[.3,1],[.3,0]]], 'U':[[[0,1],[0,.15],[.15,0],[.45,0],[.6,.15],[.6,1]]],
 'W':[[[0,1],[.1,0],[.3,.5],[.5,0],[.6,1]]], '-':[[[0,.5],[.6,.5]]],
 '/':[[[0,0],[.6,1]]], '.':[[[.3,0],[.31,.01]]], '(': [[[.4,1],[.1,.75],[.1,.25],[.4,0]]], ')': [[[.1,1],[.4,.75],[.4,.25],[.1,0]]],
};
function marking(parent,text,x,y,height,rotation=0,weight=.075,z=1.13) {
  let cursor=0;
  for(const letter of text) {
    for(const path of glyph[letter]||[]) {
      const points=path.map(([px,py])=>{
        const a=cursor+px*height,b=py*height;
        return [x+a*Math.cos(rotation)-b*Math.sin(rotation),y+a*Math.sin(rotation)+b*Math.cos(rotation)];
      });
      strip(parent,`emboss_${text}`,points,weight*height,.09,z,emboss);
    } cursor+=height*.82;
  }
}
marking(lid,'CE',-12,46,3.4,0,.10);
marking(lid,'D-63760',-13,43,1.35,0,.065);
marking(spine,'NTR-006 (EUR)',-5.7,-28,1.05,Math.PI/2,.07,.85);
marking(spine,'WO-02/39451',-8.7,-28,1.05,Math.PI/2,.07,.85);
marking(body,'GB 0412116.6',-23,54.9,1.25,0,.06);
marking(body,'4-3',-3,52.7,1.25,0,.06);
// Recycle triangle consists of three raised arrows; explicit material code matches reference.
const recycle=[[-13.5,-50],[-10,-43.5],[-6.5,-50],[-13.5,-50]];
strip(spine,'recycling_triangle',recycle,.40,.10,.85,emboss);
for(const [x,y,rot] of [[-12,-47,Math.PI/3],[-7.5,-47,-Math.PI/3],[-10,-50,Math.PI]])
  add(spine,'recycling_arrowhead',extrude(polygon([[0,0],[-1.5,.8],[-1.5,-.8]]),.10,0),emboss,x,y,.85,rot);
marking(spine,'5',-10.7,-49,1.6,0,.08,.85);
marking(spine,'PP',-11.5,-55.5,1.8,0,.08,.85);

// Merge static parts by material within each animated panel (twelve draw calls, not hundreds).
function grainUVs(geometry) {
  const pos = geometry.getAttribute('position');
  const uv = new Float32Array(pos.count * 2);
  const a = new T.Vector3(), b = new T.Vector3(), c = new T.Vector3();
  for (let i = 0; i < pos.count; i += 3) {
    a.fromBufferAttribute(pos, i); b.fromBufferAttribute(pos, i + 1); c.fromBufferAttribute(pos, i + 2);
    const normal = b.sub(a).cross(c.sub(a));
    const x = Math.abs(normal.x), y = Math.abs(normal.y), z = Math.abs(normal.z);
    for (let j = i; j < i + 3; j++) {
      // A 12 mm repeat, including along the narrow sides. A top projection
      // alone collapses on those walls and makes the normals flicker on rotation.
      uv[2*j] = (x > y && x > z ? pos.getZ(j) : pos.getX(j)) / 12;
      uv[2*j+1] = (y >= x && y > z ? pos.getZ(j) : pos.getY(j)) / 12;
    }
  }
  return new T.BufferAttribute(uv, 2);
}
const diffusion = await bakeEdgeDiffusion([[body,0],[lid,-67.5]].map(([parent,centreX])=>{
  const group = buckets.get(`${parent.name}:${rim.name}`);
  return {centreX,parts:group.parts.filter((_,i)=>!group.names[i].includes('perimeter'))};
}));
let triangleCount=0;
for(const {parent,material,parts,names} of buckets.values()) {
  const merged=mergeGeometries(parts,false);
  if (material !== exterior) merged.deleteAttribute('uv');
  if (material.userData.authoredTranslucency) merged.setAttribute('uv', grainUVs(merged));
  const geometry=mergeVertices(merged,1e-6); geometry.scale(.001,.001,.001); geometry.normalizeNormals();
  const mesh=new T.Mesh(geometry,material); mesh.name=`${parent.name}_${material.name}`;
  mesh.userData.features=names; parent.add(mesh); triangleCount+=geometry.index.count/3;
  for(const part of parts) part.dispose();
}
for(const part of [spine,lid]) part.position.multiplyScalar(.001);
for(const [parent,name,xyz,dimensions] of [
  [lid,'artwork_front',[-.0675,0,-.0002],[.128,.115]],
  [body,'artwork_back',[0,0,-.0002],[.128,.115]],
  [spine,'artwork_spine',[-.010,0,-.0002],[.018,.115]],
]) {
  const anchor=new T.Object3D(); anchor.name=name; anchor.position.fromArray(xyz);
  anchor.rotation.y=Math.PI; anchor.userData.size=dimensions;
  anchor.userData.normal='Anchor local +Z (panel exterior)'; parent.add(anchor);
}
const mediaHome=new T.Object3D(); mediaHome.name='media_home';
mediaHome.position.fromArray(root.userData.mediaHomeM); body.add(mediaHome);
mediaHome.userData.dimensions=root.userData.mediaDimensionsM;
root.userData.triangles=triangleCount;
root.userData.audit=['two living hinges','manual clip cutouts and spring tongues','asymmetric perimeter and corner gussets',
  'four DS retaining hooks and through-windows','off-center DS grid cradle','right crescent thumb recess',
  'separate upper GBA L supports','mating latch frames and hook','hinge-side loop','outer sleeve with heat welds',
  'embossed CE and model codes','PP recycle arrows'];
root.updateMatrixWorld(true);

// GLTFExporter only needs this FileReader subset for texture-free binary output under Node.
globalThis.FileReader ??= class {
  readAsArrayBuffer(blob) { blob.arrayBuffer().then(result=>{this.result=result;this.onloadend?.();}); }
};
const io = new NodeIO().registerExtensions(ALL_EXTENSIONS);
const doc = await io.readBinary(new Uint8Array(await new GLTFExporter().parseAsync(root,{binary:true,onlyVisible:false})));
const grain = doc.createTexture('satin_mould_grain').setMimeType('image/png')
  .setImage(await readFile(new URL('ds-frost-normal.png', output)));
const edgeLight = doc.createTexture('diffused_interior_relief').setMimeType('image/png').setImage(diffusion);
for (const material of doc.getRoot().listMaterials()) {
  if (material.getExtras().authoredTranslucency) material.setNormalTexture(grain).setNormalScale(.52);
  if (material.getExtras().frostedExterior) {
    material.setBaseColorTexture(edgeLight).setExtras({frostedExterior:true, authoredTranslucency:true});
  }
}
const data = await io.writeBinary(doc);
await mkdir(output,{recursive:true});
await writeFile(new URL('ds-eu.glb',output),Buffer.from(data));
console.log(JSON.stringify({file:'ds-eu.glb',bytes:data.byteLength,triangles:triangleCount,
  meshes:buckets.size,sha256:createHash('sha256').update(Buffer.from(data)).digest('hex')}));
