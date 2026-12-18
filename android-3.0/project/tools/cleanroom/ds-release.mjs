import { createHash, randomUUID } from 'node:crypto';
import { existsSync, lstatSync, mkdirSync, readFileSync, renameSync, rmSync, writeFileSync } from 'node:fs';
import { basename, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { validateRegistry } from '../../coordinator/ds-sessions.js';

const reviewed = 'a7c1b0468e0ead08510c164837f7f520bbec843dcf51c9e501f31f8faa4b1e6e';
const filename = 'ds-runtime-profiles.json';

export function releaseRegistry(bytes) {
    const source = bytes.toString('utf8').replaceAll('\r\n', '\n');
    if (createHash('sha256').update(source).digest('hex') !== reviewed)
        throw new Error('Review the DS registry before changing release admission');
    const registry = validateRegistry(JSON.parse(source));
    for (const profile of registry.profiles) {
        if (!profile.availableForLaunch) continue;
        if (profile.guestBoot !== 'cartridge' || !profile.betaOnly)
            throw new Error('Unexpected release profile ' + profile.profileId);
        profile.betaOnly = false;
    }
    return validateRegistry(registry);
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const [out, mode, ...extra] = process.argv.slice(2);
    if (!out || extra.length || (mode !== undefined && (mode !== '--gradle' || basename(resolve(out)) !== 'dsReleaseAssets')))
        throw new Error('Pass the output directory');
    const read = path => readFileSync(new URL(path + filename, import.meta.url));
    const input = read('../../coordinator/');
    if (!input.equals(read('../../app-android/app/src/main/assets/')))
        throw new Error('Android and coordinator DS registries differ');
    const registry = releaseRegistry(input);
    mkdirSync(out, { recursive: true });
    const path = join(out, filename);
    const contents = JSON.stringify(registry, null, 2) + '\n';
    if (!existsSync(path)) {
        writeFileSync(path, contents, { flag: 'wx' });
    } else if (!lstatSync(path).isFile()) {
        throw new Error('Expected a regular registry file');
    } else if (readFileSync(path, 'utf8') !== contents) {
        if (!mode) throw new Error('Refusing to overwrite an existing registry');
        const next = join(out, filename + '.' + randomUUID());
        writeFileSync(next, contents, { flag: 'wx' });
        try {
            renameSync(next, path);
        } finally {
            rmSync(next, { force: true });
        }
    }
}
