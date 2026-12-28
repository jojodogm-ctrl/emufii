import * as THREE from 'three';
import { fitRetailFace } from './retail-formats.js';
import { retailAssets } from './retail-assets.js';
import { fitSpine, spineAspect } from './spine.js';
import { shelfInk } from './shelf-ink.js';
import { cartridgeSlotScale, seatedCartridgeScale } from './cartridge-slot.js';
import { cardboardCase } from './cardboard.js';
import nesCaseAsset from '../assets/models/nes-carton.glb';
import snesCaseAsset from '../assets/models/snes-carton.glb';
import n64CaseAsset from '../assets/models/n64-carton.glb';
import gbCaseAsset from '../assets/models/gb-carton.glb';
import gbaCaseAsset from '../assets/models/gba-carton.glb';
import nesCardAsset from '../assets/models/nes-card.glb';
import snesCardAsset from '../assets/models/snes-card.glb';
import n64CardAsset from '../assets/models/n64-card.glb';
import gbCardAsset from '../assets/models/gb-card.glb';
import gbaCardAsset from '../assets/models/gba-card.glb';
import { GC_BOOKLET, matchedBooklet, bookletCover } from './gc-booklets.js';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import cdAsset from '../assets/models/cd-animated.glb';
import discAsset from '../assets/models/cd-disc.glb';
import ps2Asset from '../assets/models/ps2-pal.glb';
import gcAsset from '../assets/models/gc-retail.glb';
import gcDiscAsset from '../assets/models/gc-disc.glb';
import wiiAsset from '../assets/models/wii-retail.glb';
import wiiuAsset from '../assets/models/wiiu-retail.glb';
import umdCaseAsset from '../assets/models/psp-retail.glb';
import switchCaseAsset from '../assets/models/switch-retail.glb';
import umdAsset from '../assets/models/psp-umd.glb';
import switchCardAsset from '../assets/models/switch-card.glb';
import dsAsset from '../assets/models/ds-eu.glb';
import threeDSAsset from '../assets/models/3ds-oem.glb';
import dsCardAsset from '../assets/models/ds-card.glb';
import threeDSCardAsset from '../assets/models/3ds-card.glb';
import { isRoundDisc, frameAt, stackedFrameAt, stackedTimeline, bayFrameAt, cartridgeSeat, cartridgeFeel, cartridgeFrameAt, SINGLE_CARTRIDGE, safeTextureSource, wrapRegions, phase } from './profiles.js';

export const paper = (map) => new THREE.MeshStandardMaterial({ map, roughness: .66, metalness: .02 });
export const plastic = (color, roughness = .35) => new THREE.MeshStandardMaterial({ color, roughness, metalness: .05 });

export function plane(parent, width, height, material, x = 0, y = 0, z = 0, flip = false) {
  const mesh = new THREE.Mesh(new THREE.PlaneGeometry(width, height), material);
  mesh.position.set(x, y, z);
  if (flip) mesh.rotation.y = Math.PI;
  parent.add(mesh);
  return mesh;
}

export function canvasTexture(canvas) {
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  return texture;
}

function fallbackTexture(profile, title, kind) {
  const canvas = document.createElement('canvas');
  if (profile.shape === 'carton' && kind !== 'media') {
    canvas.width = canvas.height = 1;
    canvas.getContext('2d').fillRect(0, 0, 1, 1);
    return canvasTexture(canvas);
  }
  canvas.width = kind === 'spine' ? Math.round(1024 * spineAspect(profile)) : 768;
  canvas.height = 1024;
  const context = canvas.getContext('2d');
  context.fillStyle = '#f3f6f9';
  context.fillRect(0, 0, canvas.width, canvas.height);
  if (kind === 'spine') {
    context.translate(canvas.width / 2, 60);
    context.rotate(Math.PI / 2);
    context.fillStyle = '#36495c';
    context.font = '500 30px sans-serif';
    context.fillText(title.slice(0, 52), 0, 10, 900);
    return canvasTexture(canvas);
  }
  context.fillStyle = profile.accent;
  context.fillRect(0, 0, 768, 105);
  context.fillStyle = '#fff';
  context.font = '500 36px sans-serif';
  context.fillText(profile.name, 48, 67, 670);
  context.strokeStyle = '#d8e2eb';
  context.lineWidth = 2;
  for (let i = 0; i < 5; i++) {
    context.beginPath();
    context.arc(610, 365, 90 + i * 44, 0, Math.PI * 2);
    context.stroke();
  }
  context.fillStyle = '#24394f';
  context.font = '600 52px sans-serif';
  const words = title.slice(0, 140).split(/\s+/);
  let line = '', y = 610;
  for (const word of words) {
    if (context.measureText(`${line} ${word}`).width > 660 && line) {
      context.fillText(line, 48, y, 670); line = word; y += 65;
    } else line += `${line ? ' ' : ''}${word}`;
    if (y > 805) break;
  }
  context.fillText(line, 48, y, 670);
  context.fillStyle = '#8599aa';
  context.font = '500 25px sans-serif';
  context.fillText(kind === 'back' ? profile.name : 'EMUFII', 48, 958);
  return canvasTexture(canvas);
}

async function imageTexture(source, wait, signal) {
  const url = safeTextureSource(source);
  if (!url || signal?.aborted) return null;
  return new Promise(resolve => {
    const image = new Image();
    const finish = texture => {
      clearTimeout(timer);
      signal?.removeEventListener('abort', abort);
      image.onload = image.onerror = null;
      if (!texture) image.removeAttribute('src');
      resolve(texture);
    };
    const abort = () => finish(null);
    const timer = setTimeout(() => {
      console.warn(`artwork not decoded within ${wait} ms`);
      finish(null);
    }, wait);
    image.onload = () => {
      if (image.width < 1 || image.height < 1 || image.width * image.height > 24_000_000) { finish(null); return; }
      const texture = new THREE.Texture(image);
      texture.colorSpace = THREE.SRGBColorSpace;
      texture.needsUpdate = true;
      finish(texture);
    };
    image.onerror = abort;
    signal?.addEventListener('abort', abort, { once: true });
    image.src = url;
  });
}

export async function texturesFor(profile, payload, signal) {
  const stacked = ['upper', 'lower', 'bay'].includes(payload.view);
  const wait = stacked ? STACKED_ART_MS : 900;
  const art = payload.artwork || {};
  const mediaOnly = payload.view === 'upper' && profile.shape !== 'cd';
  if (mediaOnly) {
    const media = await imageTexture(art.media, wait, signal);
    if (media) return { media };
    if (payload.staged && safeTextureSource(art.media)) throw new Error('Staged media artwork unavailable');
  }
  const sides = mediaOnly ? ['front'] : ['front', 'back', 'spine'];
  const slots = mediaOnly ? ['front', 'full'] : [...sides, 'media', 'full'];
  if (!mediaOnly && art.inkFace) slots.push('inkFace');
  if (!mediaOnly && art.inkSpine) slots.push('inkSpine');
  const entries = await Promise.all(slots.map(async key => [key, await imageTexture(art[key], wait, signal)]));
  const textures = Object.fromEntries(entries);
  if (profile.model === 'gc-retail' && payload.view !== 'upper' && matchedBooklet(payload) && !signal?.aborted) {
    textures.booklet = canvasTexture(bookletCover(payload.title));
  }
  if (profile.shape === 'retail') for (const side of ['front', 'back']) {
    const original = textures[side];
    const fitted = original && fitRetailFace(original.image, profile.print);
    if (!fitted) continue;
    original.dispose();
    textures[side] = canvasTexture(fitted);
  }
  if (!textures.media && profile.shape === 'retail' && profile.media === 'card' && art.mediaPhoto) {
    textures.mediaPhoto = await imageTexture(art.mediaPhoto, wait, signal);
  }
  if (textures.spine) {
    const canvas = fitSpine(textures.spine.image, spineAspect(profile));
    textures.spine.dispose();
    textures.spine = canvas ? canvasTexture(canvas) : null;
  }
  if (textures.full) {
    const regions = wrapRegions(textures.full.image.width, textures.full.image.height, profile.depth / (2 * profile.width + profile.depth), profile.print);
    if (regions) {
      for (const key of sides) if (!textures[key]) {
        if (key === 'spine') {
          const strip = fitSpine(textures.full.image, spineAspect(profile), regions.spine);
          if (strip) textures.spine = canvasTexture(strip);
          continue;
        }
        const texture = textures.full.clone();
        texture.offset.x = regions[key][0]; texture.repeat.x = regions[key][1];
        texture.needsUpdate = true;
        textures[key] = texture;
      }
    }
  }
  const anchored = (payload.view === 'lower' || payload.view === 'bay') && payload.layout?.lower?.slot;
  const missingCover = !textures.front && (safeTextureSource(art.front) || safeTextureSource(art.full));
  const missingMedia = !textures.media && safeTextureSource(art.media);
  if (signal?.aborted || ((payload.staged || anchored) && missingCover) || (payload.staged && missingMedia)) {
    for (const texture of Object.values(textures)) texture?.dispose();
    throw new Error('Physical media artwork unavailable');
  }
  if (!textures.media && textures.front && (stacked || payload.host === 'shelf' || profile.media === 'umd')) {
    textures.media = textures.front.clone();
    textures.media.needsUpdate = true;
  }
  if (textures.inkFace || textures.inkSpine) {
    for (const key of sides) {
      const insert = key === 'spine' ? textures.inkSpine : textures.inkFace;
      if (!textures[key] && insert) {
        textures[key] = insert.clone();
        textures[key].userData.shelfInk = true;
      }
    }
    textures.inkFace?.dispose();
    textures.inkSpine?.dispose();
    delete textures.inkFace;
    delete textures.inkSpine;
  }
  for (const key of mediaOnly ? ['media'] : [...sides, 'media']) {
    if (!textures[key] && (profile.media !== 'gba' || key === 'media')) textures[key] = fallbackTexture(profile, payload.title, key);
  }
  return textures;
}

