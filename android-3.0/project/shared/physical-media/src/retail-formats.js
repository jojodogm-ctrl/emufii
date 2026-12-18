import { profileFor } from './profiles.js';

export const retailSizes = {
  jewel: [142, 125, 10],
  keep: [135, 190, 15],
  bluray: [135, 171, 14],
  clamshell: [135, 175, 25],
  pocket: [125, 125, 22],
  portable: [105, 135, 12],
  bigbox: [190, 235, 36],
};

const formats = {
  jewel: ['ps1', 'psx', 'saturn', 'dreamcast', 'segacd', 'neogeocd'],
  keep: ['xbox', 'xbox360'],
  bluray: ['ps3'],
  clamshell: ['mastersystem', 'megadrive', 'sega32x', '32x', 'neogeo', 'gamegear'],
  pocket: ['gbc', 'ngp', 'ngpc', 'fds'],
  portable: ['psvita'],
  bigbox: ['arcade', 'naomi', 'atomiswave', 'windows', 'scummvm', 'dos'],
};
const formatByConsole = new Map(Object.entries(formats).flatMap(([format, ids]) => ids.map(id => [id, format])));

export function retailFormat(consoleName) {
  return formatByConsole.get(String(consoleName).toLowerCase().replace(/[ _-]/g, ''));
}

export function inspectProfile(consoleName) {
  const profile = profileFor(consoleName);
  const format = retailFormat(consoleName);
  if (profile.model || !format) return profile;
  const [width, height, depth] = retailSizes[format];
  const optical = ['jewel', 'keep', 'bluray'].includes(format);
  return { name: consoleName, model: 'retail-' + format, shape: 'retail', media: optical ? 'disc' : 'card',
    caseWidthM: width / 1000, width: width * .016, height: height * .016, depth: depth * .016,
    print: width / height, accent: '#596371' };
}

export function fitRetailFace(image, aspect) {
  if (Math.abs(image.width / image.height / aspect - 1) < .02) return null;
  const canvas = document.createElement('canvas');
  canvas.height = Math.min(1024, Math.max(image.height, Math.ceil(image.width / aspect)));
  canvas.width = Math.max(1, Math.round(canvas.height * aspect));
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = '#33383b';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  const scale = Math.min(canvas.width / image.width, canvas.height / image.height);
  const w = image.width * scale, h = image.height * scale;
  ctx.drawImage(image, (canvas.width - w) / 2, (canvas.height - h) / 2, w, h);
  return canvas;
}
