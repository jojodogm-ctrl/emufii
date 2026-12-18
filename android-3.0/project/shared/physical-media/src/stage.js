import * as THREE from 'three';
import { inspectProfile, retailFormat, fitRetailFace } from './retail-formats.js';
import { retailAssets } from './retail-assets.js';
import { fitSpine, spineAspect } from './spine.js';
import nesAsset from '../build/shelf/nes.glb';
import snesAsset from '../build/shelf/snes.glb';
import n64Asset from '../build/shelf/n64.glb';
import gbAsset from '../build/shelf/gb.glb';
import gbaAsset from '../build/shelf/gba.glb';
import { profileFor, wrapRegions } from './profiles.js';
import { GLTFLoader } from 'three/addons/loaders/GLTFLoader.js';
import ps2Asset from '../build/shelf/ps2.glb';
import gcAsset from '../build/shelf/gamecube.glb';
import wiiAsset from '../build/shelf/wii.glb';
import wiiuAsset from '../build/shelf/wiiu.glb';
import pspAsset from '../build/shelf/psp.glb';
import switchAsset from '../build/shelf/switch.glb';
import dsAsset from '../build/shelf/ds.glb';
import threeDsAsset from '../build/shelf/three_ds.glb';

// The desktop's 3D cases drawn over the page: the library shelf (one canvas, a case per tile, each
// chasing its tile on a spring and swaying with the speed it moves at) and single cases in place of
// a cover (hero, game page), tilting under the pointer and turning when dragged. The models are the
// closed shelf cases shelf.mjs prepares from the detailed ones; every other console keeps its cover.
// Pixels are world units: an orthographic camera maps the canvas one to one.

const ASSETS = { ...retailAssets,
  nes: nesAsset, snes: snesAsset, n64: n64Asset, gb: gbAsset, gba: gbaAsset,
  gamecube: gcAsset, wii: wiiAsset, wiiu: wiiuAsset, psp: pspAsset,
  switch: switchAsset, ps2: ps2Asset, ds: dsAsset, three_ds: threeDsAsset,
};
const MODEL_NAMES = {
  'nes-carton': 'nes', 'snes-carton': 'snes', 'n64-carton': 'n64',
  'gb-carton': 'gb', 'gba-carton': 'gba', 'gc-retail': 'gamecube',
  'wii-retail': 'wii', 'wiiu-retail': 'wiiu', 'psp-retail': 'psp',
  'switch-retail': 'switch', 'ps2-pal': 'ps2', 'ds-eu': 'ds', '3ds-oem': 'three_ds',
};
const modelFor = consoleName => {
  const format = retailFormat(consoleName);
  return MODEL_NAMES[profileFor(consoleName).model] || (format && 'retail-' + format);
};
const MAX_STAGE_PIXELS = 8 * 1024 * 1024;
const loader = new GLTFLoader();
const models = new Map();
const clamp = (value, low, high) => Math.max(low, Math.min(high, value));