export async function loadModel(asset) {
  let buffer;
  if (asset.startsWith('data:')) {
    const text = atob(asset.slice(asset.indexOf(',') + 1));
    const bytes = new Uint8Array(text.length);
    for (let i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i);
    buffer = bytes.buffer;
  } else {
    const response = await fetch(asset);
    if (!response.ok) throw new Error(`Could not load model: ${asset}`);
    buffer = await response.arrayBuffer();
  }
  const scene = (await new GLTFLoader().parseAsync(buffer, '')).scene;
  scene.traverse(child => {
    // The outside wall already carries the diffused image of the pieces behind
    // it. Keep later transparent draws from painting their sharp edges over it.
    if (child.material?.userData.frostedExterior) child.material.depthWrite = true;
  });
  return scene;
}

function ring(parent, inner, outer, material, z) {
  const mesh = new THREE.Mesh(new THREE.RingGeometry(inner, outer, 80), material);
  // RingGeometry's planar UVs preserve the circular printed label.
  mesh.position.z = z;
  parent.add(mesh);
  return mesh;
}

export function makeDisc(profile, textures, jewel) {
  const group = new THREE.Group();
  const disc = jewel.getObjectByName('media');
  disc.removeFromParent();
  disc.position.set(0, 0, 0);
  const scale = profile.width / (profile.shape === 'cd' ? .142 : .135);
  const diameter = (profile.discDiameterM || .12) * scale;
  disc.scale.setScalar(scale);
  if (['wii-retail', 'wiiu-retail'].includes(profile.model) || profile.media === 'mini-disc') disc.traverse(child => {
    if (!child.isMesh || !child.material?.isMeshStandardMaterial) return;
    // A drive disc still reflects the diffuse studio in scenes without an environment map.
    child.material = child.material.clone(); child.material.metalness = .52;
  });
  group.add(disc);
  if (profile.media === 'mini-disc') {
    ring(group, .0095 * scale, .0395 * scale, paper(textures.media), .00063 * scale);
  } else {
    ring(group, diameter * .098, diameter * .479, paper(textures.media), .017);
    ring(group, diameter * .065, diameter * .097, plastic(0xd1dce7, .15), .019);
  }
  return group;
}

export function detailedCase(profile, textures, model, shelf = false) {
  const group = new THREE.Group(); group.add(model);
  const source = model.children[0];
  const spec = source.userData;
  const scale = profile.width / (spec.closedBounds?.width || spec.dimensionsMm.width / 1000);
  model.scale.setScalar(scale);
  for (const key of ['front', 'back', 'spine']) {
    const existing = spec.artwork?.[key] && model.getObjectByName(spec.artwork[key]);
    // As the shelf prints it: unlit, the scan cut to the face's own shape rather than stretched over it.
    const print = map => map?.userData.shelfInk ? shelfInk(map) : shelf ? printed(map) : paper(map);
    if (existing) {
      textures[key] ??= existing.material.map.clone();
      if (spec.packaging === 'cardboard' || profile.shape === 'retail') { textures[key].flipY = false; textures[key].needsUpdate = true; }
      if (shelf && key !== 'spine') cropToFace(textures[key], existing);
      existing.material = print(textures[key]);
      if (spec.packaging !== 'cardboard') addReverse(existing);
    } else {
      const slot = spec[`${key}Plane`];
      if (shelf && key !== 'spine') cropTo(textures[key], slot.size[0] / slot.size[1]);
      const face = plane(model.getObjectByName(slot.parent), ...slot.size, print(textures[key]), ...slot.center, slot.normal === '-Z');
      addReverse(face);
    }
  }
  if (spec.packaging === 'cardboard') return cardboardCase(group, model, spec, scale, profile.returnTray);
  const pivots = ['case_spine', 'case_lid'].map(name => model.getObjectByName(name));
  return {
    group, modelScale: scale,
    mediaHome: new THREE.Vector3(...(spec.mediaHomeM || spec.mediaHome)).multiplyScalar(scale),
    setOpen(fraction) {
      if (spec.closedAngles) for (const pivot of pivots) {
        pivot.rotation.y = THREE.MathUtils.lerp(spec.closedAngles[pivot.name], .20, fraction);
      } else {
        pivots[0].rotation.y = spec.articulation.openRadians * spec.articulation.spineWeight * fraction;
        pivots[1].rotation.y = spec.articulation.openRadians * spec.articulation.lidWeight * fraction;
      }
    },
  };
}

/** The unprinted back of a paper sleeve, seen through a case's windows: white, its print barely showing through. */
function addReverse(face) {
  const { map } = face.material;
  const material = new THREE.MeshStandardMaterial({ color: 0xe9e8e1, roughness: .85, side: THREE.BackSide });
  material.userData.sleeveReverse = true;
  if (map && !map.userData.shelfInk) {
    material.map = map;
    material.onBeforeCompile = shader => {
      shader.fragmentShader = shader.fragmentShader.replace('#include <map_fragment>',
        `diffuseColor.rgb *= mix(vec3(1.), texture2D(map, vMapUv).rgb, ${SHOW_THROUGH});`);
    };
  }
  const reverse = new THREE.Mesh(face.geometry, material);
  reverse.position.copy(face.position);
  reverse.quaternion.copy(face.quaternion);
  reverse.scale.copy(face.scale);
  face.parent.add(reverse);
}

/** The shelf's printed face: the scan's own colours, no light on it (KHR_materials_unlit there). */
function printed(map) {
  return new THREE.MeshBasicMaterial({ map });
}

/** Centred and cut to the face's proportions, as the shelf cuts its face bitmaps. */
function cropTo(texture, aspect) {
  const image = texture?.image;
  if (!image?.width || !image?.height || !(aspect > 0) || texture.repeat.x !== 1 || texture.repeat.y !== 1) return;
  const ratio = image.width / image.height;
  if (ratio > aspect) { texture.repeat.x = aspect / ratio; texture.offset.x = (1 - texture.repeat.x) / 2; }
  else { texture.repeat.y = ratio / aspect; texture.offset.y = (1 - texture.repeat.y) / 2; }
  texture.needsUpdate = true;
}

function cropToFace(texture, mesh) {
  const geometry = mesh.geometry;
  if (!geometry) return;
  geometry.computeBoundingBox();
  const size = geometry.boundingBox.getSize(new THREE.Vector3());
  // A face lies in its own XY plane, thin along Z.
  if (size.z < Math.min(size.x, size.y) && size.y > 0) cropTo(texture, size.x / size.y);
}

// DS, 3DS and keep cases are 135 mm wide; narrower handheld formats carry their own width.
const CASE_WIDTH_M = .135;
const SHOW_THROUGH = '.12';

function emptyCase(profile, group) {
  return { group, modelScale: profile.width / (profile.caseWidthM ?? CASE_WIDTH_M), mediaHome: new THREE.Vector3(), setOpen() {} };
}

