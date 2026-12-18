const printAspects = {
  'switch-retail': 7.9 / 162, 'ds-eu': 18 / 115, '3ds-oem': 10.8 / 116,
  'gc-retail': 13 / 186, 'wii-retail': 13 / 186, 'wiiu-retail': 13 / 186,
  'psp-retail': 13 / 173, 'ps2-pal': 12.5 / 182,
};

export function spineAspect(profile) {
  return printAspects[profile.model] ?? (profile.height ? profile.depth / profile.height : 1 / 8);
}

export function fitSpine(image, aspect, region = [0, 1]) {
  const left = Math.round(image.width * region[0]);
  const width = Math.max(1, Math.round(image.width * region[1]));
  const landscape = width > image.height;
  const length = Math.max(width, image.height);
  const breadth = Math.min(width, image.height);
  if (breadth * 2 > length) return null;

  const canvas = document.createElement('canvas');
  canvas.height = Math.min(length, 1024);
  canvas.width = Math.max(1, Math.round(canvas.height * aspect));
  const ctx = canvas.getContext('2d');
  const scale = canvas.height / length;
  ctx.translate(canvas.width / 2, canvas.height / 2);
  if (landscape) ctx.rotate(Math.PI / 2);
  ctx.scale(scale, scale);
  ctx.translate(-width / 2, -image.height / 2);
  const pad = (canvas.width / scale - breadth) / 2;
  if (pad > 0) {
    if (landscape) {
      ctx.drawImage(image, left, 0, length, 1, 0, -pad, length, pad + 1);
      ctx.drawImage(image, left, breadth - 1, length, 1, 0, breadth - 1, length, pad + 1);
    } else {
      ctx.drawImage(image, left, 0, 1, length, -pad, 0, pad + 1, length);
      ctx.drawImage(image, left + breadth - 1, 0, 1, length, breadth - 1, 0, pad + 1, length);
    }
  }
  ctx.drawImage(image, left, 0, width, image.height, 0, 0, width, image.height);
  return canvas;
}
