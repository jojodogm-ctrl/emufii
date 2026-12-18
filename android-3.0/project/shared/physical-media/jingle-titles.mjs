import { mkdir, readFile, readdir, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { gunzipSync } from 'node:zlib';

function releaseKey(platform, id) {
  if (platform === 'psp') id = id.replaceAll('-', '');
  if (['nes', 'snes', 'n64'].includes(platform)) id = id.replace(/^(NES|SNES|N64)-/, '');
  return platform + ':' + id;
}

export function regionTitles(platform, compat, releases) {
  const byKey = new Map();
  const groups = [];
  function addGroup(titles) {
    const group = { keys: new Set(), titles: new Set(titles) };
    groups.push(group);
    return group;
  }
  function addKey(key, group) {
    if (!byKey.has(key)) byKey.set(key, group);
    else if (byKey.get(key) !== group) byKey.set(key, null);
    group.keys.add(key);
  }

  // Some GameCube families use a wii: key in the source. The release file identifies the console.
  const familyKey = row => platform + ':' + row.key.slice(row.key.indexOf(':') + 1);
  const families = new Set(releases.map(familyKey));
  const sharedDiscIds = platform === 'gc' || platform === 'wii';
  for (const game of compat) {
    const keys = game.keys.filter(key => key.startsWith(platform + ':'));
    if (!keys.length || !game.name || (sharedDiscIds && !keys.some(key => families.has(key)))) continue;
    const group = addGroup([game.name]);
    for (const key of keys) addKey(key, group);
  }
  for (const row of releases) {
    const keys = [familyKey(row), ...row.releases.map(r => releaseKey(platform, r.id))];
    const owners = new Set(keys.map(key => byKey.get(key)).filter(Boolean));
    if (owners.size > 1) continue;
    const [owner] = owners;
    const group = owner ?? addGroup([]);
    for (const key of keys) addKey(key, group);
    for (const release of row.releases) if (release.title) group.titles.add(release.title);
  }
  const lines = [];
  for (const group of groups) {
    const keys = [...group.keys].filter(key => byKey.get(key) === group);
    if (keys.length && group.titles.size) lines.push(JSON.stringify([keys, [...group.titles]]));
  }
  return lines.length ? lines.join('\n') + '\n' : '';
}

export async function buildJingleTitles(output, reviewed) {
  const releases = new URL('./releases/', import.meta.url);
  const compat = JSON.parse(reviewed ? reviewed.get('compat.json')
    : await readFile(new URL('../../coordinator/compat.json', import.meta.url), 'utf8')).games;
  await mkdir(output, { recursive: true });
  const files = reviewed ? [...reviewed.keys()].filter(file => file.startsWith('releases/')).map(file => path.basename(file))
    : (await readdir(releases)).filter(file => file.endsWith('.json.gz'));
  for (const file of files.sort()) {
    const platform = file.slice(0, -'.json.gz'.length);
    const packed = reviewed ? reviewed.get('releases/' + file) : await readFile(new URL(file, releases));
    const catalogue = JSON.parse(gunzipSync(packed).toString('utf8'));
    await writeFile(path.join(output, platform + '.jsonl'), regionTitles(platform, compat, catalogue.games));
  }
}