export function gameCard(model, textures, scale) {
  const group = new THREE.Group(); group.add(model);
  model.scale.setScalar(scale);
  const label = model.getObjectByName('media_label');
  if (!label) throw new Error('Game card label geometry missing');
  textures.media.flipY = false;
  textures.media.needsUpdate = true;
  label.material = paper(textures.media);
  return group;
}

export function jewelCase(profile, textures, jewel) {
  const group = new THREE.Group();
  group.add(jewel);
  const scale = profile.width / .142;
  jewel.scale.setScalar(scale);
  const lid = jewel.getObjectByName('case_lid');
  plane(lid, .1195, .1195, paper(textures.front), .068, 0, .0042);
  plane(lid, .1195, .1195, paper(textures.front), .068, 0, .0025, true);
  plane(jewel, .13, .118, paper(textures.back), 0, 0, -.00015, true);
  const spine = plane(jewel, .009, .119, paper(textures.spine), -.0711, 0, .0052);
  spine.rotation.y = -Math.PI / 2;
  return { group, setOpen: f => { lid.rotation.y = -1.84 * f; }, mediaHome: new THREE.Vector3(0, 0, .0066 * scale) };
}

const sharedModels = new Map();
const sharedResources = new WeakSet();

/**
 * A model parsed once per page and cloned for each scene. The two-screen launch parses them while the player
 * browses, so pressing A only dresses them; the clones share geometry and materials, which a scene never frees.
 */
function sharedModel(asset, shelf = false) {
  const id = shelf ? `${asset}#shelf` : asset;
  if (!sharedModels.has(id)) {
    sharedModels.set(id, loadModel(asset).then(model => {
      // The panel's case as the shelf builds its own (shelf.mjs, ShelfStage): the clear outer sleeve dropped, the
      // plastics made dense the same way, nothing toned. The scene takes the carousel's case over and hands it
      // back, and only drawn alike do the two not show where one stops and the other starts.
      if (shelf) {
        const sleeves = [];
        model.traverse(child => { if (child.isMesh && /sleeve/.test(child.material?.name || '')) sleeves.push(child); });
        for (const sleeve of sleeves) sleeve.removeFromParent();
      }
      model.traverse(child => {
        if (child.geometry) sharedResources.add(child.geometry);
        for (const material of [child.material].flat().filter(Boolean)) {
          if (sharedResources.has(material)) continue;
          if (shelf) {
            // The closed Filament shelf uses the baked diffusion of the DS edges.
            if (material.userData.frostedExterior) material.transmission = 0;
            // The shelf's models are written without the extensions the shelf build does not know (clearcoat,
            // ior): Filament draws them as plain glTF metal and roughness.
            if (material.isMeshPhysicalMaterial) { material.clearcoat = 0; material.ior = 1.5; material.sheen = 0; material.specularIntensity = 1; material.specularColor?.setRGB(1, 1, 1); }
            if (material.transparent && !material.userData.authoredTranslucency) {
              if (material.opacity >= SHELF_SOLID_FROM) { material.transparent = false; material.opacity = 1; material.depthWrite = true; }
              else material.opacity = 1 - (1 - material.opacity) * SHELF_CLEARNESS_KEPT;
            }
            sharedResources.add(material);
            for (const value of Object.values(material)) if (value?.isTexture) sharedResources.add(value);
            continue;
          }
          // Over a darkened library the white plastic glared: toned down once, here, where only the two-screen
          // launch reads its models. Printed faces are replaced by each scene and keep their colours.
          // The clear sleeve over the cover is thinned instead: toned too, it laid a grey haze over the art. The
          // sleeve alone, by name: the DS shell is see-through too, and thinned with it, its hinge and tray vanished.
          if (material.name?.includes('sleeve')) material.opacity *= FILM_KEPT;
          else if (material.color && !material.userData.authoredTranslucency && !material.userData.keepWhite && !material.name?.startsWith('artwork_')) material.color.multiplyScalar(PLASTIC_TONE);
          sharedResources.add(material);
          for (const value of Object.values(material)) if (value?.isTexture) sharedResources.add(value);
        }
      });
      return model;
    }));
  }
  return sharedModels.get(id).then(model => model.clone(true));
}

export function assetsFor(profile) {
  const caseAssets = {
    'nes-carton': nesCaseAsset, 'snes-carton': snesCaseAsset, 'n64-carton': n64CaseAsset,
    'gb-carton': gbCaseAsset, 'gba-carton': gbaCaseAsset, 'gc-retail': gcAsset,
    'wii-retail': wiiAsset, 'wiiu-retail': wiiuAsset, 'psp-retail': umdCaseAsset,
    'switch-retail': switchCaseAsset, 'ps2-pal': ps2Asset, 'ds-eu': dsAsset, '3ds-oem': threeDSAsset, jewel: cdAsset,
  };
  const cardAssets = {
    nes: nesCardAsset, snes: snesCardAsset, n64: n64CardAsset, gb: gbCardAsset, gba: gbaCardAsset,
    '3ds': threeDSCardAsset, ds: dsCardAsset, umd: umdAsset, switch: switchCardAsset,
  };
  const optical = isRoundDisc(profile);
  return {
    box: caseAssets[profile.model] || retailAssets[profile.model],
    media: profile.shape === 'cd' ? null : profile.media === 'mini-disc' ? gcDiscAsset : optical ? discAsset : cardAssets[profile.media],
  };
}

/** Parses ahead what a two-screen launch of this console will need on this screen. */
export function preloadStacked(profile, view) {
  if (!profile.model) return Promise.resolve();
  const { box, media } = assetsFor(profile);
  const wanted = view === 'upper' && profile.shape !== 'cd' ? [media] : [box, media];
  return Promise.all(wanted.filter(Boolean).map(asset => sharedModel(asset, (view === 'lower' || view === 'bay') && asset === box))).then(() => undefined, () => undefined);
}

