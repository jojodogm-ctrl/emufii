import { createCanvas, Path2D } from '@napi-rs/canvas';

export const side = 512;
export const tau = Math.PI * 2;
export const clamp = t => Math.max(0, Math.min(1, t));
export const smooth = (a, b, t) => {
  const x = clamp((t - a) / (b - a));
  return x * x * (3 - 2 * x);
};
export const pulse = (a, b, c, d, t) => smooth(a, b, t) * smooth(d, c, t);

export function surface(paint) {
  const canvas = createCanvas(side, side);
  const c = canvas.getContext('2d');
  c.lineCap = c.lineJoin = 'round';
  paint(c);
  return canvas;
}

export function clip(c, d, draw) {
  c.save();
  c.clip(new Path2D(d));
  draw(c);
  c.restore();
}

export function cut(image, d) {
  return surface(c => clip(c, d, () => c.drawImage(image, 0, 0)));
}

export function fill(c, d, color) {
  c.fillStyle = color;
  c.fill(new Path2D(d));
}

export function stroke(c, d, color, width) {
  c.strokeStyle = color;
  c.lineWidth = width;
  c.stroke(new Path2D(d));
}

export function place(c, layer, x, y, angle, dx = 0, dy = 0, sx = 1, sy = sx) {
  c.save();
  c.translate(x + dx, y + dy);
  c.rotate(angle);
  c.scale(sx, sy);
  c.drawImage(layer, -x, -y);
  c.restore();
}

// Sample a textured surface on a joint grid. Rasterize adjoining triangles
// into the same buffer so fine ink strokes have no antialiased seams.
export function skin(layer, [x, y, w, h], step = 5) {
  const image = layer.getContext('2d').getImageData(0, 0, side, side).data;
  const canvas = createCanvas(side, side);
  const c = canvas.getContext('2d');
  const output = c.createImageData(side, side);
  const pixels = output.data;
  const z = new Float32Array(side * side);
  function triangle(a, b, d) {
    const bx = b[0] - a[0], by = b[1] - a[1], dx = d[0] - a[0], dy = d[1] - a[1];
    const det = bx * dy - by * dx;
    if (Math.abs(det) < 1e-5) return;
    const left = Math.max(0, Math.ceil(Math.min(a[0], b[0], d[0])));
    const right = Math.min(side - 1, Math.floor(Math.max(a[0], b[0], d[0])));
    const top = Math.max(0, Math.ceil(Math.min(a[1], b[1], d[1])));
    const bottom = Math.min(side - 1, Math.floor(Math.max(a[1], b[1], d[1])));
    for (let j = top; j <= bottom; j++) for (let i = left; i <= right; i++) {
      const px = i - a[0], py = j - a[1];
      const u = (px * dy - py * dx) / det;
      const v = (py * bx - px * by) / det;
      const r = 1 - u - v;
      if (u < -1e-6 || v < -1e-6 || r < -1e-6) continue;
      const index = j * side + i;
      const depth = r * a[2] + u * b[2] + v * d[2];
      if (depth < z[index]) continue;
      const tx = r * a[4] + u * b[4] + v * d[4];
      const ty = r * a[5] + u * b[5] + v * d[5];
      if (tx < 0 || ty < 0 || tx >= side - 1 || ty >= side - 1) continue;
      const ix = Math.floor(tx), iy = Math.floor(ty);
      const fx = tx - ix, fy = ty - iy;
      const k = (iy * side + ix) * 4, l = k + side * 4;
      const tl = (1 - fx) * (1 - fy) * image[k + 3], tr = fx * (1 - fy) * image[k + 7];
      const bl = (1 - fx) * fy * image[l + 3], br = fx * fy * image[l + 7];
      const alpha = tl + tr + bl + br;
      if (alpha < .5) continue;
      z[index] = depth;
      const light = (a[3] * r + b[3] * u + d[3] * v) / alpha;
      for (let ch = 0; ch < 3; ch++) {
        pixels[index * 4 + ch] = light * (image[k+ch]*tl + image[k+4+ch]*tr + image[l+ch]*bl + image[l+4+ch]*br);
      }
      pixels[index * 4 + 3] = alpha;
    }
  }
  return (ctx, pose) => {
    pixels.fill(0);
    z.fill(-Infinity);
    let previous;
    for (let j = y; j <= y + h; j += step) {
      const row = [];
      for (let i = x; i <= x + w; i += step) {
        const [px, py, depth = 0, light = 1] = pose(i, j);
        const k = row.push([px, py, depth, light, i, j]) - 1;
        if (previous && k) {
          triangle(previous[k-1], previous[k], row[k]);
          triangle(previous[k-1], row[k], row[k-1]);
        }
      }
      previous = row;
    }
    c.putImageData(output, 0, 0);
    ctx.drawImage(canvas, 0, 0);
  };
}
