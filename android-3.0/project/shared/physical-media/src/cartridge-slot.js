import { smooth, profileFor } from './profiles.js';

// ds-card.glb is 33 × 35 mm. Fitted to that card, a SNES cartridge went in smaller than a DS card does: it is
// brought down to under twice a card's height and two and a half its width, still a cartridge beside it.
export function cartridgeSlotScale(profile, width, height) {
  if (profile.shape !== 'carton') return 1;
  const dsScale = profileFor('ds').width / .135;
  return Math.min(1, 2.5 * .033 * dsScale / width, 1.75 * .035 * dsScale / height);
}

// Shrunk on its way to the slot and kept that size into it: snapped small once seated and grown back as it went in,
// it jumped and then swelled.
export function seatedCartridgeScale(compact, progress) {
  const s = smooth(progress);
  return 1 - s + compact * s;
}