export async function createScene(host, profile, payload, signal) {
  const stacked = ['upper', 'lower', 'bay'].includes(payload.view);
  // The panel's scene starts and ends on the carousel's own case: lit, toned and built as the shelf's Filament view.
  // One screen's carousel too, where the bay's scene opens it.
  const shelfLook = (payload.view === 'lower' || payload.view === 'bay') && profile.shape !== 'cd';
  const optical = isRoundDisc(profile);
  const assets = assetsFor(profile);
  const load = stacked ? sharedModel : loadModel;
  // The upper screen never shows the case, only its media.
  const mediaOnly = payload.view === 'upper' && profile.shape !== 'cd';
  const resources = await Promise.allSettled([
    texturesFor(profile, payload, signal),
    mediaOnly ? Promise.resolve(new THREE.Group()) : shelfLook ? sharedModel(assets.box, true) : load(assets.box),
    assets.media ? load(assets.media) : Promise.resolve(null),
  ]);
  const releaseAssets = () => {
    if (resources[0].status === 'fulfilled') for (const texture of Object.values(resources[0].value)) texture?.dispose();
    for (const result of resources.slice(1)) if (result.status === 'fulfilled' && result.value) disposeObject(result.value);
  };
  if (signal?.aborted || resources.some(result => result.status === 'rejected')) {
    releaseAssets();
    throw new Error('Physical media assets unavailable');
  }
  const textures = resources[0].value, box = resources[1].value, card = resources[2].value;
  let renderer;
  try {
    renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: stacked ? 'high-performance' : 'low-power' });
  } catch (error) {
    releaseAssets();
    throw error;
  }
  // Over the library it takes the carousel's sharp case over in place, so it draws at the screen's own density:
  // at 1.4 the box visibly softened as the scene began. No shadows there, which the dark under it never showed.
  const shelfPose = payload.layout?.lower?.slot?.pose;
  renderer.setPixelRatio(stacked ? (window.devicePixelRatio || 1) : Math.min(window.devicePixelRatio || 1, 1.75));
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  // The shelf's Filament view maps its light linearly; ACES washed the same sleeve out the moment it took over.
  // The shelf draws to an sRGB swap chain with no post-processing at all: no tone mapping.
  renderer.toneMapping = shelfLook ? THREE.NoToneMapping : stacked ? THREE.LinearToneMapping : THREE.ACESFilmicToneMapping;
  // Over the library it takes the carousel's case over in place: as bright as the shelf draws it, no brighter.
  renderer.toneMappingExposure = stacked ? .98 : 1.18;
  // Shadows wherever the case shows: without them its light plastic read as flat panels, clips and tray gone.
  // The upper screen only ever holds the thin media.
  const shadowed = !stacked || (payload.view === 'lower' && !shelfLook);
  renderer.shadowMap.enabled = shadowed;
  renderer.shadowMap.type = stacked ? THREE.PCFShadowMap : THREE.PCFSoftShadowMap;
  host.appendChild(renderer.domElement);
  const scene = new THREE.Scene();
  const camera = new THREE.OrthographicCamera(-4, 4, 3, -3, .1, 40);
  camera.position.set(0, 0, 12);
  const shelfLights = shelfLook ? addShelfLight(scene) : [];
  const sky = new THREE.HemisphereLight(0xf5faff, 0x8097af, 1.5);
  const key = new THREE.DirectionalLight(0xfff8ee, 3.4);
  key.position.set(-3, 6, 8);
  key.castShadow = shadowed;
  key.shadow.mapSize.set(1024, 1024);
  Object.assign(key.shadow.camera, { left: -5, right: 5, top: 5, bottom: -5, near: .1, far: 22 });
  key.shadow.bias = -.00015; key.shadow.normalBias = .009;
  const fill = new THREE.DirectionalLight(0xa1dbff, 1.1);
  fill.position.set(5, 2, -3);
  scene.add(sky, key, fill);
  // Under the shelf's light the media came out as dark as a case's inside, and was handed over so, a 3DS cartridge
  // grey against the session screen: lifted out of its case it is lit as the media always is, the case keeping the
  // shelf's. Both sets stay in the scene, only their strength moves, so no frame compiles a program of its own.
  const mediaLights = shelfLook ? [sky, key, fill] : [];
  for (const light of [...shelfLights, ...mediaLights]) light.userData.strength = light.intensity;
  const lightMedia = k => {
    for (const light of shelfLights) light.intensity = light.userData.strength * (1 - k);
    for (const light of mediaLights) light.intensity = light.userData.strength * k;
  };
  lightMedia(0);
  // The sleeve is seen at an angle as the case turns open: sharp there too, as on the shelf.
  if (stacked) for (const texture of Object.values(textures)) if (texture) texture.anisotropy = renderer.capabilities.getMaxAnisotropy();
  let observer;
  try {
    const packaging = mediaOnly ? emptyCase(profile, box)
      : profile.shape === 'cd' ? jewelCase(profile, textures, box) : detailedCase(profile, textures, box, shelfLook);
    const media = optical ? makeDisc(profile, textures, card || box) : gameCard(card, textures, packaging.modelScale);
    const caseGroup = packaging.group;
    if (textures.booklet && !mediaOnly) {
      const { size, thickness, center } = GC_BOOKLET;
      const edge = plastic(0xefede7, .85);
      const book = new THREE.Mesh(new THREE.BoxGeometry(...size, thickness), [edge, edge, edge, edge, paper(textures.booklet), edge]);
      book.position.set(...center);
      box.getObjectByName('case_lid').add(book);
    }
    // The white inner sheets each scene adds behind the case's windows get the plastic's tone as well.
    if (stacked && !shelfLook) caseGroup.traverse(child => {
      const material = child.isMesh && !sharedResources.has(child.material) ? child.material : null;
      if (material && !material.map && material.color) material.color.multiplyScalar(PLASTIC_TONE);
    });
    scene.add(caseGroup, media);
    for (const model of [caseGroup, media]) model.traverse(child => {
      if (!child.isMesh) return;
      const transparentFilm = child.material?.transparent && child.material.opacity < .3;
      child.castShadow = shadowed && !transparentFilm; child.receiveShadow = shadowed && !transparentFilm;
    });
    const shadowCanvas = document.createElement('canvas'); shadowCanvas.width = 128; shadowCanvas.height = 128;
    const ctx = shadowCanvas.getContext('2d');
    const gradient = ctx.createRadialGradient(64, 64, 0, 64, 64, 64);
    gradient.addColorStop(0, '#34557330'); gradient.addColorStop(1, '#34557300');
    ctx.fillStyle = gradient; ctx.fillRect(0, 0, 128, 128);
    const shadow = plane(scene, 4.7, .7, new THREE.MeshBasicMaterial({ map: canvasTexture(shadowCanvas), transparent: true, depthWrite: false }), 0, -1.7, -1);
    let halfHeight = 3.4;
    const view = ['upper', 'lower', 'bay'].includes(payload.view) ? payload.view : null;
    // The bay's one screen is laid out as the lower one: its carousel slot, its shelf's camera.
    const screen = view === 'bay' ? 'lower' : view;
    // Two screens, in CSS pixels: where the lower one shows the case (its carousel slot) and how big the upper one
    // is. Both cameras look at one world, its origin the case's middle, the upper screen above the lower one.
    const world = view ? stackedWorld(profile, payload.layout, host) : null;
    // Framed as the shelf frames it, from the closed case's own bounds: the selected case's larger side
    // spans its slot grown by SHELF_GROW, its foot on the slot's floor, centred on it.
    let shelfFit = 1;
    if (shelfLook && world) {
      const model = caseGroup.children[0];
      packaging.setOpen(0);
      caseGroup.updateMatrixWorld(true);
      const bounds = new THREE.Box3().setFromObject(model, true);
      const size = bounds.getSize(new THREE.Vector3()), centre = bounds.getCenter(new THREE.Vector3());
      const slot = payload.layout?.lower?.slot;
      if (slot && size.x > 0 && size.y > 0) {
        shelfFit = (slot.size * SHELF_GROW / world.ppu) / Math.max(size.x, size.y);
        const target = new THREE.Vector3(0, world.slotFloor + shelfFit * size.y / 2, 0);
        const shift = target.clone().sub(centre.clone().multiplyScalar(shelfFit));
        model.position.multiplyScalar(shelfFit).add(shift);
        model.scale.multiplyScalar(shelfFit);
        packaging.mediaHome.multiplyScalar(shelfFit).add(shift);
      }
    }
    // The lower screen looks at the case from where the shelf's own camera stands, in perspective like it: drawn
    // flat, the case lost its depth and its spine the moment the scene took over.
    const perspective = world?.eye && screen === 'lower' ? new THREE.PerspectiveCamera() : null;
    const shot = perspective || camera;
    // Android's WebView rounds its viewport up to whole CSS pixels at a fractional density: on the Thor the panel's
    // 1240 x 1080 view gets a 1241 x 1082 page, its spare edge off the view. The screen's own size, which the host
    // sends, is mapped onto the view's pixels and the frame stretched over the spare edge; the canvas is drawn one
    // pixel per device pixel. Mapped onto the whole page, the case came out a pixel wider and up to 3 px lower than
    // the carousel's.
    const fitted = world && payload.layout?.[screen]?.w > 0 && payload.layout[screen].h > 0 ? payload.layout[screen] : null;
    const pageBox = () => {
      const r = host.getBoundingClientRect();
      return { w: Math.max(1, r.width), h: Math.max(1, r.height) };
    };
    const aim = frame => {
      camera.left = frame.left; camera.right = frame.right; camera.top = frame.top; camera.bottom = frame.bottom;
      if (perspective) aimFrom(perspective, frame, world.eye);
      camera.updateProjectionMatrix();
    };
    const aimOverPage = () => {
      const frame = world[screen];
      if (!fitted) { aim(frame); return; }
      const page = pageBox();
      aim({
        left: frame.left, top: frame.top,
        right: frame.left + (frame.right - frame.left) * page.w / fitted.w,
        bottom: frame.top - (frame.top - frame.bottom) * page.h / fitted.h,
      });
    };
    const sizeCanvas = (width, height) => {
      if (!fitted) { renderer.setSize(width, height, false); return; }
      const page = pageBox(), density = window.devicePixelRatio || 1;
      renderer.setPixelRatio(1);
      renderer.setSize(Math.max(1, Math.round(page.w * density)), Math.max(1, Math.round(page.h * density)), false);
    };
    const resize = () => {
      const width = Math.max(1, host.clientWidth), height = Math.max(1, host.clientHeight);
      const aspect = width / height;
      halfHeight = Math.max(3.2, (profile.shape === 'carton' && profile.width > profile.height ? 3.6 : 2.8) / aspect);
      if (world) {
        aimOverPage();
      } else {
        camera.left = -halfHeight * aspect; camera.right = halfHeight * aspect;
        camera.top = halfHeight; camera.bottom = -halfHeight;
        camera.updateProjectionMatrix();
      }
      sizeCanvas(width, height);
    };
    observer = new ResizeObserver(resize); observer.observe(host); resize();
    const extractionOrientation = new THREE.Quaternion().setFromEuler(new THREE.Euler(-.04, .24, .025));
    // A disc stays face on up there, only turning on itself: tipped back, its label read as a wobbling ellipse.
    const insertionOrientation = new THREE.Quaternion().setFromEuler(new THREE.Euler(optical ? 0 : -.12, 0, 0));
    let disposed = false;
    const showOrientation = new THREE.Quaternion().setFromEuler(new THREE.Euler(optical ? 0 : -.05, optical ? 0 : -.18, 0));
    // Handed to the host or taken back from it, the media is held up face on: the host's flat drawing of it takes
    // it on in place and goes into its slot so, and held at the show's angle a 3DS cartridge went in sideways.
    const handoverOrientation = new THREE.Quaternion();
    const spinAxis = new THREE.Vector3(0, 0, 1);

    // The media's own height at scale 1, upright: where it sticks in the slot and how far it goes in.
    media.updateMatrixWorld(true);
    const mediaSize = new THREE.Box3().setFromObject(media).getSize(new THREE.Vector3());
    const mediaHeight = mediaSize.y || 1;
    const slotScale = cartridgeSlotScale(profile, mediaSize.x, mediaHeight);
    const halo = world ? glow() : null;
    if (halo) scene.add(halo);
    const bay = document.getElementById('bay');
    const flare = world ? document.getElementById('flare') : null;
    const cartridge = profile.shape === 'carton';
    const timeline = stackedTimeline(optical, cartridge);
    const feel = cartridge ? cartridgeFeel() : null;
    // Held up, a cartridge stays well inside its screen: a NES one, tall, took most of it and stood out of it once in.
    const hoverFrame = view === 'bay' ? world.lower : world?.upper;
    const held = hoverFrame ? hoverFrame.top - hoverFrame.bottom : Infinity;
    const hoverFit = cartridge ? Math.min(1, HOVER_SHARE * held / (mediaHeight * 1.4 * 2.2)) : 1;
    // What is left to shrink from there to the slot's size: held up smaller already, it is not shrunk twice.
    const seatFit = Math.min(1, slotScale / hoverFit);
    if (bay && world && (view === 'upper' || view === 'bay')) {
      const pxPerUnit = (fitted ? fitted.w : host.clientWidth) / (world[screen].right - world[screen].left);
      // Fit the cartridge slot to the media as it stands there, including wide Game Paks.
      const seated = (optical ? 1.16 : 1.4) * (optical ? 1.7 : 2.2) * hoverFit * seatFit
        * (view === 'bay' && world.eye ? (world.eye.d - BAY_DROP_Z) / world.eye.d : 1);
      bay.style.width = `${Math.round(cartridge ? mediaSize.x * seated * pxPerUnit * 1.15 : mediaHeight * (optical ? 1.9 : 2.6) * pxPerUnit)}px`;
    }

    // The bay's case, closing and set back, goes as dark as the library the host dims under the page: a sheet drawn
    // over the case alone, then the media drawn over it, still lit. Laid in the scene, the opening lid crossed it.
    // The sheet only scales the colour already drawn and keeps its alpha: blended as usual, it would lay black over
    // the transparent page and darken the library a second time.
    const shade = view === 'bay' ? new THREE.Mesh(new THREE.PlaneGeometry(2, 2), new THREE.MeshBasicMaterial({
      color: 0x000000, transparent: true, opacity: 0, depthTest: false, depthWrite: false, blending: THREE.CustomBlending,
      blendSrc: THREE.ZeroFactor, blendDst: THREE.OneMinusSrcAlphaFactor, blendSrcAlpha: THREE.ZeroFactor, blendDstAlpha: THREE.OneFactor,
    })) : null;
    const shadeScene = shade ? new THREE.Scene().add(shade) : null;
    const flat = new THREE.OrthographicCamera(-1, 1, 1, -1, 0, 1);
    const dim = Number.isFinite(payload.dim) ? clampUnit(payload.dim) : 0;
    // No carousel under the page to take the case back: it fades to nothing instead of darkening, its alpha with it.
    const free = view === 'bay' && payload.handover === 'free';
    if (shade && free) shade.material.blendDstAlpha = THREE.OneMinusSrcAlphaFactor;

    // The case opens where it stands in the carousel; the media rises off the lower screen, comes up the upper one
    // from its bottom edge, falls and sticks in the slot there, then goes in.
    const edgeInset = view === 'bay' && !world.eye && Number.isFinite(payload.layout?.lower?.edgeInset)
      ? payload.layout.lower.edgeInset / world.ppu : 0;
    const openBounds = edgeInset > 0 ? new THREE.Box3() : null;
    let drawn = null, last = null;
    function renderStacked(time, held = false, poseOnly = false) {
      if (!poseOnly) last = [time, held];
      const f = view === 'bay' ? bayFrameAt(time, optical, cartridge) : stackedFrameAt(time, optical, cartridge);
      // Handed over, the bay's media stays where it rose to while its case closes and is set back under it.
      if (held && view === 'bay' && time > timeline.rise[1]) {
        const m = bayFrameAt(timeline.rise[1], optical, cartridge);
        for (const name of ['t', 'rise', 'hover', 'spinTime', 'drop', 'settle', 'sway', 'push', 'bay', 'halo', 'flare', 'inserted', 'blackout']) f[name] = m[name];
      }
      const seat = feel ? cartridgeSeat(f.t, feel) : null;
      if (cartridge) f.lift = phase((time - 1240) / 820, .60, 1);
      // A frame showing what the last one did is not drawn again: the lower screen holds still once the case has
      // closed, the upper one until the media arrives, and both share one renderer thread.
      const below = `${f.open}|${f.turn}|${f.pick}|${f.lift}|${f.rise}|${f.turn > 0 ? f.t : 0}`;
      const above = `${f.rise}|${f.hover}|${optical && f.rise > 0 ? f.spinTime : 0}|${f.drop}|${f.settle}|${f.push}|${f.inserted}|${seat ? `${seat.home}|${f.blackout}` : ''}`;
      const key = view === 'lower' ? below : view === 'bay' ? `${below}|${above}|${f.shade}` : above;
      if (flare) {
        const light = f.flare.toFixed(2);
        if (flare.dataset.light !== light) { flare.dataset.light = light; flare.style.setProperty('--flare', light); }
      }
      if (bay && (view === 'upper' || view === 'bay')) {
        const glow = f.bay.toFixed(2);
        if (bay.dataset.glow !== glow) { bay.dataset.glow = glow; bay.style.setProperty('--bay', glow); }
      }
      if (key === drawn && view === 'lower') return f;
      drawn = key;
      caseGroup.scale.setScalar(1);
      // Opened three-quarters on, tipped back a little, as the single-screen scene shows it: face on, its inside
      // read as a sheet.
      // Held in the hand while open: a slow breath of a sway, never quite still.
      const sway = Math.sin(f.t / 1000 * 1.7) * .018 * f.turn;
      const pitch = THREE.MathUtils.lerp(shelfPose?.pitch ?? 0, -.2, f.turn) - .06 * f.pick;
      const startYaw = shelfPose?.yaw ?? SHELF_YAW;
      const angle = -.34 - startYaw;
      const yaw = startYaw + Math.atan2(Math.sin(angle), Math.cos(angle)) * f.turn + sway;
      caseGroup.rotation.set(pitch, yaw, -.04 * f.turn + sway * .4, shelfPose ? 'YXZ' : 'XYZ');
      caseGroup.position.set(f.turn * .45, f.pick * .14, f.pick * .3);
      packaging.setOpen(Math.max(0, f.open));
      if (packaging.setExtraction) f.lift = packaging.setExtraction(clampUnit((time - 1240) / 820));
      caseGroup.updateMatrixWorld(true);
      let slide = 0, fit = 1;
      if (openBounds && f.turn > 0) {
        openBounds.setFromObject(caseGroup);
        const left = world.lower.left + edgeInset, right = world.lower.right - edgeInset;
        fit = Math.min(1, (right - left) / (openBounds.max.x - openBounds.min.x));
        if (fit < 1) {
          caseGroup.scale.setScalar(fit);
          openBounds.setFromObject(caseGroup);
        }
        slide = Math.max(0, left - openBounds.min.x) + Math.min(0, right - openBounds.max.x);
        caseGroup.position.x += slide;
        caseGroup.updateMatrixWorld(true);
      }
      const home = packaging.mediaHome.clone().applyMatrix4(caseGroup.matrixWorld);
      const extracted = new THREE.Vector3(-.15 + slide, profile.shape === 'carton' ? 1.05 : .55, perspective ? .8 : 2.4);
      // One screen: held up over its middle, a little above it, then let go into the bay along its bottom edge.
      const hovered = view === 'bay'
        ? new THREE.Vector3(world.upperX, world.lower.bottom + (world.lower.top - world.lower.bottom) * BAY_HOVER, BAY_HOVER_Z)
        : new THREE.Vector3(world.upperX, world.upperMiddle, 2.4);
      // A cartridge sets off up while it still leaves the box: one movement, not two with a halt between.
      if (cartridge) media.position.copy(home).lerp(extracted, f.lift).lerp(hovered, f.rise);
      else if (f.lift < 1) media.position.copy(home).lerp(extracted, f.lift);
      else media.position.copy(extracted).lerp(hovered, f.rise);
      media.position.x += Math.sin(f.rise * Math.PI) * -.3;
      // Up on the big screen it is held closer: larger than in its case, as a hand brings it to the slot.
      const slotFit = seatedCartridgeScale(seatFit, (f.t - timeline.hover[0]) / (timeline.drop[1] - timeline.hover[0]));
      const size = THREE.MathUtils.lerp(1, optical ? 1.16 : 1.4, f.lift) * THREE.MathUtils.lerp(1, (optical ? 1.7 : 2.2) * hoverFit, f.rise)
        * Math.pow(shelfFit * fit, 1 - f.lift) * slotFit;
      media.scale.setScalar(size);
      const tall = mediaHeight * size;
      const turned = Math.max(f.drop, f.push);
      const heldUp = held || payload.handover ? handoverOrientation : showOrientation;
      media.quaternion.copy(caseGroup.quaternion).slerp(extractionOrientation, f.lift).slerp(heldUp, f.rise).slerp(insertionOrientation, turned);
      if (optical) {
        // Spun up like a drive does, ever faster, slowing once it is stuck in, then drawn in still turning.
        const s = f.spinTime / 1000, ramp = 1.2, top = 19;
        const angle = s < ramp ? .5 * (top / ramp) * s * s : .5 * top * ramp + top * (s - ramp);
        media.quaternion.multiply(new THREE.Quaternion().setFromAxisAngle(spinAxis, -angle));
        media.position.y += Math.sin(f.hover * Math.PI) * .12;
      } else if (feel) {
        // Held up by a hand: a slow drift, faded in and out so that it neither starts nor stops with a jump.
        media.position.y += Math.sin(f.hover * Math.PI * 1.5 + feel.bob) * .05 * f.sway;
        media.position.x += feel.drift * f.sway;
      } else {
        media.position.y += Math.sin(f.hover * Math.PI * 2) * .06;
      }
      // Stuck in the slot, most of it still showing; then all the way in.
      const floor = view === 'bay' ? world.lower.bottom : world.upperBottom;
      const stuck = floor + tall * .12;
      const gone = floor - tall * .6;
      media.position.x = THREE.MathUtils.lerp(media.position.x, world.upperX, f.drop);
      media.position.y = THREE.MathUtils.lerp(media.position.y, stuck, f.drop) + f.settle * tall * .04;
      media.position.z = THREE.MathUtils.lerp(media.position.z, view === 'bay' ? BAY_DROP_Z : 3.1, f.drop);
      if (seat) {
        // Let into the slot's mouth a seventh of its height, then pushed home to stand two-thirds out, as a SNES or
        // an N64 cartridge stands in its console.
        const mouth = floor + tall * (.5 - .14);
        const seated = floor + tall * (.5 - .36);
        media.position.y = THREE.MathUtils.lerp(media.position.y, mouth, f.drop) + (seated - mouth) * seat.home;
        media.rotation.z += feel.lean * f.drop * (1 - f.push) + seat.lean * f.push;
      } else {
        media.rotation.z += f.settle * .05;
        media.position.y = THREE.MathUtils.lerp(media.position.y, gone, f.push);
      }
      let near = 1;
      if (perspective && (view === 'bay' || view === 'lower')) {
        // Seen in perspective, nearer the eye is larger and farther from its axis: past the case, the media is drawn
        // back to where the screen's own plane would show it, so that it meets the slot along the very edge. The
        // lower screen does it as the media is lifted: the upper one draws it flat, and crossing the hinge still
        // half in perspective it came out a seventh larger below than above.
        const eye = world.eye;
        near = THREE.MathUtils.lerp(1, (eye.d - media.position.z) / eye.d, view === 'bay' ? f.rise : f.lift);
        media.position.x = eye.x + (media.position.x - eye.x) * near;
        media.position.y = eye.y + (media.position.y - eye.y) * near;
        media.scale.setScalar(size * near);
      }
      // Once it has gone up, the lower screen never shows it again: its drop is below the upper screen only.
      media.visible = (cartridge || !f.inserted) && (view !== 'lower' || f.rise < 1);
      // The shelf's case is empty: the media shows once the lid lifts.
      if (shelfLook && f.lift === 0 && f.open <= .02) media.visible = false;
      if (halo) {
        halo.visible = media.visible && f.halo > 0;
        halo.position.set(media.position.x, media.position.y, media.position.z - 1);
        halo.scale.setScalar(tall * 2.4 * near);
        halo.material.opacity = .55 * f.halo;
      }
      shadow.visible = false;
      if (poseOnly) return f;
      // Out of its case the media takes its own light, in a pass of its own over the case's: the depth the case
      // left is kept, so it still goes behind the lid while it leaves the tray.
      const lit = mediaLights.length && media.visible ? f.lift : 0;
      const alone = [media, halo].filter(object => object?.visible);
      if (shade && f.shade > 0 && (free || dim > 0)) {
        for (const object of alone) object.visible = false;
        lightMedia(0);
        renderer.render(scene, shot);
        for (const object of alone) object.visible = true;
        shade.material.opacity = free ? f.shade : dim * f.shade;
        renderer.autoClear = false;
        renderer.render(shadeScene, flat);
        renderer.clearDepth();
        caseGroup.visible = false;
        lightMedia(lit);
        renderer.render(scene, shot);
        caseGroup.visible = true;
        renderer.autoClear = true;
        return f;
      }
      lightMedia(0);
      if (!lit) {
        renderer.render(scene, shot);
        return f;
      }
      for (const object of alone) object.visible = false;
      renderer.render(scene, shot);
      for (const object of alone) object.visible = true;
      const rest = scene.children.filter(object => object.visible && !object.isLight && !alone.includes(object));
      for (const object of rest) object.visible = false;
      lightMedia(lit);
      renderer.autoClear = false;
      renderer.render(scene, shot);
      renderer.autoClear = true;
      for (const object of rest) object.visible = true;
      return f;
    }

    function render(time, held = false) {
      if (disposed) return;
      if (view) { renderStacked(time, held); return; }
      if (cartridge && !held) { renderCartridge(time); return; }
      const f = frameAt(time);
      if (profile.shape === 'carton') f.retreat = phase(time, 2060, 2430);
      // Handed over, the media stays where it was lifted to while the case goes.
      if (held) { f.insert = 0; f.inserted = false; }
      const scale = (.83 + f.entrance * .17) * (1 - f.retreat * .32);
      caseGroup.scale.setScalar(scale);
      caseGroup.rotation.set(-.10 - f.open * .08 - f.retreat * .13, -.28 + f.open * .08, -.045 + f.open * .045);
      caseGroup.position.set(f.open * .68, .04 + (1 - f.entrance) * .22 + f.retreat * .65, -f.retreat * 1.4);
      packaging.setOpen(f.open);
      if (packaging.setExtraction) f.lift = packaging.setExtraction(clampUnit((time - 1240) / 820));
      caseGroup.visible = f.retreat < .998;
      caseGroup.updateMatrixWorld(true);
      const home = packaging.mediaHome.clone().applyMatrix4(caseGroup.matrixWorld);
      media.position.copy(home);
      // Remain exactly aligned with the tray until extraction actually starts.
      media.quaternion.copy(caseGroup.quaternion).slerp(extractionOrientation, f.lift).slerp(insertionOrientation, f.insert);
      const extracted = new THREE.Vector3(.18, profile.shape === 'carton' ? 1.15 : .32, 2.4);
      media.position.lerp(extracted, f.lift);
      const slotFit = seatedCartridgeScale(slotScale, f.insert / .7);
      media.scale.setScalar(THREE.MathUtils.lerp(scale, optical ? 1.16 : 1.55, f.lift) * slotFit);
      const slotY = -.72 * halfHeight;
      const insertionEnd = slotY - (profile.media.includes('disc') ? 1.14 : .72);
      media.position.x *= 1 - f.insert;
      media.position.y = THREE.MathUtils.lerp(media.position.y, insertionEnd, f.insert);
      media.position.z = THREE.MathUtils.lerp(media.position.z, 3.1, f.insert);
      media.visible = !f.inserted;
      shadow.material.opacity = (1 - f.retreat) * f.entrance;
      shadow.scale.x = 1 + f.open * .35;
      renderer.render(scene, camera);
    }
    // One screen, a cartridge: carried over the slot as the case steps back, lowered into its mouth, rested, then
    // pushed home with the click, as on two screens, and left standing in it.
    const slotLine = document.getElementById('slot');
    function renderCartridge(time) {
      const f = cartridgeFrameAt(time);
      const seat = cartridgeSeat(f.t, feel, SINGLE_CARTRIDGE.push);
      const scale = (.83 + f.entrance * .17) * (1 - f.retreat * .32);
      caseGroup.scale.setScalar(scale);
      caseGroup.rotation.set(-.10 - f.open * .08 - f.retreat * .13, -.28 + f.open * .08, -.045 + f.open * .045);
      caseGroup.position.set(f.open * .68, .04 + (1 - f.entrance) * .22 + f.retreat * .65, -f.retreat * 1.4);
      packaging.setOpen(f.open);
      if (packaging.setExtraction) f.lift = packaging.setExtraction(clampUnit((time - 1240) / 820));
      caseGroup.visible = f.retreat < .998;
      caseGroup.updateMatrixWorld(true);
      const { carry, drop, hover } = SINGLE_CARTRIDGE;
      const size = THREE.MathUtils.lerp(scale, 1.55, f.lift) * seatedCartridgeScale(slotScale, (f.t - carry[0]) / (drop[1] - carry[0]));
      media.scale.setScalar(size);
      const tall = mediaHeight * size;
      const slotY = -.72 * halfHeight;
      if (slotLine) slotLine.style.width = `${Math.round(mediaSize.x * 1.55 * slotScale * 1.12 * host.clientHeight / (2 * halfHeight))}px`;
      const over = new THREE.Vector3(0, slotY + tall * .5 + .45, 3.1);
      media.position.copy(packaging.mediaHome.clone().applyMatrix4(caseGroup.matrixWorld))
        .lerp(new THREE.Vector3(.18, 1.15, 2.4), f.lift).lerp(over, f.carry);
      media.position.y += Math.sin((f.t - hover[0]) / 1000 * 2.4 + feel.bob) * .04 * f.sway;
      media.position.x += feel.drift * f.sway;
      const mouth = slotY + tall * (.5 - .14), seated = slotY + tall * (.5 - .36);
      media.position.x *= 1 - f.drop;
      media.position.y = THREE.MathUtils.lerp(media.position.y, mouth, f.drop) + (seated - mouth) * seat.home;
      media.quaternion.copy(caseGroup.quaternion).slerp(extractionOrientation, f.lift).slerp(insertionOrientation, f.carry);
      media.rotation.z += feel.lean * f.drop * (1 - f.push) + seat.lean * f.push;
      media.visible = true;
      shadow.material.opacity = (1 - f.retreat) * f.entrance;
      shadow.scale.x = 1 + f.open * .35;
      renderer.render(scene, camera);
    }
    /**
     * The media alone, as the last frame drew it, cut to its pixels, with where it stands in the page and the glow
     * behind it: the host's own media takes over from it in place.
     */
    function capture(wanted = 0, at) {
      if (at !== undefined) renderStacked(at, true, true);
      const hidden = [caseGroup, halo, shadow].filter(object => object?.visible);
      for (const object of hidden) object.visible = false;
      const canvas = renderer.domElement;
      // Measured against the screen's own size, the frame on it alone: the host maps the cut onto its view.
      if (fitted) aim(world[screen]);
      const cssW = fitted ? fitted.w : Math.max(1, host.clientWidth), cssH = fitted ? fitted.h : Math.max(1, host.clientHeight);
      media.updateMatrixWorld(true);
      const bounds = new THREE.Box3().setFromObject(media);
      let left = Infinity, top = Infinity, right = -Infinity, bottom = -Infinity;
      for (const x of [bounds.min.x, bounds.max.x]) for (const y of [bounds.min.y, bounds.max.y]) for (const z of [bounds.min.z, bounds.max.z]) {
        const p = new THREE.Vector3(x, y, z).project(shot);
        const px = (p.x + 1) / 2 * cssW, py = (1 - p.y) / 2 * cssH;
        left = Math.min(left, px); right = Math.max(right, px); top = Math.min(top, py); bottom = Math.max(bottom, py);
      }
      left -= 3; top -= 3; right += 3; bottom += 3;
      // Drawn again at the size the host will show it at, not the page's: one screen's scene holds the media small.
      // At the page's own density the cut keeps the page's pixel grid, so that it matches it pixel for pixel.
      const density = fitted ? (window.devicePixelRatio || 1) : canvas.width / cssW;
      const k = Math.min(Math.max(density, wanted / Math.max(1, bottom - top)), CAPTURE_MAX / Math.max(1, right - left, bottom - top));
      const kx = k === density ? density : k, ky = k === density ? (fitted ? density : canvas.height / cssH) : k;
      const fullW = Math.round(cssW * kx), fullH = Math.round(cssH * ky);
      const ox = Math.max(0, Math.floor(left * kx)), oy = Math.max(0, Math.floor(top * ky));
      const sw = Math.max(1, Math.min(fullW, Math.ceil(right * kx)) - ox), sh = Math.max(1, Math.min(fullH, Math.ceil(bottom * ky)) - oy);
      const ratio = renderer.getPixelRatio();
      renderer.setPixelRatio(1);
      renderer.setSize(sw, sh, false);
      lightMedia(1);
      // The bay's camera holds a frustum of its own, which a view offset would rebuild from a field of view: the
      // cut's share of the screen's rectangle is aimed at instead.
      if (perspective) {
        const frame = world[screen], wide = frame.right - frame.left, tall = frame.top - frame.bottom;
        aimFrom(perspective, {
          left: frame.left + wide * ox / fullW, right: frame.left + wide * (ox + sw) / fullW,
          top: frame.top - tall * oy / fullH, bottom: frame.top - tall * (oy + sh) / fullH,
        }, world.eye);
      } else shot.setViewOffset(fullW, fullH, ox, oy, sw, sh);
      renderer.render(scene, shot);
      const cut = document.createElement('canvas'); cut.width = sw; cut.height = sh;
      const context = cut.getContext('2d', { willReadFrequently: true });
      context.drawImage(canvas, 0, 0);
      if (perspective) aim(world[screen]); else shot.clearViewOffset();
      renderer.setPixelRatio(ratio);
      if (fitted) sizeCanvas(); else renderer.setSize(cssW, cssH, false);
      const pixels = context.getImageData(0, 0, sw, sh).data;
      let x0 = sw, y0 = sh, x1 = -1, y1 = -1;
      for (let y = 0; y < sh; y++) for (let x = 0; x < sw; x++) {
        if (pixels[(y * sw + x) * 4 + 3] > 2) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y; }
      }
      let result = null;
      if (x1 >= x0 && y1 >= y0) {
        const tight = document.createElement('canvas'); tight.width = x1 - x0 + 1; tight.height = y1 - y0 + 1;
        tight.getContext('2d').drawImage(cut, x0, y0, tight.width, tight.height, 0, 0, tight.width, tight.height);
        // In the cut's pixels, against the whole page at that density: the host maps them onto its own.
        result = { canvas: tight, x: ox + x0, y: oy + y0, w: tight.width, h: tight.height, cw: fullW, ch: fullH, slotScale: seatFit };
      }
      for (const object of hidden) object.visible = true;
      const haloAt = halo?.visible && halo.material.opacity > 0 ? halo.position.clone().project(shot) : null;
      const haloSpan = camera.right - camera.left;
      if (fitted) aimOverPage();
      // The bay's page keeps its case on screen until the host takes over: drawn again as it stood, darkened.
      if (at !== undefined) drawn = null;
      else if (view === 'bay' && last) { drawn = null; renderStacked(...last); }
      else renderer.render(scene, shot);
      if (!result) return null;
      if (haloAt) {
        const centre = haloAt;
        result.halo = {
          x: (centre.x + 1) / 2 * fullW, y: (1 - centre.y) / 2 * fullH,
          size: halo.scale.x / haloSpan * fullW, opacity: halo.material.opacity,
        };
      }
      if (bay && (view === 'upper' || view === 'bay')) result.bay = { glow: Number(bay.dataset.glow || 0), width: bay.offsetWidth * kx };
      return result;
    }

    return {
      render,
      capture,
      /** The next frame is drawn even if it shows what the last one did: the page was hidden since. */
      invalidate() { drawn = null; },
      /**
       * Compiles every material and uploads every texture now, hidden ones included: done on their first frame,
       * the media's and the halo's held the rise up for 80 ms as they came on screen.
       */
      prepare() {
        if (disposed) return;
        const hidden = [];
        scene.traverse(child => { if (!child.visible) { hidden.push(child); child.visible = true; } });
        renderer.compile(scene, shot);
        if (shadeScene) renderer.compile(shadeScene, flat);
        scene.traverse(child => {
          for (const material of [child.material].flat().filter(Boolean)) {
            for (const value of Object.values(material)) if (value?.isTexture) renderer.initTexture(value);
          }
        });
        for (const child of hidden) child.visible = false;
      },
      dispose() {
        if (disposed) return;
        disposed = true; observer.disconnect(); disposeObject(scene);
        if (shadeScene) disposeObject(shadeScene);
        for (const texture of Object.values(textures)) texture?.dispose();
        renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove();
      },
      get triangles() { return renderer.info.render.triangles; },
    };
  } catch (error) {
    observer?.disconnect();
    disposeObject(scene);
    releaseAssets();
    renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove();
    throw error;
  }
}