function motionOff() {
  return document.body.classList.contains('reduce-motion') || matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/** A damped spring on one number; `k` stiffness, `zeta` damping ratio (< 1 overshoots once). */
function spring(value, k, zeta) { return { value, target: value, velocity: 0, k, zeta }; }
function step(s, dt) {
  const c = 2 * Math.sqrt(s.k) * s.zeta;
  s.velocity += ((s.target - s.value) * s.k - c * s.velocity) * dt;
  s.value += s.velocity * dt;
  if (Math.abs(s.target - s.value) < .02 && Math.abs(s.velocity) < .05) { s.value = s.target; s.velocity = 0; }
}
const settled = (s) => s.value === s.target && s.velocity === 0;
function advance(springs, elapsed) {
  // Sub-steps of 1/120 s keep stiff springs stable whatever the frame rate.
  let remaining = Math.min(elapsed, .25);
  while (remaining > 1e-6) {
    const dt = Math.min(remaining, 1 / 120);
    remaining -= dt;
    for (const s of springs) step(s, dt);
  }
}

async function loadModel(name) {
  if (!models.has(name)) {
    models.set(name, (async () => {
      const bytes = Uint8Array.from(atob(ASSETS[name].split(',')[1]), ch => ch.charCodeAt(0));
      const scene = (await loader.parseAsync(bytes.buffer, '')).scene;
      const box = new THREE.Box3().setFromObject(scene);
      const size = box.getSize(new THREE.Vector3());
      const center = box.getCenter(new THREE.Vector3());
      scene.traverse(child => {
        if (!child.isMesh) return;
        child.frustumCulled = false;
        const material = child.material;
        if (material.userData.frostedExterior) material.depthWrite = true;
        if (!material.name.startsWith('artwork_') && !material.userData.authoredTranslucency) material.opacity = 1;
      });
      return { scene, size, center, name };
    })());
  }
  return models.get(name);
}

// glTF puts v = 0 at the top of a face: textures made here keep that orientation (no flipY).
function canvasTexture(canvas) {
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.anisotropy = 4;
  texture.flipY = false;
  texture.needsUpdate = true;
  return texture;
}

function hashHue(text) {
  let h = 0;
  for (const ch of text) h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return h % 360;
}

function generatedFace(title, consoleName, kind, modelName) {
  const canvas = document.createElement('canvas');
  if (profileFor(modelName).shape === 'carton') {
    canvas.width = canvas.height = 1;
    canvas.getContext('2d').fillRect(0, 0, 1, 1);
    return canvasTexture(canvas);
  }
  const spine = kind === 'spine';
  canvas.width = spine ? Math.round(512 * spineAspect(inspectProfile(modelName))) : 512; canvas.height = 512;
  const context = canvas.getContext('2d');
  const hue = hashHue(title);
  const gradient = context.createLinearGradient(0, 0, canvas.width, canvas.height);
  gradient.addColorStop(0, `hsl(${hue} 55% 58%)`); gradient.addColorStop(1, `hsl(${(hue + 50) % 360} 60% 38%)`);
  context.fillStyle = gradient; context.fillRect(0, 0, canvas.width, canvas.height);
  context.fillStyle = '#ffffff';
  if (spine) {
    context.translate(canvas.width / 2, 24); context.rotate(Math.PI / 2);
    context.font = `700 ${Math.min(30, canvas.width * .6)}px Figtree, system-ui, sans-serif`;
    context.textBaseline = 'middle';
    context.fillText(title.slice(0, 40), 0, 0, 470);
    return canvasTexture(canvas);
  }
  context.font = '800 44px Figtree, system-ui, sans-serif';
  const words = title.split(/\s+/);
  let line = '', y = kind === 'back' ? 120 : 300;
  for (const word of words) {
    if (context.measureText(`${line} ${word}`).width > 420 && line) { context.fillText(line, 46, y, 420); line = word; y += 54; }
    else line += `${line ? ' ' : ''}${word}`;
    if (y > 460) break;
  }
  context.fillText(line, 46, y, 420);
  context.globalAlpha = .8;
  context.font = '700 24px Figtree, system-ui, sans-serif';
  context.fillText(consoleName, 46, 470, 420);
  return canvasTexture(canvas);
}

async function imageTexture(source) {
  if (typeof source !== 'string' || !/^data:image\/(png|jpeg|webp);base64,/.test(source)) return null;
  return new Promise(resolve => {
    const image = new Image();
    image.onload = () => {
      const texture = new THREE.Texture(image);
      texture.colorSpace = THREE.SRGBColorSpace; texture.anisotropy = 4; texture.flipY = false; texture.needsUpdate = true;
      resolve(texture);
    };
    image.onerror = () => resolve(null);
    image.src = source;
  });
}

function shadowTexture() {
  const canvas = document.createElement('canvas'); canvas.width = 128; canvas.height = 64;
  const context = canvas.getContext('2d');
  const gradient = context.createRadialGradient(64, 32, 0, 64, 32, 56);
  gradient.addColorStop(0, 'rgba(10, 8, 20, .42)'); gradient.addColorStop(1, 'rgba(10, 8, 20, 0)');
  context.save(); context.scale(1, .5); context.fillStyle = gradient; context.fillRect(0, 0, 128, 128); context.restore();
  return canvasTexture(canvas);
}
let sharedShadow;

/** One case in a stage: the model instance, its own artwork materials, and the springs that move it. */
class CaseActor {
  constructor(stage, model, title, consoleName) {
    this.stage = stage;
    this.model = model;
    this.root = new THREE.Group();
    this.body = model.scene.clone(true);
    this.faces = {};
    this.generated = [];
    this.body.traverse(child => {
      if (!child.isMesh) return;
      const name = child.material?.name || '';
      const face = name.startsWith('artwork_') ? name.slice(8) : null;
      if (face) {
        const sleeve = child.material;
        child.material = new THREE.MeshBasicMaterial({
          side: sleeve.side, alphaTest: sleeve.alphaTest, transparent: sleeve.transparent,
          polygonOffset: sleeve.polygonOffset, polygonOffsetFactor: sleeve.polygonOffsetFactor,
          polygonOffsetUnits: sleeve.polygonOffsetUnits, toneMapped: false,
        });
        this.faces[face] = child.material;
        const texture = model.name === 'gba' ? sleeve.map : generatedFace(title, consoleName, face, model.name);
        if (texture !== sleeve.map) this.generated.push(texture);
        child.material.map = texture;
        child.material.needsUpdate = true;
      }
    });
    // Centre the model on its own middle, so position and rotation act on the case, not its corner.
    this.body.position.copy(model.center).multiplyScalar(-1);
    this.pivot = new THREE.Group();
    this.pivot.add(this.body);
    this.root.add(this.pivot);
    sharedShadow ??= shadowTexture();
    this.shadow = new THREE.Mesh(new THREE.PlaneGeometry(1, 1), new THREE.MeshBasicMaterial({ map: sharedShadow, transparent: true, depthWrite: false }));
    this.root.add(this.shadow);
    this.x = spring(0, 260, .78); this.y = spring(0, 260, .78);
    this.scale = spring(1, 180, .7);
    this.yaw = spring(0, 60, .55); this.pitch = spring(0, 60, .6);
    this.dim = spring(1, 90, 1);
    this.springs = [this.x, this.y, this.scale, this.yaw, this.pitch, this.dim];
    this.spinYaw = 0;
    this.spinPitch = 0;
  }

  setArtwork(textures) {
    for (const [face, texture] of Object.entries(textures)) {
      const material = this.faces[face];
      if (!material || !texture) continue;
      if (texture.anisotropy !== this.stage.anisotropy) {
        texture.anisotropy = this.stage.anisotropy;
        texture.needsUpdate = true;
      }
      material.map = texture;
      material.needsUpdate = true;
    }
  }

  /** Places the case so its height fills `height` pixels at (`x`, `y`) with its bottom on the floor. */
  pose() {
    const scale = this.scale.value / this.model.size.y;
    this.root.position.x = this.x.value;
    this.root.position.y = this.y.value;
    this.pivot.scale.setScalar(scale);
    this.pivot.rotation.set(this.pitch.value + this.spinPitch, this.yaw.value + this.spinYaw, 0, 'YXZ');
    const width = this.model.size.x * scale;
    this.shadow.position.set(0, -this.scale.value / 2 - 2, -this.model.size.z * scale);
    this.shadow.scale.set(width * 1.5, width * .5, 1);
    this.shadow.rotation.x = -Math.PI / 2;
    const tone = this.dim.value;
    for (const material of Object.values(this.faces)) material.color.setScalar(tone);
    this.shadow.material.opacity = .9 * tone;
  }

  get moving() { return !this.springs.every(settled); }

  dispose() {
    for (const texture of this.generated) texture.dispose();
    for (const material of Object.values(this.faces)) material.dispose();
    this.shadow.geometry.dispose(); this.shadow.material.dispose();
    this.root.removeFromParent();
  }
}

const stages = new Set();
let frame = 0, lastTime = 0;
function tick(now) {
  const elapsed = Math.min(.25, lastTime ? (now - lastTime) / 1000 : 1 / 60);
  lastTime = now;
  let anyMoving = false;
  for (const stage of stages) {
    if (stage.disposed) { stages.delete(stage); continue; }
    if (stage.update(elapsed, now)) anyMoving = true;
  }
  frame = anyMoving ? requestAnimationFrame(tick) : 0;
  if (!frame) lastTime = 0;
}
function wake() { if (!frame) frame = requestAnimationFrame(tick); }

class Stage {
  /** `surface` holds and sizes the canvas (the host by default), `before` places it under a sibling. */
  constructor(host, surface = host, before = null) {
    this.host = host;
    this.surface = surface;
    this.canvas = document.createElement('canvas');
    this.canvas.className = 'stage-canvas';
    this.canvas.setAttribute('aria-hidden', 'true');
    surface.insertBefore(this.canvas, before && before.parentNode === surface ? before : null);
    this.renderer = new THREE.WebGLRenderer({ canvas: this.canvas, antialias: true, alpha: true, powerPreference: 'low-power', premultipliedAlpha: true });
    this.anisotropy = this.renderer.capabilities.getMaxAnisotropy();
    this.renderer.setClearColor(0x000000, 0);
    this.renderer.outputColorSpace = THREE.SRGBColorSpace;
    this.renderer.toneMapping = THREE.ACESFilmicToneMapping;
    this.renderer.toneMappingExposure = 1.05;
    this.scene = new THREE.Scene();
    this.camera = new THREE.OrthographicCamera(0, 1, 0, -1, -4000, 4000);
    this.camera.position.z = 2000;
    this.scene.add(new THREE.HemisphereLight(0xffffff, 0x6d7590, 1.35));
    const key = new THREE.DirectionalLight(0xfff6ec, 2.1); key.position.set(-300, 500, 900); this.scene.add(key);
    const fill = new THREE.DirectionalLight(0xbcd8ff, .9); fill.position.set(500, 200, 300); this.scene.add(fill);
    this.actors = new Map();
    this.width = 0; this.height = 0;
    this.disposed = false;
    this.dirty = true;
    this.observer = new ResizeObserver(() => { this.dirty = true; wake(); });
    this.observer.observe(surface, { box: 'device-pixel-content-box' });
    stages.add(this);
    wake();
  }

  /** The canvas may spill past its surface (room for a turning case): it is measured itself. */
  resize() {
    const rect = this.canvas.getBoundingClientRect();
    const width = Math.max(1, Math.round(rect.width)), height = Math.max(1, Math.round(rect.height));
    const ratio = Math.min(Math.max(1.5, window.devicePixelRatio || 1),
      Math.sqrt(MAX_STAGE_PIXELS / (width * height)), this.renderer.capabilities.maxTextureSize / Math.max(width, height));
    if (width === this.width && height === this.height && ratio === this.renderer.getPixelRatio()) return rect;
    this.width = width; this.height = height;
    this.renderer.setDrawingBufferSize(width, height, ratio);
    this.dirty = true;
    this.camera.left = 0; this.camera.right = width; this.camera.top = 0; this.camera.bottom = -height;
    this.camera.updateProjectionMatrix();
    return rect;
  }

  actor(key, model, title, consoleName) {
    let actor = this.actors.get(key);
    if (!actor) {
      actor = new CaseActor(this, model, title, consoleName);
      this.scene.add(actor.root);
      this.actors.set(key, actor);
      this.dirty = true;
    }
    return actor;
  }

  drop(key) {
    const actor = this.actors.get(key);
    if (!actor) return;
    actor.dispose();
    this.actors.delete(key);
    this.dirty = true;
  }

  render() {
    for (const actor of this.actors.values()) actor.pose();
    this.renderer.render(this.scene, this.camera);
    this.dirty = false;
  }

  dispose() {
    if (this.disposed) return;
    this.disposed = true;
    this.observer.disconnect();
    for (const key of [...this.actors.keys()]) this.drop(key);
    this.renderer.dispose(); this.renderer.forceContextLoss();
    this.canvas.remove();
    stages.delete(this);
  }
}

/** Textures per game, shared by every stage, bounded so a long library does not keep them all. */
const artworkCache = new Map();
const ARTWORK_LIMIT = 80;
function cachedArtwork(key, load, consoleName) {
  let entry = artworkCache.get(key);
  if (entry) { artworkCache.delete(key); artworkCache.set(key, entry); return entry; }
  entry = (async () => {
    const art = await load().catch(() => ({})) || {};
    const faces = {};
    const profile = inspectProfile(consoleName);
    for (const face of ['front', 'back', 'spine']) {
      const texture = await imageTexture(art[face]);
      if (texture && face === 'spine') {
        const canvas = fitSpine(texture.image, spineAspect(profile));
        texture.dispose();
        if (canvas) faces.spine = canvasTexture(canvas);
      } else if (texture) {
        const fitted = retailFormat(consoleName) && fitRetailFace(texture.image, profile.width / profile.height);
        if (fitted) texture.dispose();
        faces[face] = fitted ? canvasTexture(fitted) : texture;
      }
    }
    if (art.full && (!faces.front || !faces.back || !faces.spine)) {
      const wrap = await imageTexture(art.full);
      if (wrap) {
        const cuts = wrapRegions(wrap.image.width, wrap.image.height, profile.depth / (2 * profile.width + profile.depth), profile.print);
        for (const [face, [x, width]] of Object.entries(cuts || {})) if (!faces[face]) {
          if (face === 'spine') {
            const strip = fitSpine(wrap.image, spineAspect(profile), cuts.spine);
            if (strip) faces.spine = canvasTexture(strip);
            continue;
          }
          const texture = wrap.clone(); texture.offset.x = x; texture.repeat.x = width; texture.needsUpdate = true;
          faces[face] = texture;
        }
        wrap.dispose();
      }
    }
    return faces;
  })();
  artworkCache.set(key, entry);
  while (artworkCache.size > ARTWORK_LIMIT) {
    const [oldest, promise] = artworkCache.entries().next().value;
    artworkCache.delete(oldest);
    promise.then(faces => { for (const texture of Object.values(faces)) texture.dispose(); });
  }
  return entry;
}

/** The shelf: cases over the tiles of a horizontal list, following them on springs. */
class ShelfStage extends Stage {
  constructor(host) {
    super(host);
    this.items = [];
    this.live = new Map();
    this.hovered = null;
    this.selectedKey = null;
    this.held = null;
    this.followUntil = 0;
    this.failed = new Set();
    this.waiters = new Set();
    this.follow = () => { this.dirty = true; this.followUntil = performance.now() + 500; wake(); };
    host.addEventListener('scroll', this.follow, true);
    host.addEventListener('transitionrun', this.follow);
  }

  whenReady() {
    return new Promise(resolve => { this.waiters.add(resolve); this.follow(); });
  }

  setItems(items, selectedKey) {
    const replaced = this.items[0]?.element !== items[0]?.element;
    this.items = items;
    if (this.selectedKey !== selectedKey || replaced) this.release();
    this.selectedKey = selectedKey;
    this.follow();
    if (replaced) this.update(0, performance.now());
  }

  update(elapsed, now) {
    const rect = this.resize();
    const still = motionOff();
    const seen = new Set();
    let pending = false;
    let moving = false;
    for (const item of this.items) {
      const model = modelFor(item.console);
      if (!model || this.failed.has(model)) continue;
      const tile = item.element.getBoundingClientRect();
      if (!tile.width) continue;
      const centerX = tile.left - rect.left + tile.width / 2, bottom = tile.bottom - rect.top;
      // Only the cases on or near the screen exist; the others are dropped and rebuilt when they return.
      if (centerX < -tile.width * 2 || centerX > rect.width + tile.width * 2) continue;
      seen.add(item.key);
      const ready = this.live.get(item.key);
      if (!ready) {
        pending = true;
        this.live.set(item.key, true);
        loadModel(model).then(resolved => {
          if (this.disposed || this.live.get(item.key) !== true || !this.items.some(i => i.key === item.key)) return;
          const actor = this.actor(item.key, resolved, item.title, item.consoleName);
          actor.root.visible = false;
          this.live.set(item.key, actor);
          cachedArtwork(item.key, item.artwork, item.console).catch(() => ({})).then(faces => {
            if (this.disposed || this.live.get(item.key) !== actor) return;
            actor.setArtwork(faces);
            actor.printReady = true;
            this.dirty = true; wake();
          });
          this.dirty = true; wake();
        }).catch(() => { this.failed.add(model); this.live.delete(item.key); this.dirty = true; wake(); });
        continue;
      }
      if (ready === true || !ready.printReady) { pending = true; continue; }
      item.element.classList.add('has-case');
      const actor = ready;
      actor.root.visible = !item.element.classList.contains('launch-source');
      const selected = item.key === this.selectedKey;
      const dx = centerX - actor.x.value;
      // CSS scales the hit target about its foot; the model fits those transformed bounds.
      actor.x.value = actor.x.target = centerX;
      actor.y.value = actor.y.target = -(bottom - tile.height / 2);
      actor.scale.value = actor.scale.target = tile.height;
      actor.dim.target = selected || item.key === this.hovered ? 1 : .91;
      actor.pitch.target = selected ? -.045 : 0;
      actor.yaw.target = still || !actor.positioned ? 0 : clamp(-dx * .009, -.22, .22);
      actor.positioned = true;
      if (item.key !== this.held && (actor.spinYaw || actor.spinPitch)) {
        const face = selected && Math.abs(actor.spinYaw) > Math.PI / 2 ? Math.sign(actor.spinYaw) * Math.PI : 0;
        if (actor.spinYaw !== face || actor.spinPitch !== 0) {
          const keep = still ? 0 : Math.exp(-elapsed / .16);
          actor.spinYaw = face + (actor.spinYaw - face) * keep;
          actor.spinPitch *= keep;
          if (Math.abs(actor.spinYaw - face) < .001) actor.spinYaw = face;
          if (Math.abs(actor.spinPitch) < .001) actor.spinPitch = 0;
          moving = true;
        }
      }
      if (still) { for (const spring of actor.springs) { spring.value = spring.target; spring.velocity = 0; } }
      else advance(actor.springs, elapsed);
      actor.root.position.z = selected ? 60 : 0;
      if (actor.moving) moving = true;
    }
    for (const [key, actor] of this.live) {
      if (!seen.has(key)) { if (actor !== true) this.drop(key); this.live.delete(key); }
    }
    const following = now < this.followUntil;
    if (moving || following || this.dirty) this.render();
    if (!pending && this.waiters.size) {
      for (const done of this.waiters) done();
      this.waiters.clear();
    }
    return moving || following;
  }

  turn(key, yaw, pitch) {
    const actor = this.actors.get(key);
    if (key !== this.selectedKey || !actor?.printReady) return false;
    this.held = key;
    actor.spinYaw = Math.atan2(Math.sin(actor.spinYaw + yaw), Math.cos(actor.spinYaw + yaw));
    actor.spinPitch = clamp(actor.spinPitch + pitch, -.9, .9);
    this.dirty = true;
    wake();
    return true;
  }

  release() {
    if (this.held === null) return;
    this.held = null;
    this.dirty = true;
    wake();
  }

  hover(key) { this.hovered = key; this.follow(); }
  dispose() {
    for (const done of this.waiters) done();
    this.waiters.clear();
    this.host.removeEventListener('scroll', this.follow, true);
    this.host.removeEventListener('transitionrun', this.follow);
    super.dispose();
  }
}

/** One case filling a slot: tilts toward the pointer, turns when dragged and coasts, clicks through. */
class CaseStage extends Stage {
  constructor(host, fit, surface, before) {
    super(host, surface || host, before);
    this.fit = fit;
    this.item = null;
    this.ready = null;
    this.pointer = null;
    this.dragging = false;
    this.turn = spring(0, 40, .9);
    this.tiltX = spring(0, 70, .8); this.tiltY = spring(0, 70, .8);
    this.coast = 0;
    this.restTimer = 0;
    this.onMove = (event) => {
      if (this.dragging && this.pointer) {
        const dx = event.clientX - this.pointer.x;
        this.turn.target += dx * .012; this.turn.value = this.turn.target;
        this.coast = clamp(dx * .012 / Math.max(.004, (performance.now() - this.pointer.time) / 1000) * .35, -8, 8);
        this.pointer = { x: event.clientX, y: event.clientY, time: performance.now() };
        this.moved = true;
      } else {
        const box = this.fitBox();
        if (!box) return;
        const r = box.getBoundingClientRect();
        this.tiltY.target = ((event.clientX - r.left) / r.width - .5) * .42;
        this.tiltX.target = (.5 - (event.clientY - r.top) / r.height) * .3;
      }
      wake();
    };
    this.onLeave = () => { this.tiltX.target = 0; this.tiltY.target = 0; wake(); };
    this.onDown = (event) => {
      if (!event.isPrimary || event.button !== 0) return;
      this.dragging = true; this.moved = false; this.coast = 0;
      this.pointer = { x: event.clientX, y: event.clientY, time: performance.now() };
      clearTimeout(this.restTimer);
      try { host.setPointerCapture(event.pointerId); } catch { /* nothing to capture */ }
    };
    this.onUp = () => {
      if (!this.dragging) return;
      this.dragging = false;
      if (this.pointer && performance.now() - this.pointer.time > 120) this.coast = 0;
      this.pointer = null;
      // Shown from the back long enough, the case turns home on its own.
      this.restTimer = setTimeout(() => { this.turn.target = Math.round(this.turn.target / (2 * Math.PI)) * 2 * Math.PI; wake(); }, 4000);
      wake();
    };
    host.addEventListener('pointermove', this.onMove);
    host.addEventListener('pointerleave', this.onLeave);
    host.addEventListener('pointerdown', this.onDown);
    host.addEventListener('pointerup', this.onUp);
    host.addEventListener('pointercancel', this.onUp);
  }

  fitBox() { return typeof this.fit === 'function' ? this.fit() : this.fit; }

  /** True when the last press turned the case: the host then keeps its click for a plain press. */
  get consumedClick() { return this.moved; }

  setItem(item) {
    if (this.item?.key === item?.key) return;
    if (this.item) { this.drop(this.item.key); this.ready = null; }
    this.item = item;
    this.turn.value = this.turn.target = 0; this.coast = 0;
    this.dirty = true;
    wake();
  }

  update(elapsed) {
    const rect = this.resize();
    const item = this.item;
    if (!item) { if (this.dirty) this.render(); return false; }
    const model = modelFor(item.console);
    if (!model) return false;
    const loaded = models.get(model);
    if (!loaded) { void loadModel(model).then(() => { this.dirty = true; wake(); }); return false; }
    if (!this.ready) {
      this.ready = loaded.then(resolved => {
        if (this.disposed || this.item !== item) return;
        const actor = this.actor(item.key, resolved, item.title, item.consoleName);
        actor.dim.value = 1;
        cachedArtwork(item.key, item.artwork, item.console).then(faces => { if (!this.disposed && this.item === item) { actor.setArtwork(faces); this.dirty = true; wake(); } });
        this.dirty = true; wake();
      });
      return false;
    }
    const actor = this.actors.get(item.key);
    if (!actor) return false;
    const box = this.fitBox();
    if (!box) return false;
    const fit = box.getBoundingClientRect();
    actor.x.value = actor.x.target = fit.left - rect.left + fit.width / 2;
    actor.y.value = actor.y.target = -(fit.top - rect.top + fit.height / 2);
    actor.scale.value = actor.scale.target = fit.height;
    const still = motionOff();
    if (still) { this.turn.value = this.turn.target; this.tiltX.value = this.tiltX.target = 0; this.tiltY.value = this.tiltY.target = 0; this.coast = 0; }
    else {
      if (!this.dragging && Math.abs(this.coast) > .001) {
        this.turn.target += this.coast * elapsed; this.turn.value = this.turn.target;
        this.coast *= Math.pow(.08, elapsed);
        if (Math.abs(this.coast) < .02) this.coast = 0;
      }
      advance([this.turn, this.tiltX, this.tiltY], elapsed);
    }
    actor.yaw.value = actor.yaw.target = this.turn.value + this.tiltY.value;
    actor.pitch.value = actor.pitch.target = this.tiltX.value;
    const moving = this.dragging || Math.abs(this.coast) > .001 || ![this.turn, this.tiltX, this.tiltY].every(settled);
    if (moving || this.dirty) this.render();
    return moving;
  }

  dispose() {
    clearTimeout(this.restTimer);
    for (const [name, handler] of [['pointermove', this.onMove], ['pointerleave', this.onLeave], ['pointerdown', this.onDown], ['pointerup', this.onUp], ['pointercancel', this.onUp]]) this.host.removeEventListener(name, handler);
    super.dispose();
  }
}

let supported = null;
function webglSupported() {
  if (supported === null) {
    try {
      const probe = document.createElement('canvas');
      supported = !!probe.getContext('webgl2');
    } catch { supported = false; }
  }
  return supported;
}

window.EmufiiStage = {
  caseAspect(consoleName) {
    if (!modelFor(consoleName) || !webglSupported()) return null;
    const profile = inspectProfile(consoleName);
    return profile.width / profile.height;
  },
  shelfCasePose(element) {
    for (const stage of stages) {
      if (!(stage instanceof ShelfStage) || !stage.host.contains(element)) continue;
      const actor = stage.actors.get(element.dataset.id);
      if (actor) return {
        width: element.getBoundingClientRect().height * actor.model.size.x / actor.model.size.y,
        pitch: actor.pivot.rotation.x, yaw: actor.pivot.rotation.y,
      };
    }
    return null;
  },
  shelfCaseWidth(element) { return this.shelfCasePose(element)?.width ?? element.getBoundingClientRect().width; },
  refreshShelf(element) {
    for (const stage of stages) {
      if (stage instanceof ShelfStage && stage.host.contains(element)) {
        stage.dirty = true;
        stage.update(0, performance.now());
      }
    }
  },
  clearArtwork() {
    for (const promise of artworkCache.values()) promise.then(faces => Object.values(faces).forEach(texture => texture.dispose()));
    artworkCache.clear();
  },
  /** Which consoles have a case to draw; the host keeps flat covers for the rest. */
  hasCase: (consoleName) => !!modelFor(consoleName) && webglSupported(),
  shelf: (host) => webglSupported() ? new ShelfStage(host) : null,
  single: (host, fit, surface, before) => webglSupported() ? new CaseStage(host, fit, surface, before) : null,
  preload: (consoleName) => { const model = modelFor(consoleName); if (model && webglSupported()) void loadModel(model); },
};
