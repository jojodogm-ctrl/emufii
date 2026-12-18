import fs from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const source = fileURLToPath(new URL('./assets/audio/', import.meta.url));
export const startupSounds = ['gb', 'gba', 'ds', '3ds', 'switch', 'gamecube', 'wii', 'wiiu', 'ps1', 'ps2', 'psp'];

export async function buildStartupSounds(output) {
  await fs.mkdir(output, { recursive: true });
  for (const name of startupSounds) {
    const file = `boot-${name}.wav`;
    await fs.copyFile(path.join(source, file), path.join(output, file));
    await fs.rm(path.join(output, `boot-${name}.mp3`), { force: true });
  }
  await fs.copyFile(path.join(source, 'NOTICE.md'), path.join(output, 'NOTICE.md'));
}