// The carousel's selected case: its turn, how much bigger than its slot it stands, the hinge between the screens.
const SHELF_YAW = .12;
export const PLASTIC_TONE = .72;
export const FILM_KEPT = .45;
const STACKED_ART_MS = 8000;
const HOVER_SHARE = .56;
// The Android shelf's plastics (shelf.mjs): denser than this drawn solid, the clearest kept this clear.
const SHELF_SOLID_FROM = .35;
const SHELF_CLEARNESS_KEPT = .45;
// The shelf's light (ShelfStage): camera at f/16, 1/125 s, ISO 100; sky and sun in lux; the sky's spherical
// harmonics in Filament's pre-scaled irradiance form (L00, L1-1, L10, L11).
const SHELF_EXPOSURE = 1 / (1.2 * (16 * 16 / (1 / 125)));
const SHELF_SKY_LUX = 14000;
const SHELF_SUN_LUX = 28000;
const SHELF_SKY_SH = [[.92, .95, 1], [.10, .12, .16], [.20, .22, .26], [-.04, -.03, -.02]];
const SHELF_SUN_COLOR = [1, .96, .9];
const SHELF_SUN_DIRECTION = [.45, -.6, -.65];
const CAPTURE_MAX = 2048;
const SHELF_GROW = 1.15;
const HINGE_PX = 48;
const SHELF_CAMERA_DISTANCE = 3.2;
// The bay's one screen: where the media is held up, as a share of the screen's height from its foot, and the depths
// it is held and let go at.
const BAY_HOVER = .56;
const BAY_HOVER_Z = 1.6;
const BAY_DROP_Z = 1.9;
const clampUnit = value => Math.max(0, Math.min(1, value));

