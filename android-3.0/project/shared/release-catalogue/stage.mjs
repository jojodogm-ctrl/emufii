import { createHash } from 'node:crypto';
import { lstatSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { gunzipSync } from 'node:zlib';

const root = dirname(fileURLToPath(import.meta.url));
const edition = 'android-3';
const services = ['art', 'compat', 'meta', 'titles'];
const scanHosts = new Set(['thumbnails.libretro.com', 'archive.org', 'web.archive.org', 'photos.imageevent.com', 'psxdatacenter.com']);
const scanSlots = new Set(['front', 'back', 'spine', 'full', 'media']);
const sha256 = input => createHash('sha256').update(input).digest('hex');

function regular(file) {
  if (!lstatSync(file).isFile()) throw new Error('Expected catalogue file ' + file);
  return readFileSync(file);
}

function entries(root, kind, expected) {
  const dir = join(root, kind);
  if (!lstatSync(dir).isDirectory()) throw new Error('Expected catalogue directory ' + dir);
  const names = readdirSync(dir).sort();
  if (names.length !== expected || names.some(name => !/^[a-z0-9]+\.json\.gz$/.test(name))) {
    throw new Error('Review ' + kind + ' catalogue inputs');
  }
  return names.map(name => kind + '/' + name);
}

function caseScan(asset) {
  const url = new URL(asset.url);
  if (url.protocol !== 'https:' || url.username || url.password || url.search || url.hash) return false;
  return scanHosts.has(url.host) || url.href.startsWith('https://raw.githubusercontent.com/xlenore/ps2-covers/');
}

function member(dir, name, proof) {
  const packed = regular(join(dir, name));
  if (sha256(packed) !== proof?.packed) throw new Error('Unreviewed archive ' + name);
  const plain = gunzipSync(packed, { maxOutputLength: 64 * 1024 * 1024 });
  if (plain.length !== proof.bytes || sha256(plain) !== proof.sha256) {
    throw new Error('Unexpected contents of ' + name);
  }
  const text = plain.toString('utf8');
  if (/(?:gametdb|steamgriddb|launchbox-app)\.com|:lb:|(?:^|[^a-z])wikipedia\.org/i.test(text)) {
    throw new Error('Review provider in ' + name);
  }
  const data = JSON.parse(text);
  const titles = name === 'titles.json.gz';
  const rows = titles ? Object.keys(data.titles) : data.games;
  if (data.catalogue !== edition || !Array.isArray(rows) || rows.length !== proof.rows) {
    throw new Error('Unexpected catalogue format in ' + name);
  }
  if (name.startsWith('catalogue/')) {
    const prefix = name.slice('catalogue/'.length, -'.json.gz'.length) + ':';
    for (const game of rows) {
      if (Object.keys(game).some(key => key !== 'keys' && key !== 'candidates') ||
          !game.keys.length || !game.keys.every(key => key.startsWith(prefix)) ||
          !Object.entries(game.candidates).every(([slot, assets]) => scanSlots.has(slot) && assets.every(caseScan))) {
        throw new Error('Unexpected case scan in ' + name);
      }
    }
  } else if ((name === 'art.json.gz' && rows.length) ||
      /https?:\/\/|"(?:screenshots|candidates|manuals|url)"\s*:/i.test(JSON.stringify(data))) {
    throw new Error('Unapproved media in ' + name);
  }
  return { packed, plain };
}

export function approvedCatalogue(dir = root) {
  if (!lstatSync(dir).isDirectory()) throw new Error('Unexpected catalogue root');
  const index = JSON.parse(regular(join(dir, 'index.json')));
  const names = [...entries(dir, 'catalogue', 37), ...entries(dir, 'releases', 11),
    ...services.map(service => service + '.json.gz')];
  if (index.catalogue !== edition || Object.keys(index.files).length !== names.length) {
    throw new Error('Unexpected release catalogue');
  }
  const result = new Map();
  for (const name of names) {
    const { packed, plain } = member(dir, name, index.files[name]);
    if (name.includes('/')) result.set(name, packed);
    else result.set(name.slice(0, -3), plain);
  }
  return result;
}

export function approvedManuals() {
  return JSON.stringify({ version: 1, catalogue: edition, sources: [], manuals: [] }) + '\n';
}

export function stage(target, dir = root) {
  const data = approvedCatalogue(dir);
  mkdirSync(target);
  for (const folder of ['catalogue', 'releases']) mkdirSync(join(target, folder));
  for (const [name, contents] of data) writeFileSync(join(target, name), contents, { flag: 'wx' });
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const [target, ...extra] = process.argv.slice(2);
  if (!target || extra.length) throw new Error('Pass a new directory for the Android catalogue');
  stage(resolve(target));
}
