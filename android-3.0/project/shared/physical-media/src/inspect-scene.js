import { isRoundDisc, cartridgeSeat, cartridgeFeel, smoother } from './profiles.js';
import { GC_BOOKLET, matchedBooklet } from './gc-booklets.js';
import * as THREE from 'three';
import { cartridgeSlotScale, seatedCartridgeScale } from './cartridge-slot.js';
import { caseShellMaterials, cartridgeShellPainter, shellPainter } from './shell-colors.js';
import {
  texturesFor, assetsFor, loadModel, detailedCase, jewelCase, makeDisc, gameCard, disposeObject, plane, paper, plastic, canvasTexture,
  PLASTIC_TONE, FILM_KEPT,
} from './scene.js';
// Where the booklet rests inside the lid, in the lid's own metres: against the inner face, under the clips.
// `cover` is the sign of the lid-local Z the booklet's cover faces (the DS lids open flat toward +Z,
// the PS2 lid's inner face looks down -Z, the jewel insert shows through the clear lid toward +Z).
const WII_BOOKLET = { center: [-.0675, 0, .0021], size: [.119, .173], thickness: .0018, cover: 1 };
const BOOKLETS = {
  'gc-retail': GC_BOOKLET,
  'wii-retail': WII_BOOKLET,
  'wiiu-retail': WII_BOOKLET,
  'psp-retail': { center: [-.052, 0, .0022], size: [.092, .159], thickness: .0018, cover: 1 },
  'switch-retail': { center: [-.0523, 0, .0022], size: [.093, .153], thickness: .0012, cover: 1 },
  'ds-eu': { center: [-0.0675, 0, 0.0052], size: [0.117, 0.105], thickness: 0.0024, cover: 1 },
  '3ds-oem': { center: [-0.0675, 0, 0.0036], size: [0.117, 0.105], thickness: 0.0020, cover: 1 },
  'ps2-pal': { center: [0, 0, 0.0038], size: [0.121, 0.174], thickness: 0.0024, cover: -1 },
  jewel: { center: [0.068, 0, 0.0034], size: [0.1195, 0.1195], thickness: 0.0012, cover: 1 },
};

export const INSERT = {
  card: { ready: 450, touch: 660, push: 700, seat: 820, done: 1150 },
  disc: { ready: 450, contact: 950, drawn: 2150, done: 2450 },
  // A SNES, N64 or NES cartridge, as the launch has it: over the slot, lowered into its mouth, rested, pushed home
  // until it clicks, and left standing there a moment.
  cartridge: { ready: 700, drop: [700, 1300], push: [1650, 2400], done: 3000 },
};

const INSERT_STEP_MS = 34;
const clamp = (value, low, high) => Math.max(low, Math.min(high, value));
const smooth = (t) => { const s = clamp(t, 0, 1); return s * s * (3 - 2 * s); };
const easeIn = (t) => { const s = clamp(t, 0, 1); return s * s; };
const easeOut = (t) => { const s = clamp(t, 0, 1); return 1 - (1 - s) * (1 - s); };
const span = (time, start, end) => clamp((time - start) / (end - start), 0, 1);

/** A critically damped spring: `value` chases `target`; `instant` jumps there. */
function spring(initial, stiffness = 140, damping = 0.92) {
  return { value: initial, target: initial, velocity: 0, stiffness, damping };
}
function step(s, dt, instant) {
  if (instant) { s.value = s.target; s.velocity = 0; return; }
  const k = s.stiffness, c = 2 * Math.sqrt(k) * s.damping;
  s.velocity += ((s.target - s.value) * k - c * s.velocity) * dt;
  s.value += s.velocity * dt;
  if (Math.abs(s.target - s.value) < 1e-4 && Math.abs(s.velocity) < 1e-3) { s.value = s.target; s.velocity = 0; }
}
const settled = (s) => s.value === s.target && s.velocity === 0;

function spinState() { return { yaw: spring(0, 90, 1), pitch: spring(0, 90, 1), vyaw: 0, vpitch: 0 }; }

