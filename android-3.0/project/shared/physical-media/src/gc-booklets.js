import entries from '../assets/booklets/gamecube.json';
export const GC_BOOKLET = { center: [-.067, 0, .0021], size: [.105, .178], thickness: .0018, cover: 1 };

export function matchedBooklet(payload) {
  // The region character in the six-byte disc ID matters. Never put an English US booklet into the PAL box.
  const selected = payload.manuals?.find(m => m.kind === 'instruction-booklet');
  return selected ? entries.find(e => e.id === selected.id) : entries.find(e => e.code === payload.productCode);
}

/** A plain cover in the booklet's 105 × 178 mm proportions: paper, a frame and the game's title, no publisher artwork. */
export function bookletCover(title) {
  const canvas = document.createElement('canvas');
  canvas.width = 420;
  canvas.height = 712;
  const context = canvas.getContext('2d');
  context.fillStyle = '#f4f1ea';
  context.fillRect(0, 0, 420, 712);
  context.strokeStyle = '#d6d0c2';
  context.lineWidth = 2;
  context.strokeRect(22, 22, 376, 668);
  context.fillStyle = '#2f3b47';
  context.font = '600 34px sans-serif';
  let line = '', y = 250;
  for (const word of String(title || '').slice(0, 120).split(/\s+/)) {
    if (context.measureText(`${line} ${word}`).width > 320 && line) {
      context.fillText(line, 50, y, 320); line = word; y += 44;
    } else line += `${line ? ' ' : ''}${word}`;
    if (y > 420) break;
  }
  context.fillText(line, 50, y, 320);
  context.fillStyle = '#c9c2b2';
  context.fillRect(50, y + 28, 96, 4);
  for (const [top, width] of [[560, 320], [584, 320], [608, 210]]) context.fillRect(50, top, width, 6);
  return canvas;
}
