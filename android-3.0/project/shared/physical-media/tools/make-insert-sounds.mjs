/** The three insertion cues, synthesised so both clients ship the same bytes.
 * card_touch / card_seat: the two clicks of a spring-loaded card slot. disc_draw: a slot drive
 * taking a disc, two motor tones one after the other ("bziii", then "bzeee"), a soft clunk at the end.
 * Run: node shared/physical-media/tools/make-insert-sounds.mjs
 */
import { writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';

const RATE = 44100;
const root = new URL('../../../', import.meta.url);
const targets = [
  new URL('app-android/app/src/main/res/raw/', root),
  new URL('app-desktop/src/renderer/assets/sounds/', root),
];

function wav(samples) {
  const data = Buffer.alloc(samples.length * 2);
  let peak = 0;
  for (const s of samples) peak = Math.max(peak, Math.abs(s));
  const gain = peak > 0 ? .82 / peak : 1;
  samples.forEach((s, i) => data.writeInt16LE(Math.round(Math.max(-1, Math.min(1, s * gain)) * 32767), i * 2));
  const header = Buffer.alloc(44);
  header.write('RIFF', 0); header.writeUInt32LE(36 + data.length, 4); header.write('WAVE', 8);
  header.write('fmt ', 12); header.writeUInt32LE(16, 16); header.writeUInt16LE(1, 20); header.writeUInt16LE(1, 22);
  header.writeUInt32LE(RATE, 24); header.writeUInt32LE(RATE * 2, 28); header.writeUInt16LE(2, 32); header.writeUInt16LE(16, 34);
  header.write('data', 36); header.writeUInt32LE(data.length, 40);
  return Buffer.concat([header, data]);
}

const seconds = (n) => new Float64Array(Math.ceil(n * RATE));
let seed = 7;
const random = () => { seed = (seed * 1664525 + 1013904223) >>> 0; return seed / 4294967296 * 2 - 1; };

/** A damped sine from `at`: amplitude falls to 1/e after `decay` seconds. */
function ping(out, at, freq, decay, amp, drift = 0) {
  const start = Math.floor(at * RATE);
  for (let i = start; i < out.length; i++) {
    const t = (i - start) / RATE;
    if (t > decay * 7) break;
    out[i] += Math.sin(2 * Math.PI * (freq + drift * t) * t) * Math.exp(-t / decay) * amp * Math.min(1, t * 4000);
  }
}

/** Filtered noise from `at`: a one-pole low-pass sets its colour. */
function burst(out, at, length, amp, colour, attack = .0005) {
  const start = Math.floor(at * RATE), n = Math.floor(length * RATE);
  let last = 0;
  for (let i = 0; i < n && start + i < out.length; i++) {
    const t = i / RATE;
    last += (random() - last) * colour;
    const env = Math.min(1, t / attack) * Math.exp(-t / (length / 3));
    out[start + i] += last * env * amp;
  }
}

/** A small motor: a few harmonics of a base note, hummed at the mains-like rate, with its own air. */
function motor(out, at, length, from, to, harmonics, amp, hum, brightness) {
  const start = Math.floor(at * RATE), n = Math.floor(length * RATE);
  let phase = 0, air = 0;
  for (let i = 0; i < n && start + i < out.length; i++) {
    const t = i / RATE, u = i / n;
    const freq = from + (to - from) * (1 - Math.pow(1 - u, 2));
    phase += 2 * Math.PI * freq / RATE;
    let v = 0;
    for (let h = 1; h <= harmonics; h++) v += Math.sin(phase * h + h * .3) / Math.pow(h, brightness);
    const wobble = 1 - .35 * (.5 + .5 * Math.sin(2 * Math.PI * hum * t));
    air += (random() - air) * .22;
    const env = Math.min(1, t / .04, (length - t) / .07);
    out[start + i] += (v * .6 * wobble + air * .25) * env * amp;
  }
}

const cardTouch = seconds(.16);
burst(cardTouch, 0, .012, .9, .55);
ping(cardTouch, .001, 2400, .004, .7);
ping(cardTouch, .002, 310, .018, .55, -900);
burst(cardTouch, .02, .07, .12, .12, .01);

const cardSeat = seconds(.2);
burst(cardSeat, 0, .009, 1, .7);
ping(cardSeat, .001, 3300, .003, .6);
ping(cardSeat, .0015, 1250, .006, .5);
ping(cardSeat, .003, 215, .024, .75, -500);
ping(cardSeat, .006, 150, .05, .25);

const discDraw = seconds(1.34);
burst(discDraw, 0, .05, .25, .3, .01);
motor(discDraw, .02, .56, 168, 236, 6, .8, 48, 1.15);
motor(discDraw, .63, .58, 322, 346, 8, .75, 50, .95);
ping(discDraw, .64, 2450, .25, .05, 60);
burst(discDraw, 1.19, .035, .5, .25);
ping(discDraw, 1.2, 190, .03, .55, -400);
burst(discDraw, 1.22, .09, .1, .1, .01);

for (const [name, samples] of [['sfx_card_touch', cardTouch], ['sfx_card_seat', cardSeat], ['sfx_disc_draw', discDraw]]) {
  const bytes = wav(samples);
  for (const target of targets) await writeFile(fileURLToPath(new URL(`${name}.wav`, target)), bytes);
  console.log(`${name}.wav ${(samples.length / RATE).toFixed(2)} s, ${bytes.length} bytes`);
}