function makeBooklet(spec) {
  const [width, height] = spec.size;
  const group = new THREE.Group();
  group.visible = false;
  const edge = plastic(0xf1ede5, .9);
  const front = paper(null);
  group.add(new THREE.Mesh(new THREE.BoxGeometry(width, height, spec.thickness), [edge, edge, edge, edge, front, edge]));
  let texture = null;
  return {
    group,
    get textures() { return texture ? [texture] : []; },
    setCover(canvas, metadata) {
      texture?.dispose(); texture = null; front.map = null;
      group.visible = !!canvas && metadata?.kind === 'instruction-booklet';
      if (group.visible) {
        const copy = document.createElement('canvas');
        const ratio = Math.min(1, 1024 / Math.max(canvas.width, canvas.height));
        copy.width = Math.max(1, Math.round(canvas.width * ratio));
        copy.height = Math.max(1, Math.round(canvas.height * ratio));
        copy.getContext('2d').drawImage(canvas, 0, 0, copy.width, copy.height);
        texture = canvasTexture(copy); front.map = texture;
      }
      front.needsUpdate = true;
    },
  };
}

function retailCard(profile, textures, colorable) {
  if (textures.mediaPhoto && !colorable) {
    const image = textures.mediaPhoto.image;
    const scale = Math.min(profile.width * .72 / image.width, profile.height * .68 / image.height);
    const group = new THREE.Group();
    const front = paper(textures.mediaPhoto);
    front.transparent = true;
    plane(group, image.width * scale, image.height * scale, front, 0, 0, 0);
    return group;
  }
  const w = profile.width * .55, h = profile.height * .48;
  const shell = plastic(0x42464a, .78);
  shell.name = 'shell';
  const card = new THREE.Mesh(new THREE.BoxGeometry(w, h, .08), shell);
  const picture = textures.mediaPhoto;
  const label = paper(picture || textures.media);
  label.transparent = !!picture;
  const fit = picture ? Math.min(w * .86 / picture.image.width, h * .84 / picture.image.height) : 0;
  plane(card, picture ? picture.image.width * fit : w * .92, picture ? picture.image.height * fit : h * .9, label, 0, 0, .041);
  return card;
}

