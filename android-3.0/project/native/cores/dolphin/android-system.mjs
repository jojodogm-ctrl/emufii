import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const resources = [
  'GC/dsp_coef.bin', 'GC/dsp_rom.bin', 'GC/font_japanese.bin', 'GC/font_western.bin',
  'GC/font-licenses.txt', 'Resources/OSD_Font.ttf', 'Resources/OSD_Font_VeraMono_Copyright.txt',
];
const config = new Set([
  'Core', 'DSP', 'Video', 'Video_Enhancements', 'Video_Hacks', 'Video_Settings', 'Video_Stereoscopy',
  'WC24Patch', 'WC24Patch_Enabled',
]);

export function gameSettings(file, source) {
  const sections = new Map();
  let section;
  for (const raw of source.split('\n')) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    if (line.startsWith('[')) {
      section = line.slice(1, line.indexOf(']'));
      if (!sections.has(section)) sections.set(section, []);
    } else if (section) {
      sections.get(section).push(line);
    }
  }
  const enabled = new Set(sections.get('OnFrame_Enabled'));
  // SDA's startup fix contains a relocated block of game instructions.
  if (file === 'SDA.ini') enabled.clear();
  let active = false;
  const patches = (sections.get('OnFrame') ?? []).filter(line => {
    if (line.startsWith('$')) active = enabled.has(line);
    return active;
  });
  const found = new Set(patches.filter(line => line.startsWith('$')));
  if (found.size !== enabled.size) {
    throw new Error('Unmatched default patch in ' + file);
  }
  const result = [];
  for (const [name, lines] of sections) {
    if (config.has(name) && lines.length) result.push('[' + name + ']', ...lines, '');
  }
  if (enabled.size) result.push('[OnFrame]', ...patches, '', '[OnFrame_Enabled]', ...enabled, '');
  return result.join('\n');
}

export function androidSystem(sys) {
  const files = new Map();
  for (const resource of resources) {
    files.set(resource, fs.readFileSync(path.join(sys, resource)));
  }
  const settings = path.join(sys, 'GameSettings');
  for (const file of fs.readdirSync(settings, { withFileTypes: true })) {
    if (!file.isFile() || !/^[\w-]+\.ini$/.test(file.name)) continue;
    const text = gameSettings(file.name, fs.readFileSync(path.join(settings, file.name), 'utf8'));
    if (text) files.set('GameSettings/' + file.name, Buffer.from(text));
  }
  return files;
}

if (path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const [sys, output] = process.argv.slice(2);
  if (!sys || !output || path.resolve(sys) === path.resolve(output)) {
    throw new Error('Usage: node android-system.mjs <Data/Sys> <new Sys directory>');
  }
  const files = androidSystem(sys);
  if (fs.existsSync(output)) {
    for (const name of fs.readdirSync(output, { recursive: true })) {
      const info = fs.lstatSync(path.join(output, name));
      if (info.isDirectory()) continue;
      if (!info.isFile() || !files.has(name.replaceAll(path.sep, '/'))) {
        throw new Error('Unrecognised file in generated Dolphin system directory: ' + name);
      }
    }
  }
  for (const [name, bytes] of files) {
    const target = path.join(output, name);
    fs.mkdirSync(path.dirname(target), { recursive: true });
    fs.writeFileSync(target, bytes);
  }
}
