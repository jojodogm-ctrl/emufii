import { createHash } from 'node:crypto';
import fs from 'node:fs/promises';
import path from 'node:path';
import { gunzipSync, gzipSync } from 'node:zlib';
import { sanitizeBundledCatalogue } from '../../coordinator/art-source-policy.mjs';

function javaHash(key) {
  let hash = 0;
  for (let i = 0; i < key.length; i++) hash = (Math.imul(31, hash) + key.charCodeAt(i)) | 0;
  return hash;
}

export function indexCatalogue({ games, ...metadata }) {
  const header = JSON.stringify(metadata);
  const prefix = header === '{}' ? '{"games":[' : header.slice(0, -1) + ',"games":[';
  const rows = [prefix];
  const index = Buffer.alloc(games.reduce((n, game) => n + game.keys.length, 0) * 12);
  let offset = Buffer.byteLength(prefix);
  let pos = 0;
  for (const game of games) {
    if (rows.length > 1) { rows.push(','); offset++; }
    const row = JSON.stringify(game);
    const length = Buffer.byteLength(row);
    for (const key of game.keys) {
      index.writeInt32BE(javaHash(key), pos);
      index.writeUInt32BE(offset, pos + 4);
      index.writeUInt32BE(length, pos + 8);
      pos += 12;
    }
    rows.push(row);
    offset += length;
  }
  rows.push(']}');
  return { json: Buffer.from(rows.join('')), index };
}

export async function buildCatalogues(source, output, { android = false, reviewed } = {}) {
  await fs.mkdir(output, { recursive: true });
  const revision = createHash('sha256');
  const names = reviewed ? [...reviewed.keys()].filter(name => name.startsWith('catalogue/')).map(name => path.basename(name)).sort()
    : (await fs.readdir(source)).filter(name => name.endsWith('.json.gz')).sort();
  for (const name of names) {
    const packed = reviewed ? reviewed.get('catalogue/' + name) : await fs.readFile(path.join(source, name));
    const original = gunzipSync(packed);
    const catalogue = sanitizeBundledCatalogue(JSON.parse(original));
    const { json, index } = android ? indexCatalogue(catalogue) : { json: Buffer.from(JSON.stringify(catalogue)) };
    await fs.writeFile(path.join(output, name), original.equals(json) ? packed : gzipSync(json));
    if (android) {
      const stem = name.slice(0, -'.json.gz'.length);
      revision.update(name).update('\0').update(createHash('sha256').update(json).digest());
      await fs.writeFile(path.join(output, stem + '.idx'), index);
    }
  }
  if (android) await fs.writeFile(path.join(output, 'revision.txt'), revision.digest('hex') + '\n');
}