export async function createInspectScene(host, profile, payload, emit = () => {}) {
  const renderer = new THREE.WebGLRenderer({ antialias: true, alpha: true, powerPreference: 'low-power' });
  // In the host's shelf zoom the page takes the shelf's own case over in place, as the two-screen launch does over
  // the library, and draws it the launch's way: at the screen's density, mapped linearly like the shelf's view.
  const dark = payload.host === 'shelf';
  const preview = payload.appearancePreview === true;
  renderer.setPixelRatio(dark ? (window.devicePixelRatio || 1) : Math.min(window.devicePixelRatio || 1, 1.75));
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  renderer.toneMapping = dark ? THREE.LinearToneMapping : THREE.ACESFilmicToneMapping;
  // .98 as the launch over the library, and the last 1 % measured against the shelf's own zoom on the Thor.
  renderer.toneMappingExposure = dark ? .989 : 1.18;
  renderer.shadowMap.enabled = true;
  renderer.shadowMap.type = dark ? THREE.PCFShadowMap : THREE.PCFSoftShadowMap;
  host.appendChild(renderer.domElement);
  const scene = new THREE.Scene();
  const camera = new THREE.OrthographicCamera(-4, 4, 3, -3, .1, 40);
  camera.position.set(0, 0, 12);
  scene.add(new THREE.HemisphereLight(0xf5faff, 0x8097af, 1.5));
  const key = new THREE.DirectionalLight(0xfff8ee, 3.4);
  key.position.set(-3, 6, 8); scene.add(key);
  key.castShadow = true;
  key.shadow.mapSize.set(1024, 1024);
  Object.assign(key.shadow.camera, { left: -5, right: 5, top: 5, bottom: -5, near: .1, far: 22 });
  key.shadow.bias = -.00015; key.shadow.normalBias = .009;
  const fill = new THREE.DirectionalLight(0xa1dbff, 1.1);
  fill.position.set(5, 2, -3); scene.add(fill);
  const optical = isRoundDisc(profile) || profile.media === 'umd';
  const assets = assetsFor(profile);
  const resources = await Promise.allSettled([
    texturesFor(profile, payload),
    loadModel(assets.box),
    assets.media ? loadModel(assets.media) : Promise.resolve(null),
  ]);
  if (resources.some(result => result.status === 'rejected')) {
    if (resources[0].status === 'fulfilled') for (const texture of Object.values(resources[0].value)) texture?.dispose();
    for (const index of [1, 2]) if (resources[index].status === 'fulfilled' && resources[index].value) disposeObject(resources[index].value);
    renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove();
    throw new Error('Physical media assets unavailable');
  }
  const textures = resources[0].value, box = resources[1].value, card = resources[2].value;
  let observer, booklet;
  try {
    const packaging = profile.shape === 'cd' ? jewelCase(profile, textures, box) : detailedCase(profile, textures, box);
    const modelScale = packaging.modelScale ?? profile.width / .142;
    const media = isRoundDisc(profile) ? makeDisc(profile, textures, card || box)
      : profile.shape === 'retail' ? retailCard(profile, textures, preview || payload.shellColors?.cartridge != null)
        : gameCard(card, textures, modelScale);
    const caseGroup = packaging.group;
    const lid = box.getObjectByName('case_lid');
    const bookletSpec = BOOKLETS[profile.model] || box.children[0].userData.booklet;
    booklet = makeBooklet(bookletSpec);
    const initialBooklet = textures.booklet && matchedBooklet(payload);
    if (initialBooklet) booklet.setCover(textures.booklet.image, { kind: 'instruction-booklet' });
    scene.add(caseGroup, media, booklet.group);
    // The launch's tone over the library: the white plastic glared over the dark, the sleeve laid a haze on the art.
    const printed = new Set(['front', 'back', 'spine', 'full'].map(key => textures[key]).filter(Boolean));
    const waiting = !payload.reducedMotion && [...printed].some(texture => texture.userData.shelfInk);
    if (dark) {
      const adjusted = new Set();
      for (const texture of Object.values(textures)) if (texture) texture.anisotropy = renderer.capabilities.getMaxAnisotropy();
      caseGroup.traverse(child => {
        for (const material of [child.isMesh && child.material].flat().filter(Boolean)) {
          if (adjusted.has(material)) continue;
          adjusted.add(material);
          if (material.name?.includes('sleeve')) material.opacity *= FILM_KEPT;
          else if (material.color && !material.map && !material.userData.authoredTranslucency && !material.userData.keepWhite && !material.name?.startsWith('artwork_')) material.color.multiplyScalar(PLASTIC_TONE);
          // shelf.mjs rewrites the models knowing only KHR_materials_unlit: their clearcoat and ior are dropped there.
          // Kept here, the clearcoat laid a white sheen over the PS2's blue that the shelf's case never had.
          if (material.isMeshPhysicalMaterial) { material.clearcoat = 0; material.ior = 1.5; material.needsUpdate = true; }
        }
        // The shelf prints its covers unlit, as paper (shelf.mjs): lit here, the same scan read 6 % brighter.
        if (child.isMesh && !Array.isArray(child.material) && printed.has(child.material.map) && !child.material.map.userData.shelfInk) {
          const lit = child.material;
          child.material = new THREE.MeshBasicMaterial({
            map: lit.map, color: lit.color, transparent: lit.transparent, opacity: lit.opacity, side: lit.side, depthWrite: lit.depthWrite,
          });
          lit.dispose();
        }
      });
    }
    const colors = payload.shellColors;
    const paintCase = preview || colors?.box != null ? shellPainter(caseGroup, caseShellMaterials(profile.model)) : null;
    const paintCard = preview || colors?.cartridge != null ? cartridgeShellPainter(media, profile.media) : null;
    paintCase?.(colors?.box);
    paintCard?.(colors?.cartridge);
    for (const model of [caseGroup, media, booklet.group]) model.traverse(child => {
      if (!child.isMesh) return;
      const transparentFilm = child.material?.transparent && child.material.opacity < .3;
      child.castShadow = !transparentFilm; child.receiveShadow = !transparentFilm;
    });
    const shadowCanvas = document.createElement('canvas'); shadowCanvas.width = 128; shadowCanvas.height = 128;
    const ctx = shadowCanvas.getContext('2d');
    const gradient = ctx.createRadialGradient(64, 64, 0, 64, 64, 64);
    gradient.addColorStop(0, '#34557330'); gradient.addColorStop(1, '#34557300');
    ctx.fillStyle = gradient; ctx.fillRect(0, 0, 128, 128);
    const shadow = plane(scene, 4.7, .7, new THREE.MeshBasicMaterial({ map: canvasTexture(shadowCanvas), transparent: true, depthWrite: false }), 0, -1.7, -1);
    const mediaBounds = new THREE.Box3().setFromObject(media);
    const mediaSize = mediaBounds.getSize(new THREE.Vector3());
    let previewBounds;
    if (preview) {
      packaging.setOpen(0);
      const closed = new THREE.Box3().setFromObject(caseGroup);
      packaging.setOpen(1);
      const opened = new THREE.Box3().setFromObject(caseGroup);
      packaging.setOpen(0);
      const dimensions = bounds => ({ center: bounds.getCenter(new THREE.Vector3()), size: bounds.getSize(new THREE.Vector3()) });
      previewBounds = { closed: dimensions(closed), open: dimensions(opened), media: dimensions(mediaBounds) };
    }
    let previewPose = 'closed';
    let insertion = null, inserted = false, disposed = false, frame = 0, last = 0, usualStep = 1000 / 60, instant = !!payload.reducedMotion;
    const paced = payload.paced === true;
    const instantRender = instant, insertionSpeed = payload.reducedMotion ? 20 : 1;
    let halfHeight = 3.4, aspect = 1.6;
    // A host's framing on top of the page's own: a zoom about the middle and a shift, in CSS pixels.
    const framing = { zoom: 1, x: 0, y: 0 };
    // A host's reframing played here, in the page's own frames: driven from the host it cost a call and a second
    // draw on every frame, and the box stuttered as it opened.
    let reframing = null;
    const EASES = { out: t => 1 - Math.pow(1 - t, 4), inOut: t => t < .5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2 };
    const applyFraming = () => {
      const perPixel = 2 * halfHeight / framing.zoom / Math.max(1, host.clientHeight);
      camera.zoom = framing.zoom;
      camera.position.x = -framing.x * perPixel;
      camera.position.y = framing.y * perPixel;
      camera.updateProjectionMatrix();
    };
    const resize = () => {
      const width = Math.max(1, host.clientWidth), height = Math.max(1, host.clientHeight);
      aspect = width / height;
      halfHeight = Math.max(3.2, 2.8 / aspect);
      camera.left = -halfHeight * aspect; camera.right = halfHeight * aspect;
      camera.top = halfHeight; camera.bottom = -halfHeight;
      applyFraming(); renderer.setSize(width, height, false);
      invalidate();
    };
    observer = new ResizeObserver(resize); observer.observe(host); resize();

    const state = { open: false, extracted: false, manual: false, autoRotate: false, front: false };
    const open = spring(0, 60, .95), lift = spring(0, 70, .92), read = spring(0, 70, .95), face = spring(0, 70, .95);
    const spins = { case: spinState(), media: spinState(), book: spinState() };
    const subject = () => preview ? (previewPose === 'cartridge' ? 'media' : 'case') : state.manual ? 'book' : state.extracted ? 'media' : 'case';

    const extractionOrientation = new THREE.Quaternion().setFromEuler(new THREE.Euler(-.04, .24, .025));
    const insertionOrientation = new THREE.Quaternion().setFromEuler(new THREE.Euler(optical ? 0 : -.12, 0, 0));
    const scratch = { position: new THREE.Vector3(), quaternion: new THREE.Quaternion(), scale: new THREE.Vector3(), matrix: new THREE.Matrix4(), euler: new THREE.Euler() };
    const bookHome = new THREE.Matrix4().compose(
      new THREE.Vector3(...bookletSpec.center),
      new THREE.Quaternion().setFromEuler(new THREE.Euler(0, bookletSpec.cover < 0 ? Math.PI : 0, 0)),
      new THREE.Vector3(1, 1, 1),
    );

    function spinQuaternion(spin) {
      return new THREE.Quaternion().setFromEuler(scratch.euler.set(spin.pitch.value, spin.yaw.value, 0, 'YXZ'));
    }

    function render(now) {
      if (disposed) return;
      // Springs advance by elapsed time in 1/60 s sub-steps: a throttled or hidden window still settles.
      let remaining = Math.min(.5, last ? (now - last) / 1000 : 1 / 60);
      // The insertion is played on: past a late frame it resumes where it stood rather than leaping ahead. A machine
      // steadily slower than the display raises the bound with it rather than playing in slow motion.
      if (last) {
        const gap = now - last, bound = Math.max(INSERT_STEP_MS, usualStep * 2);
        if (paced && insertion && gap > bound) insertion.start += gap - bound;
        usualStep += (Math.min(gap, bound) - usualStep) * .2;
      }
      last = now;
      while (remaining > 1e-6) {
      const dt = Math.min(remaining, 1 / 60);
      remaining -= dt;
      for (const s of [open, lift, read, face]) step(s, dt, instant);
      for (const name of Object.keys(spins)) {
        const spin = spins[name], active = name === subject() && !insertion;
        if (active) {
          if (state.autoRotate && !dragging) spin.vyaw = THREE.MathUtils.lerp(spin.vyaw, .9, Math.min(1, dt * 4));
          spin.yaw.target += spin.vyaw * dt; spin.pitch.target = clamp(spin.pitch.target + spin.vpitch * dt, -1.1, 1.1);
          if (!dragging) { spin.vyaw *= Math.pow(.12, dt); spin.vpitch *= Math.pow(.05, dt); }
          if (Math.abs(spin.vyaw) < .01 && !(state.autoRotate && !dragging)) spin.vyaw = 0;
          if (Math.abs(spin.vpitch) < .01) spin.vpitch = 0;
        } else { spin.vyaw = spin.vpitch = 0; spin.yaw.target = 0; spin.pitch.target = 0; }
        step(spin.yaw, dt, instant); step(spin.pitch, dt, instant);
      }
      }
      if (reframing) {
        const r = reframing, t = Math.min(1, (now - r.start) / r.ms), e = (EASES[r.ease] || EASES.out)(t);
        framing.zoom = r.from.zoom + (r.to.zoom - r.from.zoom) * e;
        framing.x = r.from.x + (r.to.x - r.from.x) * e;
        framing.y = r.from.y + (r.to.y - r.from.y) * e;
        applyFraming();
        if (t >= 1) reframing = null;
      }
      const f = { open: open.value, lift: lift.value, read: read.value };
      // Front on: the case as a host's own 3D view shows it, square to the camera, so the two can hand over.
      const rest = 1 - face.value;
      const away = Math.max(f.lift, f.read);
      // The case: opens on its hinge, and steps back while the game or the booklet is out.
      const caseScale = 1.1 * (1 - away * .32) - f.read * .12;
      caseGroup.scale.setScalar(caseScale);
      // Side steps shrink with the view: a portrait phone keeps the case on screen.
      const reach = Math.min(1, aspect / 1.3);
      caseGroup.position.set((f.open * .85 - f.lift * 1.1 - f.read * 2.3) * reach, .05 * rest + away * .5, -away * 1.4);
      caseGroup.quaternion.setFromEuler(scratch.euler.set(-.10 * rest - f.open * .08 - away * .12, -.28 * rest + f.open * .08, -.045 * rest + f.open * .045))
        .premultiply(spinQuaternion(spins.case));
      packaging.setOpen(f.open);
      if (packaging.setExtraction) f.lift = packaging.setExtraction(f.lift);
      caseGroup.updateMatrixWorld(true);
      // The game: in its tray until lifted, then floating in front, then on its way into the slot.
      const home = packaging.mediaHome.clone().applyMatrix4(caseGroup.matrixWorld);
      const extracted = new THREE.Vector3((.3 - f.read * 2.6) * reach, .28 - f.read * .3, 2.4 - f.read * .9);
      media.position.copy(home).lerp(extracted, f.lift);
      media.quaternion.copy(caseGroup.quaternion).slerp(extractionOrientation.clone().premultiply(spinQuaternion(spins.media)), f.lift);
      media.scale.setScalar(THREE.MathUtils.lerp(caseScale, optical ? 1.16 : 1.55, f.lift));
      media.visible = !inserted;
      // The booklet: in the lid, or lifted out and opened in front of everything.
      lid.updateMatrixWorld(true);
      scratch.matrix.multiplyMatrices(lid.matrixWorld, bookHome).decompose(scratch.position, scratch.quaternion, scratch.scale);
      const reading = new THREE.Vector3(.35 * reach, .2, 3.2);
      booklet.group.position.copy(scratch.position).lerp(reading, f.read);
      booklet.group.quaternion.copy(scratch.quaternion).slerp(new THREE.Quaternion().setFromEuler(scratch.euler.set(-.06, 0, 0)).premultiply(spinQuaternion(spins.book)), f.read);
      // Two pages side by side must fit the view, portrait included.
      const readScale = Math.min(1.45, halfHeight * aspect * .88 / (bookletSpec.size[0] * modelScale));
      booklet.group.scale.setScalar(THREE.MathUtils.lerp(scratch.scale.x, modelScale * readScale, f.read));
      shadow.material.opacity = dark ? 0 : (1 - away) * rest;
      shadow.scale.x = 1 + f.open * .35;
      if (previewBounds) posePreview(f.open, lift.value);
      if (insertion) poseInsertion(now);
      renderer.render(scene, camera);
      const moving = insertion || reframing || state.autoRotate || dragging ||
        (waiting && state.open && !state.front && !state.manual) ||
        ![open, lift, read, face].every(settled) ||
        Object.values(spins).some(spin => spin.vyaw || spin.vpitch || !settled(spin.yaw) || !settled(spin.pitch));
      frame = moving ? requestAnimationFrame(render) : 0;
      if (!moving) last = 0;
    }
    function invalidate() { if (!frame && !disposed) frame = requestAnimationFrame(render); }

    function posePreview(opened, lifted) {
      const bounds = previewBounds;
      const span = ({ size }) => Math.max(size.x / aspect, size.y);
      const caseScale = halfHeight * 1.42 / THREE.MathUtils.lerp(span(bounds.closed), span(bounds.open), opened) * (1 - .38 * lifted);
      const spread = halfHeight * aspect * .24 * lifted;
      caseGroup.scale.setScalar(caseScale);
      caseGroup.quaternion.setFromEuler(scratch.euler.set(-.12 - .18 * opened, -.42 + .32 * opened, -.035))
        .premultiply(spinQuaternion(spins.case));
      caseGroup.position.copy(bounds.closed.center).lerp(bounds.open.center, opened)
        .applyQuaternion(caseGroup.quaternion).multiplyScalar(-caseScale);
      caseGroup.position.x -= spread;
      caseGroup.updateMatrixWorld(true);

      const hovering = new THREE.Quaternion().setFromEuler(scratch.euler.set(-.12, .27, -.035))
        .premultiply(spinQuaternion(spins.media));
      const cardScale = halfHeight * 1.26 / span(bounds.media);
      const cardCenter = scratch.position.copy(bounds.media.center).applyQuaternion(hovering).multiplyScalar(-cardScale);
      cardCenter.x += spread * .73;
      media.position.copy(packaging.mediaHome).applyMatrix4(caseGroup.matrixWorld).lerp(cardCenter, lifted);
      media.quaternion.copy(caseGroup.quaternion).slerp(hovering, lifted);
      media.scale.setScalar(THREE.MathUtils.lerp(caseScale, cardScale, lifted));
      media.visible = opened > .02 || lifted > .02;
      booklet.group.visible = shadow.visible = false;
    }

    function poseInsertion(now) {
      const t = (now - insertion.start) * insertionSpeed;
      if (profile.shape === 'carton') { poseCartridge(t); return; }
      const timing = optical ? INSERT.disc : INSERT.card;
      const compact = cartridgeSlotScale(profile, mediaSize.x, mediaSize.y);
      const scale = (optical ? 1.16 : 1.55) * seatedCartridgeScale(compact, span(t, 0, optical ? timing.contact : timing.touch));
      const height = mediaSize.y * scale;
      const readyY = -halfHeight + height * .5 + .35;
      const u = smooth(span(t, 0, timing.ready));
      media.position.copy(insertion.from.position).lerp(new THREE.Vector3(0, readyY, 3.1), u);
      media.quaternion.copy(insertion.from.quaternion).slerp(insertionOrientation, u);
      media.scale.setScalar(THREE.MathUtils.lerp(insertion.from.scale, scale, u));
      const fire = (name, at) => { if (t >= at && !insertion.fired.has(name)) { insertion.fired.add(name); emit('cue', { name }); } };
      if (!optical) {
        // Spring-loaded like an SD card: a fast snap to the first click, a short push to the second.
        const touchY = -halfHeight - height * .22, seatY = -halfHeight - height * .55;
        if (t >= timing.ready) media.position.y = THREE.MathUtils.lerp(readyY, touchY, easeIn(span(t, timing.ready, timing.touch)));
        if (t >= timing.push) media.position.y = THREE.MathUtils.lerp(touchY, seatY, easeOut(span(t, timing.push, timing.seat)));
        fire('card-touch', timing.touch); fire('card-seat', timing.seat);
      } else {
        // The drive takes it from the edge, slowly and at one speed, as a slot-loading console does.
        const contactY = -halfHeight + height * .40, drawnY = -halfHeight - height * .56;
        if (t >= timing.ready) media.position.y = THREE.MathUtils.lerp(readyY, contactY, easeOut(span(t, timing.ready, timing.contact)));
        if (t >= timing.contact) {
          const d = span(t, timing.contact, timing.drawn);
          media.position.y = THREE.MathUtils.lerp(contactY, drawnY, d);
          if (isRoundDisc(profile)) media.rotateZ(-.35 * d);
        }
        fire('disc-draw', timing.contact);
      }
      media.visible = media.position.y > -halfHeight - height * .6;
      if (t >= timing.done) {
        const done = insertion; insertion = null; inserted = true;
        done.resolve('completed');
        emit('inserted', {});
      }
    }

    function poseCartridge(t) {
      const timing = INSERT.cartridge;
      const feel = insertion.feel || (insertion.feel = cartridgeFeel());
      const compact = cartridgeSlotScale(profile, mediaSize.x, mediaSize.y);
      const scale = 1.55 * seatedCartridgeScale(compact, span(t, 0, timing.drop[1]));
      const height = mediaSize.y * scale;
      const readyY = -halfHeight + height * .5 + .35;
      const u = smooth(span(t, 0, timing.ready));
      media.position.copy(insertion.from.position).lerp(new THREE.Vector3(0, readyY, 3.1), u);
      media.quaternion.copy(insertion.from.quaternion).slerp(insertionOrientation, u);
      media.scale.setScalar(THREE.MathUtils.lerp(insertion.from.scale, scale, u));
      const drop = smoother(span(t, ...timing.drop)), seat = cartridgeSeat(t, feel, timing.push);
      const mouth = -halfHeight + height * (.5 - .14), seated = -halfHeight + height * (.5 - .36);
      media.position.y = THREE.MathUtils.lerp(media.position.y, mouth, drop) + (seated - mouth) * seat.home;
      const push = smooth(span(t, ...timing.push));
      media.rotation.z += feel.lean * drop * (1 - push) + seat.lean * push;
      const fire = (name, at) => { if (t >= at && !insertion.fired.has(name)) { insertion.fired.add(name); emit('cue', { name }); } };
      fire('card-touch', timing.drop[1]); fire('card-seat', timing.push[1]);
      media.visible = true;
      if (t >= timing.done) {
        const done = insertion; insertion = null; inserted = true;
        done.resolve('completed');
        emit('inserted', {});
      }
    }

    let dragging = false, pointer = null;
    const canvas = renderer.domElement;
    const onDown = (event) => {
      if (insertion || !event.isPrimary) return;
      dragging = true; pointer = { x: event.clientX, y: event.clientY, time: performance.now() };
      const spin = spins[subject()]; spin.vyaw = spin.vpitch = 0;
      try { canvas.setPointerCapture(event.pointerId); } catch { /* nothing to capture */ }
      invalidate();
    };
    const onMove = (event) => {
      if (!dragging || !pointer) return;
      const spin = spins[subject()], now = performance.now();
      const dx = event.clientX - pointer.x, dy = event.clientY - pointer.y, dt = Math.max(1, now - pointer.time) / 1000;
      spin.yaw.target += dx * .0085; spin.pitch.target = clamp(spin.pitch.target + dy * .0065, -1.1, 1.1);
      spin.vyaw = dx * .0085 / dt * .5; spin.vpitch = dy * .0065 / dt * .5;
      pointer = { x: event.clientX, y: event.clientY, time: now };
      invalidate();
    };
    const onUp = () => {
      if (!dragging) return;
      dragging = false;
      const spin = spins[subject()];
      if (pointer && performance.now() - pointer.time > 90) spin.vyaw = spin.vpitch = 0;
      spin.vyaw = clamp(spin.vyaw, -6, 6); spin.vpitch = clamp(spin.vpitch, -4, 4);
      pointer = null;
      invalidate();
    };
    const onWheel = (event) => {
      if (insertion) return;
      const spin = spins[subject()];
      spin.yaw.target += (event.deltaX || event.deltaY) * .003;
      event.preventDefault();
      invalidate();
    };
    canvas.addEventListener('pointerdown', onDown);
    canvas.addEventListener('pointermove', onMove);
    canvas.addEventListener('pointerup', onUp);
    canvas.addEventListener('pointercancel', onUp);
    canvas.addEventListener('wheel', onWheel, { passive: false });

    function apply(next) {
      if (insertion) return state;
      const wanted = { ...state, ...next };
      if (!wanted.open) { wanted.extracted = false; wanted.manual = false; }
      if (wanted.manual && !state.manual) wanted.autoRotate = false;
      Object.assign(state, wanted);
      open.target = state.open ? 1 : 0;
      lift.target = state.extracted ? 1 : 0;
      read.target = state.manual ? 1 : 0;
      face.target = state.front ? 1 : 0;
      // Square to the host's view means untouched by any turn, or the two cases would not lie one on the other.
      if (state.front) for (const spin of Object.values(spins)) { spin.yaw.target = 0; spin.pitch.target = 0; spin.vyaw = spin.vpitch = 0; }
      emit('state', { state: { ...state } });
      invalidate();
      return { ...state };
    }

    invalidate();
    return {
      get state() { return { ...state }; },
      set: apply,
      appearance(colors, pose) {
        paintCase?.(colors?.box);
        paintCard?.(colors?.cartridge);
        if (preview) {
          previewPose = pose;
          open.target = pose === 'open' || pose === 'cartridge' ? 1 : 0;
          lift.target = pose === 'cartridge' ? 1 : 0;
        }
        invalidate();
      },
      setManualCover(canvas, metadata) {
        // The PDF may start with a printer's proof containing the back, front and crop marks.
        const cover = initialBooklet && metadata?.id === initialBooklet.id ? textures.booklet.image : canvas;
        booklet.setCover(cover, metadata); invalidate();
      },
      get hasBooklet() { return booklet.group.visible; },
      spin(yaw, pitch = 0) {
        if (insertion) return;
        const spin = spins[subject()];
        spin.yaw.target += yaw; spin.pitch.target = clamp(spin.pitch.target + pitch, -1.1, 1.1);
        invalidate();
      },
      insert() {
        if (insertion) return insertion.promise;
        state.autoRotate = false; state.manual = false; read.target = 0;
        state.open = true; state.extracted = true; open.target = 1; lift.target = 1;
        emit('state', { state: { ...state } });
        let resolve;
        const promise = new Promise(r => { resolve = r; });
        // Starts once the game is out of its tray, so the hand-off is from wherever it floats.
        const deadline = performance.now() + 1500;
        const begin = () => {
          if (disposed) { resolve('skipped'); return; }
          if (!settled(open) || !settled(lift) || !settled(read)) {
            if (performance.now() < deadline) { setTimeout(begin, 40); invalidate(); return; }
            for (const s of [open, lift, read]) { s.value = s.target; s.velocity = 0; }
          }
          insertion = { start: performance.now(), from: { position: media.position.clone(), quaternion: media.quaternion.clone(), scale: media.scale.x }, fired: new Set(), resolve, promise };
          invalidate();
        };
        begin();
        return promise;
      },
      /** Deterministic poses for the visual checks: springs at their targets, one frame drawn. */
      settle(insertionTime) {
        instant = true;
        if (insertionTime != null && insertion) insertion.start = performance.now() - insertionTime;
        cancelAnimationFrame(frame); frame = 0;
        render(performance.now());
        instant = instantRender;
      },
      view(zoom = 1, x = 0, y = 0, ms = 0, ease = 'out') {
        const to = { zoom: Math.max(.05, Number(zoom) || 1), x: Number(x) || 0, y: Number(y) || 0 };
        if (ms > 0 && !instant) {
          reframing = { from: { ...framing }, to, start: performance.now(), ms, ease };
          invalidate();
          return;
        }
        reframing = null;
        Object.assign(framing, to);
        applyFraming();
        // Drawn now, not on the next animation frame: a host showing the page right after sees the new framing.
        cancelAnimationFrame(frame); frame = 0;
        render(performance.now());
      },
      /** The case's outline on screen, in CSS pixels of the page: where a host lines its own view up with it. */
      caseRect() {
        caseGroup.updateMatrixWorld(true);
        const bounds = new THREE.Box3().setFromObject(caseGroup);
        let left = Infinity, top = Infinity, right = -Infinity, bottom = -Infinity;
        const width = Math.max(1, host.clientWidth), height = Math.max(1, host.clientHeight);
        for (const x of [bounds.min.x, bounds.max.x]) for (const y of [bounds.min.y, bounds.max.y]) for (const z of [bounds.min.z, bounds.max.z]) {
          const p = new THREE.Vector3(x, y, z).project(camera);
          const px = (p.x + 1) / 2 * width, py = (1 - p.y) / 2 * height;
          left = Math.min(left, px); right = Math.max(right, px); top = Math.min(top, py); bottom = Math.max(bottom, py);
        }
        return { left, top, right, bottom, width, height };
      },
      get settled() {
        return !insertion && [open, lift, read, face].every(settled) &&
          Object.values(spins).every(spin => !spin.vyaw && !spin.vpitch && settled(spin.yaw) && settled(spin.pitch));
      },
      get triangles() { return renderer.info.render.triangles; },
      dispose() {
        if (disposed) return;
        disposed = true;
        cancelAnimationFrame(frame);
        for (const [name, handler] of [['pointerdown', onDown], ['pointermove', onMove], ['pointerup', onUp], ['pointercancel', onUp], ['wheel', onWheel]]) canvas.removeEventListener(name, handler);
        observer.disconnect(); disposeObject(scene);
        for (const texture of [...Object.values(textures), ...booklet.textures]) texture?.dispose();
        insertion?.resolve('skipped'); insertion = null;
        renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove();
      },
    };
  } catch (error) {
    observer?.disconnect();
    disposeObject(scene);
    disposeObject(box);
    if (card) disposeObject(card);
    for (const texture of [...Object.values(textures), ...(booklet?.textures || [])]) texture?.dispose();
    renderer.dispose(); renderer.forceContextLoss(); renderer.domElement.remove();
    throw error;
  }
}