/**
 * Filament's light rig in three.js terms, exactly: its irradiance harmonics turned back into the radiance ones a
 * LightProbe expects (three applies the cosine lobe's constants and Lambert's 1/pi that Filament has folded in),
 * and its sun pre-exposed as Filament exposes it.
 */
function addShelfLight(scene) {
  const sky = SHELF_SKY_LUX * SHELF_EXPOSURE;
  const probe = new THREE.LightProbe();
  const k = [Math.PI / .886227, Math.PI / 1.023328, Math.PI / 1.023328, Math.PI / 1.023328];
  for (let i = 0; i < 4; i++) probe.sh.coefficients[i].set(...SHELF_SKY_SH[i].map(v => v * k[i] * sky));
  scene.add(probe);
  const sun = new THREE.DirectionalLight(new THREE.Color().setRGB(...SHELF_SUN_COLOR, THREE.LinearSRGBColorSpace), SHELF_SUN_LUX * SHELF_EXPOSURE);
  sun.position.set(...SHELF_SUN_DIRECTION.map(v => -v));
  sun.target.position.set(0, 0, 0);
  scene.add(sun, sun.target);
  return [probe, sun];
}

/** The theme's cyan light behind the media while it is held up, added onto what is under it. */
function glow() {
  const canvas = document.createElement('canvas'); canvas.width = canvas.height = 128;
  const context = canvas.getContext('2d');
  const gradient = context.createRadialGradient(64, 64, 0, 64, 64, 64);
  gradient.addColorStop(0, 'rgba(94, 240, 255, .9)'); gradient.addColorStop(.35, 'rgba(18, 184, 210, .35)'); gradient.addColorStop(1, 'rgba(18, 184, 210, 0)');
  context.fillStyle = gradient; context.fillRect(0, 0, 128, 128);
  return new THREE.Sprite(new THREE.SpriteMaterial({ map: canvasTexture(canvas), transparent: true, depthWrite: false, blending: THREE.AdditiveBlending }));
}

