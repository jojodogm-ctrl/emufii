// Writes the WiiConnect24 files a console that never used the service holds under /shared2/wc24.
// Dolphin copies Sys/Wii into a new NAND at boot, and Mario Kart Wii stops on "Could not write to/read
// from Wii System Memory" when its library cannot open them. Nothing here comes from a console:
// each file is its header and an empty table, laid out as Dolphin's IOS/Network/KD headers describe.
//   node native/cores/dolphin/wii-system-files.mjs <Sys directory>
import fs from 'node:fs';
import path from 'node:path';

const [sys] = process.argv.slice(2);
if (!sys) {
  console.error('usage: node wii-system-files.mjs <Sys directory>');
  process.exit(1);
}

function friends(magic, capacity, size) {
  const file = Buffer.alloc(size);
  file.write(magic, 0, 'latin1');
  file.writeUInt32BE(2, 4);
  file.writeUInt32BE(capacity, 8);
  return file;
}

// Every free entry points to the next one; the first message takes id 1 at the first entry.
function mailbox(entries, volumeBytes) {
  const file = Buffer.alloc(128 * (entries + 1));
  file.write('WcTf', 0, 'latin1');
  file.writeUInt32BE(4, 4);
  file.writeUInt32BE(entries, 12);
  file.writeUInt32BE(file.length, 20);
  file.writeUInt32BE(1, 24);
  file.writeUInt32BE(128, 28);
  file.writeUInt32BE(volumeBytes, 36);
  file.fill('0', 88, 127);
  for (let entry = 1; entry < entries; entry++) file.writeUInt32BE(128 * (entry + 1), 128 * entry + 12);
  return file;
}

// Only the head of the volume, as the library just checks it is there: its header (512-byte
// clusters), then the allocation table's reserved entries, 12 bits wide on the 2 MB volume and 16 on
// the 7 MB one.
function volume(bytes, entryBits) {
  const file = Buffer.alloc(48);
  file.write('VFF ', 0, 'latin1');
  file.writeUInt16BE(0xfeff, 4);
  file.writeUInt16BE(0x0100, 6);
  file.writeUInt32BE(bytes, 8);
  file.writeUInt16BE(512 / 16, 12);
  Buffer.from(entryBits === 12 ? [0xf0, 0xff, 0xff, 0xff, 0x0f] : [0xf0, 0xff, 0xff, 0xff, 0xff, 0xff]).copy(file, 32);
  return file;
}

// 120 records of 16 bytes, then 120 tasks of 512: a free task keeps its index and type 0xff.
function downloads() {
  const file = Buffer.alloc(128 + 120 * 16 + 120 * 512);
  file.write('WcDl', 0, 'latin1');
  file.writeUInt32BE(1, 4);
  file.writeUInt16BE(32, 16);
  file.writeUInt16BE(8, 18);
  file.writeUInt16BE(120, 20);
  for (let task = 0; task < 120; task++) {
    const at = 128 + 120 * 16 + task * 512;
    file.writeUInt16BE(task, at);
    file[at + 2] = 0xff;
  }
  return file;
}

const files = {
  'nwc24fl.bin': friends('WcFl', 100, 32864),
  'nwc24fls.bin': friends('WcFs', 336, 12800),
  'nwc24dl.bin': downloads(),
  'mbox/wc24send.ctl': mailbox(127, 0x200000),
  'mbox/wc24send.mbx': volume(0x200000, 12),
  'mbox/wc24recv.ctl': mailbox(255, 0x700000),
  'mbox/wc24recv.mbx': volume(0x700000, 16),
};
const out = path.join(sys, 'Wii/shared2/wc24');
fs.rmSync(path.join(sys, 'Wii'), { recursive: true, force: true });
fs.mkdirSync(path.join(out, 'mbox'), { recursive: true });
for (const [name, bytes] of Object.entries(files)) fs.writeFileSync(path.join(out, name), bytes);
