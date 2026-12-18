import { createCanvas, loadImage } from '@napi-rs/canvas';
import sharp from 'sharp';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { side } from './rig.mjs';
import { vermilion, kickflip, observer } from './studies.mjs';

const root = fileURLToPath(new URL('../', import.meta.url));
const gallery = join(root, '../../mockups/profile-frames/src');
const size = 384;
const canvas = createCanvas(side, side);
const ctx = canvas.getContext('2d');
const output = createCanvas(size, size).getContext('2d');

async function render(id, variant, art, { draw, count, interval = 40 }) {
  const frames = [];
  const delay = [];
  for (let i = 0; i <= count; i++) {
    ctx.clearRect(0, 0, side, side);
    ctx.save();
    ctx.lineJoin = ctx.lineCap = 'round';
    if (i === 0 || i === count) ctx.drawImage(art, 0, 0);
    else draw(ctx, i / count);
    ctx.restore();
    output.clearRect(0, 0, size, size);
    output.imageSmoothingQuality = 'high';
    output.drawImage(canvas, 0, 0, size, size);
    frames.push(Buffer.from(output.getImageData(0, 0, size, size).data));
    delay.push(i === count ? 6400 - count * interval : interval);
  }
  const out = process.env.FRAME_OUTPUT || (id === 'the-observer' ? gallery : root);
  const file = id + '-' + variant + '.webp';
  const info = await sharp(Buffer.concat(frames), {
    raw: { width: size, height: size * frames.length, channels: 4, pageHeight: size },
  }).webp({ quality: 93, alphaQuality: 100, loop: 0, delay, effort: 5, smartSubsample: true }).toFile(join(out, file));
  console.log(file, Math.round(info.size / 1024) + ' KiB');
}

const rigs = { vermilion, kickflip, 'the-observer': observer };
export async function renderStudies() {
  for (const [id, rig] of Object.entries(rigs)) {
    if (process.argv.length > 2 && !process.argv.slice(2).includes(id)) continue;
    const art = await loadImage(join(gallery, id + '.png'));
    const [a, b] = rig(art);
    await render(id, 'a', art, a);
    await render(id, 'b', art, b);
  }
}
