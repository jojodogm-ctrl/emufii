import * as THREE from 'three';
import { phase } from './profiles.js';

export function cardboardCase(group, model, spec, scale, returnTray = false) {
  const tray = model.getObjectByName('cardboard_tray');
  const flap = model.getObjectByName('carton_flap');
  const tuck = model.getObjectByName('carton_tuck');
  const upper = model.getObjectByName('dust_upper');
  const lower = model.getObjectByName('dust_lower');
  const origin = tray.position.clone();
  const base = new THREE.Vector3(...spec.mediaHomeM);
  const axis = spec.openingEdge === 'top' ? 'y' : 'x';
  const travel = spec.trayTravelM;
  const mediaHome = base.clone().multiplyScalar(scale);
  // The tab slides out along the inside of the front wall: it may only unfold once the flap has carried its tip past
  // the end of the box, at sin(angle) = tab / flap depth. Folded early, it swung through the front wall.
  const clear = Math.asin(Math.min(1, TUCK_TAB_M / (tuck.position.z || DEFAULT_FLAP_DEPTH_M)));
  // Inside a closed box the card is in the dark. Shown at full light, the flap's pale inner face came out all at once
  // as it swung into view, four frames after the screen had dimmed, and the tray's end wall stood pale at the box's
  // open end where the carousel's case is dark. Each takes the light as the box opens; the tray as it is drawn out
  // too. Their materials are made their own at the first frame, not here: the scene still tones the model's after this.
  let opened = 0, drawn = 0;
  const shade = (part, lit) => part.traverse(child => {
    if (!child.isMesh || !child.material?.color) return;
    if (!child.material.userData.cardInk) {
      child.material = child.material.clone();
      child.material.userData.cardInk = child.material.color.clone();
    }
    child.material.color.copy(child.material.userData.cardInk).multiplyScalar(INSIDE_SHADE + (1 - INSIDE_SHADE) * lit);
  });
  const light = () => {
    shade(tray, Math.max(opened, drawn));
    for (const part of [flap, upper, lower]) shade(part, opened * opened);
  };
  return {
    group, modelScale: scale, mediaHome,
    setOpen(value) {
      const f = THREE.MathUtils.clamp(value, 0, 1);
      const swing = phase(f, .12, .8) * 2.05;
      flap.rotation.y = swing;
      tuck.rotation.y = swing < clear ? -swing : -clear + (Math.PI / 2 + clear) * phase(swing, clear, clear + TUCK_UNFOLD_RAD);
      upper.rotation.z = -phase(f, .48, 1) * 1.72;
      lower.rotation.z = phase(f, .42, .94) * 1.72;
      opened = phase(f, .12, .8);
      light();
    },
    setExtraction(value) {
      const slide = phase(value, 0, .50);
      // Straight out of its pocket first, square to the tray: drawn sideways at once, it crossed the tray's walls.
      const out = phase(value, .50, POCKET_CLEARED_AT);
      const lift = phase(value, .60, 1);
      const extension = returnTray ? slide * (1 - phase(value, POCKET_CLEARED_AT, 1)) : slide;
      const leave = returnTray ? 0 : phase(value, .80, 1);
      const framing = returnTray ? slide * opened : slide;
      group.position[axis] = THREE.MathUtils.lerp(group.position[axis], -travel * model.scale.x * group.scale.x * .5, framing);
      model.updateMatrix();
      mediaHome.copy(base); mediaHome[axis] += travel * slide; mediaHome.z += POCKET_CLEAR_M * out;
      mediaHome.applyMatrix4(model.matrix);
      tray.position.copy(origin); tray.position[axis] += travel * extension;
      tray.position.x += leave * (axis === 'x' ? .65 : -.65);
      tray.position.y -= leave * .20;
      tray.position.z -= leave * .12;
      tray.rotation.z = -.55 * leave;
      tray.visible = leave < .999;
      drawn = extension;
      light();
      return lift;
    },
  };
}

const TUCK_TAB_M = .013;
const DEFAULT_FLAP_DEPTH_M = .032;
const TUCK_UNFOLD_RAD = .7;
const INSIDE_SHADE = .4;

// The tray's walls reach 15 mm in front of the case's middle, the deepest cartridge 11 mm behind it.
const POCKET_CLEAR_M = .032;
const POCKET_CLEARED_AT = .64;