function stackedWorld(profile, layout, host) {
  const lowerSize = layout?.lower || { w: host.clientWidth, h: host.clientHeight };
  const upperSize = layout?.upper || lowerSize;
  const slot = layout?.lower?.slot || { cx: lowerSize.w / 2, bottom: lowerSize.h * .62, size: lowerSize.h * .34 };
  const ppu = slot.size * SHELF_GROW / Math.max(profile.width, profile.height);
  const cy = slot.bottom - profile.height * ppu / 2;
  const lower = { left: -slot.cx / ppu, right: (lowerSize.w - slot.cx) / ppu, top: cy / ppu, bottom: -(lowerSize.h - cy) / ppu };
  const upperX = (lowerSize.w / 2 - slot.cx) / ppu;
  const upperBottom = lower.top + HINGE_PX / ppu;
  const upper = {
    left: upperX - upperSize.w / 2 / ppu, right: upperX + upperSize.w / 2 / ppu,
    bottom: upperBottom, top: upperBottom + upperSize.h / ppu,
  };
  // The shelf's camera: over the middle of its view, three of that view's heights away (ShelfStage).
  const shelf = layout?.lower?.eye;
  const eye = shelf ? { x: (shelf.x - slot.cx) / ppu, y: (cy - shelf.y) / ppu, d: shelf.h * SHELF_CAMERA_DISTANCE / ppu } : null;
  return { lower, upper, upperX, upperBottom, upperMiddle: upperBottom + upperSize.h / ppu * .5, eye, ppu, slotFloor: -profile.height / 2 };
}

