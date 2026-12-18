/**
 * Photo-reference NTR-005 / CTR-005 cards. Dimensions are mm until export.
 * These are independent reconstructions, not Nintendo factory CAD or scans.
 * Sources, observed features and measurement limits: assets/models/gamecards-reference.md.
 * Run from any directory: node shared/physical-media/tools/make-gamecards.mjs
 */
import * as T from 'three';
import { GLTFExporter } from 'three/addons/exporters/GLTFExporter.js';
import { mergeGeometries, mergeVertices } from 'three/addons/utils/BufferGeometryUtils.js';
import { mkdir, writeFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';

globalThis.FileReader ??= class {
  readAsArrayBuffer(blob) { blob.arrayBuffer().then(result => { this.result = result; this.onloadend?.(); }); }
};
const output = new URL('../assets/models/', import.meta.url);
function poly(points, Type = T.Shape) {
  const s = new Type(); s.moveTo(...points[0]);
  for (const p of points.slice(1)) s.lineTo(...p); s.closePath(); return s;
}
function rounded(w, h, r, x = 0, y = 0, Type = T.Shape) {
  const p = new Type(), a = x-w/2, b = y-h/2;
  p.moveTo(a+r,b); p.lineTo(a+w-r,b); p.quadraticCurveTo(a+w,b,a+w,b+r);
  p.lineTo(a+w,b+h-r); p.quadraticCurveTo(a+w,b+h,a+w-r,b+h);
  p.lineTo(a+r,b+h); p.quadraticCurveTo(a,b+h,a,b+h-r);
  p.lineTo(a,b+r); p.quadraticCurveTo(a,b,a+r,b); p.closePath(); return p;
}
function extrude(shape, depth, bevel = .055) {
  return new T.ExtrudeGeometry(shape, {depth, steps:1, curveSegments:4,
    bevelEnabled:bevel>0, bevelSegments:2, bevelSize:bevel, bevelThickness:bevel});
}
function reflect(geometry,x,y,z) {
  geometry.scale(x,y,z);
  if(x*y*z<0) {
    if(geometry.index) {
      const a=geometry.index.array;for(let i=0;i<a.length;i+=3){const t=a[i+1];a[i+1]=a[i+2];a[i+2]=t;}
    } else for(const attribute of Object.values(geometry.attributes)) {
      const {array,itemSize}=attribute;
      for(let i=0;i<attribute.count;i+=3)for(let k=0;k<itemSize;k++){
        const j=(i+1)*itemSize+k,l=(i+2)*itemSize+k,t=array[j];array[j]=array[l];array[l]=t;
      }
    }
  }
  return geometry;
}
// Front-view outline: broad lower-left radius, small other corner radii.
// CTR-005 has an additional 2 mm upper-right insertion-blocking lug.
function outline(threeDS, rear = false) {
  const p = new T.Shape(); p.moveTo(-13.4,-17.35);
  p.lineTo(15.8,-17.35); p.quadraticCurveTo(16.35,-17.35,16.35,-16.8);
  if (threeDS) {
    p.lineTo(16.35,10.65); p.quadraticCurveTo(16.35,11.45,17.15,11.45);
    p.lineTo(17.85,11.45); p.quadraticCurveTo(18.35,11.45,18.35,12.05);
    p.lineTo(18.35,16.65); p.quadraticCurveTo(18.35,17.35,17.65,17.35);
  } else { p.lineTo(16.35,16.55); p.quadraticCurveTo(16.35,17.35,15.55,17.35); }
  p.lineTo(-15.5,17.35); p.quadraticCurveTo(-16.35,17.35,-16.35,16.5);
  if (rear) {
    // This is on the rear half only: on a front view it is the left edge.
    p.lineTo(-16.35,.15); p.lineTo(-15.3,.15); p.quadraticCurveTo(-14.9,.15,-14.9,-.3);
    p.lineTo(-14.9,-2.4); p.quadraticCurveTo(-14.9,-2.85,-15.3,-2.85);
    p.lineTo(-16.35,-2.85); p.lineTo(-16.35,-11.8);
    p.lineTo(-15.65,-12.4); p.lineTo(-15.65,-14.2);
  }
  p.lineTo(-16.35,-14.35); p.quadraticCurveTo(-16.35,-17.35,-13.4,-17.35);
  p.closePath(); return p;
}
function labelShape(inset = 0, Type = T.Shape) {
  const x=13.9-inset, top=15.7-inset, bottom=-13.9+inset, r=.75;
  const p=new Type(); p.moveTo(-x+r,top); p.lineTo(x-r,top); p.quadraticCurveTo(x,top,x,top-r);
  p.lineTo(x,bottom+r); p.quadraticCurveTo(x,bottom,x-r,bottom);
  p.lineTo(-x+2.1,bottom); p.quadraticCurveTo(-x+1.6,bottom,-x+1.25,bottom+.4);
  p.lineTo(-x+.35,bottom+1.35); p.quadraticCurveTo(-x,bottom+1.7,-x,bottom+2.2);
  p.lineTo(-x,top-r); p.quadraticCurveTo(-x,top,-x+r,top); p.closePath(); return p;
}
// Closed narrow sans-serif contours permit real inset lettering without
// overlapping cutout strokes.
function mouldGlyph(ch) {
  const contours={
    N:[[0,0],[0,1],[.13,1],[.47,.25],[.47,1],[.6,1],[.6,0],[.47,0],[.13,.75],[.13,0]],
    T:[[.23,0],[.23,.87],[0,.87],[0,1],[.6,1],[.6,.87],[.36,.87],[.36,0]],
    C:[[.6,.8],[.47,.8],[.4,.87],[.2,.87],[.13,.75],[.13,.25],[.2,.13],[.4,.13],[.47,.2],[.6,.2],[.49,0],[.12,0],[0,.2],[0,.8],[.12,1],[.49,1]],
    E:[[0,0],[0,1],[.6,1],[.6,.87],[.13,.87],[.13,.57],[.48,.57],[.48,.44],[.13,.44],[.13,.13],[.6,.13],[.6,0]],
    '5':[[0,.48],[0,1],[.6,1],[.6,.87],[.13,.87],[.13,.61],[.43,.61],[.6,.45],[.6,.14],[.46,0],[.1,0],[0,.12],[.08,.23],[.16,.13],[.42,.13],[.47,.19],[.47,.4],[.4,.48]],
    P:[[0,0],[0,1],[.45,1],[.6,.86],[.6,.59],[.45,.45],[.13,.45],[.13,0]],
    R:[[0,0],[0,1],[.45,1],[.6,.86],[.6,.59],[.45,.45],[.6,0],[.46,0],[.31,.45],[.13,.45],[.13,0]],
    A:[[0,0],[.22,1],[.38,1],[.6,0],[.46,0],[.4,.29],[.2,.29],[.14,0]],
  };
  let p=contours[ch]?poly(contours[ch]):null;
  if(ch==='0'||ch==='D') {p=rounded(.6,1,ch==='0'?.18:.1,.3,.5);p.holes.push(rounded(.34,.74,.08,.3,.5,T.Path));}
  if(ch==='P'||ch==='R')p.holes.push(poly([[.13,.58],[.4,.58],[.47,.65],[.47,.8],[.4,.87],[.13,.87]],T.Path));
  if(ch==='A')p.holes.push(poly([[.23,.42],[.37,.42],[.3,.79]],T.Path));
  if(ch==='-')p=rounded(.4,.12,.01,.3,.5);
  if(ch==='.')p=rounded(.13,.13,.01,.3,.065);
  return p;
}

async function build(threeDS) {
  const root=new T.Group(); root.name='media';
  const front=new T.Group(); front.name='front_shell'; root.add(front);
  const rear=new T.Group(); rear.name='rear_shell'; root.add(rear);
  const material=(name,color,roughness,metalness=0)=>{const m=new T.MeshStandardMaterial({color,roughness,metalness});m.name=name;return m;};
  const plastic=material(threeDS?'ctr005_white_polycarbonate':'ntr005_graphite_polycarbonate',threeDS?0xe9e8e1:0x464947,.37);
  const recess=material('recessed_moulding',threeDS?0xc5c6bf:0x2b302c,.5);
  const seam=material('ultrasonic_weld_seam',threeDS?0xbabbb3:0x222622,.56);
  const board=material('green_epoxy_pcb',0x27744d,.47);
  const gold=material('seventeen_gold_plated_contacts',0xd9ad4d,.28,.82);
  const label=material('replaceable_game_label',0xeae9df,.64);
  const buckets=new Map();
  function add(parent,name,geometry,mat,x=0,y=0,z=0,rz=0) {
    geometry.applyMatrix4(new T.Matrix4().makeRotationZ(rz).setPosition(x,y,z));
    if(geometry.index) geometry=geometry.toNonIndexed(); geometry.deleteAttribute('uv');
    const key=`${parent.name}:${mat.name}`;
    if(!buckets.has(key)) buckets.set(key,{parent,mat,parts:[],names:[]});
    const b=buckets.get(key);b.parts.push(geometry);b.names.push(name);
  }
  // Broad core/front shell and thin raised face rim: the paper sits in a real recess.
  add(front,'front_half_shell',extrude(outline(threeDS),1.35,.15),plastic,0,0,.17);
  const face=outline(threeDS);face.holes.push(labelShape(0,T.Path));
  const arrow=poly([[-1.3,-14.8],[1.3,-14.8],[0,-16.0]],T.Path);face.holes.push(arrow);
  add(front,'label_recess_and_insertion_arrow',extrude(face,.08,.05),plastic,0,0,1.77);
  add(front,'recess_floor',extrude(labelShape(),.025,0),recess,0,0,1.749);
  add(front,'debossed_insertion_arrow',extrude(poly([[-1.3,-14.8],[1.3,-14.8],[0,-16.0]]),.015,0),recess,0,0,1.755);
  // Independent, clipped label mesh with ordinary 0..1 UVs. No baked game/logo artwork.
  const labelGeometry=new T.ShapeGeometry(labelShape(.18),12);
  const pos=labelGeometry.getAttribute('position'), uv=labelGeometry.getAttribute('uv');
  for(let i=0;i<pos.count;i++) uv.setXY(i,(pos.getX(i)+13.72)/27.44,1-(pos.getY(i)+13.72)/29.24);
  labelGeometry.translate(0,0,1.786);labelGeometry.scale(.001,.001,.001);
  const labelMesh=new T.Mesh(labelGeometry,label); labelMesh.name='media_label'; root.add(labelMesh);
  // A fine lower front lip is visible on both real cards, interrupted at the shell joins.
  const lip=new T.Shape();lip.moveTo(-16.05,-12.8);lip.lineTo(-16.05,-14.25);
  lip.quadraticCurveTo(-16.05,-17.05,-13.25,-17.05);lip.lineTo(15.55,-17.05);lip.lineTo(15.55,-14.6);
  lip.lineTo(15.43,-14.6);lip.lineTo(15.43,-16.93);lip.lineTo(-13.25,-16.93);
  lip.quadraticCurveTo(-15.93,-16.93,-15.93,-14.25);lip.lineTo(-15.93,-12.8);lip.closePath();
  add(front,'lower_front_mould_join',extrude(lip,.008,0),seam,0,0,1.88);

  // Rear half: actual open connector bay, not gold painted onto a solid rectangle.
  // Shape holes intersecting the exterior are avoided by tracing the complete boundary.
  // Rear shell rests above the bay; side piers are separately contoured below it.
  const top=new T.Shape();top.moveTo(-16.35,-7.15);top.lineTo(16.35,-7.15);
  if(threeDS){top.lineTo(16.35,10.65);top.quadraticCurveTo(16.35,11.45,17.15,11.45);top.lineTo(17.85,11.45);top.quadraticCurveTo(18.35,11.45,18.35,12.05);top.lineTo(18.35,16.65);top.quadraticCurveTo(18.35,17.35,17.65,17.35);}
  else{top.lineTo(16.35,16.55);top.quadraticCurveTo(16.35,17.35,15.55,17.35);}
  top.lineTo(-15.5,17.35);top.quadraticCurveTo(-16.35,17.35,-16.35,16.5);
  top.lineTo(-16.35,.15);top.lineTo(-15.3,.15);top.quadraticCurveTo(-14.9,.15,-14.9,-.3);
  top.lineTo(-14.9,-2.4);top.quadraticCurveTo(-14.9,-2.85,-15.3,-2.85);top.lineTo(-16.35,-2.85);top.closePath();
  // Rear coordinates stay in front orientation; Z is mirrored to face -Z.
  const rearAdd=(name,g,mat=plastic,x=0,y=0,z=0)=>{reflect(g,1,1,-1);add(rear,name,g,mat,x,y,-z);};
  rearAdd('rear_top_shell_with_eject_latch_notch',extrude(top,1.35,.15),plastic,0,0,.17);
  const rearFace=top.clone();rearFace.holes.push(rounded(27.2,19.7,1.2,0,5.1,T.Path));
  rearAdd('rear_face_with_sunken_stamp_panel',extrude(rearFace,.08,.05),plastic,0,0,1.77);
  const right=poly([[13.55,-7.15],[16.35,-7.15],[16.35,-16.8],[15.8,-17.35],[13.55,-17.35]]);
  const left=new T.Shape();left.moveTo(-16.35,-7.15);left.lineTo(-13.55,-7.15);left.lineTo(-13.55,-17.35);
  left.quadraticCurveTo(-16.35,-17.35,-16.35,-14.35);left.lineTo(-15.65,-14.2);left.lineTo(-15.65,-12.4);left.lineTo(-16.35,-11.8);left.closePath();
  rearAdd('connector_right_shoulder',extrude(right,1.59,.13),plastic,0,0,.17);
  rearAdd('connector_keyed_left_shoulder',extrude(left,1.59,.13),plastic,0,0,.17);
  // Seventeen individual contact pads and eighteen protecting ribs including edge ribs.
  rearAdd('exposed_green_pcb',extrude(rounded(26.9,8.5,.18),.35,.025),board,0,-11.6,.29);
  for(let i=0;i<17;i++) {
    const x=(i-8)*1.49, long=[0,8,16].includes(i), h=long?5.55:4.8;
    rearAdd(`contact_${String(i+1).padStart(2,'0')}${long?'_extended':''}`,extrude(rounded(.99,h,.065),.035,.012),gold,x,-11.9-(long?.375:0),.67);
    // Each contact extends behind the upper separator root into the green board.
    rearAdd(`contact_${i+1}_neck`,extrude(rounded(.48,1.05,.06),.025,0),gold,x,-8.98,.665);
  }
  for(let i=0;i<18;i++) {
    const x=(i-8.5)*1.49;
    const rib=poly([[-.19,-17.3],[.19,-17.3],[.23,-7.55],[-.23,-7.55]]);
    rearAdd(`contact_separator_rib_${String(i+1).padStart(2,'0')}`,extrude(rib,.90,.055),plastic,x,0,.78);
    // The end ramps are real geometry and guide the console spring contacts.
    const ramp=new T.BufferGeometry();const q=[x-.19,-17.35,-.45,x+.19,-17.35,-.45,x+.19,-16.6,-1.73,x-.19,-16.6,-1.73];
    ramp.setAttribute('position',new T.Float32BufferAttribute(q,3));ramp.setIndex([0,1,2,0,2,3]);ramp.computeVertexNormals();
    add(rear,`separator_tip_ramp_${i+1}`,ramp,plastic);
  }
  // Mid-thickness weld line is inset so it catches light as a narrow two-shell seam.
  const weld=outline(threeDS);const weldInner=outline(threeDS);
  const inner=poly(weldInner.getPoints(24).map(p=>[p.x*.985,p.y*.987]),T.Path);weld.holes.push(inner);
  add(root,'midplane_weld_channel',extrude(weld,.07,0),seam,0,0,-.035);
  const pad=rounded(27.2,19.7,1.2,0,5.1);
  const stampShapes=[];
  const code=threeDS?'CTR-005 PAT. PEND.':'NTR-005 PAT. PEND.', height=1.55, advance=1.14;
  let cursor=-(code.length*advance-.35)/2;
  for(const ch of code){
    const glyph=mouldGlyph(ch);
    if(glyph){
      const transform=p=>poly(p.getPoints(4).map(v=>[-cursor-v.x*height,2.65+v.y*height]),T.Path);
      const shape=new T.Shape(transform(glyph).getPoints());shape.holes=glyph.holes.map(transform);stampShapes.push(shape);
    }cursor+=advance;
  }
  for(const s of stampShapes) pad.holes.push(new T.Path(s.getPoints()));
  rearAdd('rear_model_panel',extrude(pad,.055,0),plastic,0,0,1.735);
  for(const s of stampShapes) {
    rearAdd('debossed_model_code',extrude(s,.008,0),recess,0,0,1.737);
    for(const h of s.holes) {
      const contour=h.getPoints(),island=new T.Shape(contour);
      rearAdd('model_code_counter',extrude(island,.055,0),plastic,0,0,1.735);
    }
  }
  let tris=0;
  for(const {parent,mat,parts,names} of buckets.values()){
    const g=mergeVertices(mergeGeometries(parts,false),1e-6);g.scale(.001,.001,.001);
    const mesh=new T.Mesh(g,mat);mesh.name=`${parent.name}_${mat.name}`;mesh.userData.features=names;parent.add(mesh);tris+=g.index.count/3;
  }
  root.userData={
    provenance:'Independent photo-reference reconstruction; not OEM CAD or scan.',
    license:'AGPL-3.0',model:threeDS?'CTR-005':'NTR-005',dimensionsMm:[threeDS?35:33,35,3.8],
    measurementNote:'Nominal external dimensions; internal feature placements estimated from photographs, tolerance approximately 0.4 mm.',
    labelNode:'media_label',labelPlane:{center:[0,.0009,.001786],size:[.02744,.02924],normal:'+Z',clippedLowerLeft:true},
    contacts:17,contactSeparatorRibs:18,upperRightLug:threeDS,externalScrews:0,triangles:tris+labelGeometry.index.count/3,
    reference:'https://www.gameverifying.com/wiki/cart-based-systems/'+(threeDS?'3ds':'nds'),
    audit:['asymmetric rounded outline','upper-right 3DS key lug where applicable','two welded shell halves','eject latch side notch','lower edge key','separate recessed clipped-corner paper label','front insertion triangle','open PCB bay','seventeen gold pads','extended end and centre contacts','eighteen bevelled separator ribs','sloped separator tips','green epoxy PCB','model and patent marks']
  };
  const bytes=Buffer.from(await new GLTFExporter().parseAsync(root,{binary:true,onlyVisible:false}));
  // The actual DS runtime is the author's CC BY asset adapted by adapt-ds-card.mjs.
  // Retain this independent reconstruction solely as an opt-in comparison artifact.
  const name=threeDS?'3ds-card.glb':'ds-card.reference.glb';
  const target=threeDS?output:new URL('../test-output/research/',import.meta.url);
  await mkdir(target,{recursive:true});await writeFile(new URL(name,target),bytes);
  console.log(JSON.stringify({name,bytes:bytes.length,triangles:tris,meshes:buckets.size+1,sha256:createHash('sha256').update(bytes).digest('hex')}));
}
if(process.argv.includes('--reference-ds'))await build(false);
await build(true);