/** A camera at `eye` whose frustum still maps the z = 0 plane onto `frame`, the screen's own rectangle. */
function aimFrom(camera, frame, eye) {
  const near = eye.d * .1, far = eye.d * 3, k = near / eye.d;
  camera.position.set(eye.x, eye.y, eye.d);
  camera.updateMatrixWorld(true);
  camera.projectionMatrix.makePerspective((frame.left - eye.x) * k, (frame.right - eye.x) * k, (frame.top - eye.y) * k, (frame.bottom - eye.y) * k, near, far);
  camera.projectionMatrixInverse.copy(camera.projectionMatrix).invert();
}

export function disposeObject(object) {
  const geometries = new Set(), materials = new Set(), textures = new Set(), bitmaps = new Set();
  object.traverse(child => {
    child.shadow?.dispose();
    if (child.geometry && !sharedResources.has(child.geometry)) geometries.add(child.geometry);
    for (const material of Array.isArray(child.material) ? child.material : child.material ? [child.material] : []) {
      if (sharedResources.has(material)) continue;
      materials.add(material);
      for (const value of Object.values(material)) if (value?.isTexture) textures.add(value);
    }
  });
  for (const texture of textures) {
    const image = texture.source?.data || texture.image;
    if (typeof image?.close === 'function') bitmaps.add(image);
  }
  for (const value of [...textures, ...materials, ...geometries]) value.dispose();
  for (const bitmap of bitmaps) bitmap.close();
}
