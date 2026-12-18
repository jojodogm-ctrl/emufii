const profiles = {
  nes: { name: 'Nintendo Entertainment System', model: 'nes-carton', shape: 'carton', caseWidthM: .128, width: 2.05, height: 2.85, depth: .4, print: 128 / 178, media: 'nes', accent: '#ba3235' },
  snes: { name: 'Super Nintendo', model: 'snes-carton', shape: 'carton', caseWidthM: .178, width: 2.85, height: 2.05, depth: .512, print: 178 / 128, media: 'snes', accent: '#c33d42' },
  n64: { name: 'Nintendo 64', model: 'n64-carton', shape: 'carton', caseWidthM: .178, width: 2.85, height: 2.05, depth: .512, print: 178 / 128, media: 'n64', accent: '#238958' },
  gb: { name: 'Game Boy', model: 'gb-carton', shape: 'carton', returnTray: true, caseWidthM: .125, width: 2, height: 2, depth: .4, print: 1, media: 'gb', accent: '#716789' },
  gba: { name: 'Game Boy Advance', model: 'gba-carton', shape: 'carton', returnTray: true, caseWidthM: .125, width: 1.84, height: 1.84, depth: .368, print: 1, media: 'gba', accent: '#57529e' },
  ps2: { name: 'PlayStation 2', model: 'ps2-pal', shape: 'dvd', width: 2.05, height: 2.885, depth: .213, print: .135 / .19, media: 'disc', accent: '#17365f' },
  ps1: { name: 'PlayStation', model: 'jewel', shape: 'cd', width: 2.24, height: 1.972, depth: .164, media: 'disc', accent: '#41444e' },
  ds: { name: 'Nintendo DS', model: 'ds-eu', shape: 'ds', width: 2.18, height: 1.970, depth: .323, print: 768 / 680, media: 'ds', accent: '#717982' },
  '3ds': { name: 'Nintendo 3DS', model: '3ds-oem', shape: 'ds', width: 2.18, height: 1.970, depth: .194, print: 768 / 680, media: '3ds', accent: '#cf2546' },
  switch: { name: 'Nintendo Switch', model: 'switch-retail', caseWidthM: .1046, shape: 'dvd', width: 1.7, height: 2.75, depth: .141, print: 1166 / 1888, color: 0xeff2f5, media: 'switch', accent: '#e43649' },
  wii: { name: 'Wii', model: 'wii-retail', shape: 'dvd', width: 2.05, height: 2.91, depth: 0.22, print: 486 / 680, color: 0xf1f4f6, media: 'disc', accent: '#7e929a' },
  wiiu: { name: 'Wii U', model: 'wiiu-retail', shape: 'dvd', width: 2.05, height: 2.91, depth: 0.22, print: 486 / 680, color: 0x009bcd, media: 'disc', accent: '#009bcd' },
  gamecube: { name: 'Nintendo GameCube', model: 'gc-retail', discDiameterM: .08, shape: 'dvd', width: 2.05, height: 2.91, depth: 0.22, print: 486 / 680, color: 0x22212c, media: 'mini-disc', accent: '#665baa' },
  psp: { name: 'PSP', model: 'psp-retail', caseWidthM: .104, print: 100 / 173, shape: 'dvd', width: 1.60, height: 2.723, depth: .215, color: 0xe4e9ee, media: 'umd', accent: '#414b56' },
};

const aliases = {
  three_ds: '3ds', n3ds: '3ds', nintendo_ds: 'ds', nds: 'ds',
  gc: 'gamecube', ngc: 'gamecube', psx: 'ps1',
  wii_u: 'wiiu', nintendo_wii_u: 'wiiu', nintendo_wiiu: 'wiiu',
  game_boy: 'gb', gameboy: 'gb', nintendo_game_boy: 'gb', nintendo_gameboy: 'gb',
  game_boy_advance: 'gba', gameboy_advance: 'gba', gameboyadvance: 'gba', nintendo_game_boy_advance: 'gba',
};

export function profileFor(value) {
  const name = String(value || '').trim().toLowerCase().replace(/[\s-]+/g, '_');
  return profiles[aliases[name] || name]
    || { name: 'Emufii', media: null, accent: '#0cabc4' };
}

export const isRoundDisc = profile => profile.media === 'disc' || profile.media === 'mini-disc';

export const DURATION = 3100;
export const MEDIA_INSERTED_AT = 2860;
export const clamp = (value, low = 0, high = 1) => Math.max(low, Math.min(high, value));
export const smooth = (value) => { const t = clamp(value); return t * t * (3 - 2 * t); };
export const phase = (time, start, end) => smooth((time - start) / (end - start));

export function frameAt(time) {
  const t = clamp(Number.isFinite(time) ? time : 0, 0, DURATION);
  return {
    entrance: phase(t, 0, 330), open: phase(t, 450, 1230),
    lift: phase(t, 1240, 1820), retreat: phase(t, 1810, 2430),
    insert: phase(t, 2060, MEDIA_INSERTED_AT), click: phase(t, 2810, 2940),
    inserted: t >= MEDIA_INSERTED_AT,
    blackout: phase(t, MEDIA_INSERTED_AT, DURATION),
    phase: t < 1900 ? 'opening' : t < MEDIA_INSERTED_AT ? 'inserting' : 'launching',
  };
}

// One screen of its own, a cartridge: carried over the slot as the case steps back, lowered into its mouth, rested,
// pushed home with the stacked screens' click, and left standing in the console before the screen goes dark.
export const SINGLE_CARTRIDGE = { carry: [2000, 2900], hover: [2900, 3300], drop: [3300, 3940], hold: [3940, 4500], push: [4500, 5250], rest: 650, end: 6700 };

export function cartridgeFrameAt(time) {
  const s = SINGLE_CARTRIDGE;
  const t = clamp(Number.isFinite(time) ? time : 0, 0, s.end);
  const f = frameAt(Math.min(t, 2000));
  const inserted = s.push[1];
  return {
    ...f, t,
    retreat: phase(t, 2000, 2600), carry: phase(t, ...s.carry),
    sway: Math.sin(Math.PI * clamp((t - s.hover[0]) / (s.hover[1] - s.hover[0]))) ** 2,
    drop: smoother((t - s.drop[0]) / (s.drop[1] - s.drop[0])), push: phase(t, ...s.push),
    insert: 0, inserted: t >= inserted,
    blackout: phase(t, inserted + s.rest, s.end),
    phase: t < 1900 ? 'opening' : t < inserted ? 'inserting' : 'launching',
  };
}

export function singleCues(optical, cartridge = false) {
  const lift = { at: 1240, name: 'lift' };
  if (optical) return [lift, { at: 1820, name: 'boot' }];
  if (cartridge) return [lift, { at: SINGLE_CARTRIDGE.drop[1], name: 'card-touch' }, { at: SINGLE_CARTRIDGE.push[1], name: 'card-seat' }];
  return [lift, { at: MEDIA_INSERTED_AT, name: 'card-seat' }];
}

// Two screens stacked, the case on the lower one: the media rises off its top edge, comes up from the bottom of the
// upper one, drops and sticks in the slot there, then goes in. A disc spins first, to its console's boot sound.
const STACKED = {
  card: { rise: [1820, 2620], hover: [2620, 3000], drop: [3000, 3360], hold: [3360, 3900], push: [3900, 4260], end: 5160 },
  disc: { rise: [1820, 2620], hover: [2620, 5000], drop: [5000, 5360], hold: [5360, 5800], push: [5800, 6400], end: 7300 },
  // A SNES, N64 or NES cartridge is held up longer, let down into the slot's mouth, rests there, and is pushed home
  // until it clicks at the end of `push`. It stays standing in the console, seen, before the screen goes dark.
  cartridge: { rise: [1980, 2980], hover: [2980, 3620], drop: [3620, 4300], hold: [4300, 4860], push: [4860, 5610], rest: 650, end: 7260 },
};

const FLARE_MS = 620;

export const smoother = x => { const t = clamp(x); return t * t * t * (t * (t * 6 - 15) + 10); };

export function stackedTimeline(optical, cartridge = false) { return optical ? STACKED.disc : cartridge ? STACKED.cartridge : STACKED.card; }

export function stackedFrameAt(time, optical, cartridge = false) {
  const s = stackedTimeline(optical, cartridge);
  const t = clamp(Number.isFinite(time) ? time : 0, 0, s.end);
  const linear = (a, b) => clamp((t - a) / (b - a));
  const drop = linear(...s.drop), hold = linear(...s.hold);
  const inserted = s.push[1];
  // Each gesture on its own curve, overlapping, rather than one curve moving the case as a block: taken up,
  // turned toward the player a beat later, its lid swung past open and settling back, set down once it closed.
  const back = x => { const c = 1.9; return 1 + (c + 1) * (x - 1) ** 3 + c * (x - 1) ** 2; };
  const out = x => 1 - (1 - x) ** 3;
  const linearUp = (a, b) => clamp((t - a) / (b - a));
  return {
    t,
    entrance: 1,
    // Eased in first: a lid flung open from rest read as a snap.
    open: back(smooth(linearUp(380, 1250))) * (1 - phase(t, 2200, 2850)),
    turn: phase(t, 120, 980) * (1 - phase(t, 2350, 3050)),
    pick: out(linearUp(0, 460)) * (1 - phase(t, 2650, 3250)),
    lift: phase(t, 1240, 1820), rise: phase(t, ...s.rise),
    hover: linear(...s.hover), spinTime: Math.max(0, t - s.hover[0]),
    // Let go above the slot, it falls; stuck in, it rocks once; pushed, it slides home. A cartridge is lowered by
    // hand instead, and comes to rest in the slot's mouth without a jolt.
    drop: cartridge ? smoother(drop) : drop * drop,
    settle: !cartridge && hold > 0 && hold < 1 ? Math.sin(hold * Math.PI * 3) * (1 - hold) : 0,
    // Held up over the slot: 0 at both ends of the hover, so that nothing starts or stops with a jump.
    sway: Math.sin(Math.PI * linear(...s.hover)) ** 2,
    push: phase(t, ...s.push),
    // The slot's glow: lit as the media nears, full once it is stuck in, a flash as it goes home.
    bay: Math.max(.35 * phase(t, s.rise[0], s.rise[1]) + .35 * drop, hold > 0 ? 1 : 0) * (1 - phase(t, inserted, s.end))
      + .9 * Math.max(0, 1 - Math.abs(t - inserted) / 220),
    halo: phase(t, s.rise[0], s.rise[1]) * (1 - phase(t, ...s.push)),
    // Home, a light rises out of the slot over both screens, then everything goes slowly to black for the game.
    flare: Math.sin(Math.PI * clamp((t - inserted + 80) / FLARE_MS)) ** 2,
    inserted: t >= inserted,
    blackout: phase(t, inserted + (s.rest || 160), s.end),
    phase: t < s.rise[0] ? 'opening' : t < inserted ? 'inserting' : 'launching',
  };
}

// One sound at a time. A disc's boot sound plays from its spin on and runs past the launch (nine seconds for the
// PS2): nothing else may start under it. A card clicks in, then its console's sound follows once it is home.
export function stackedCues(optical, cartridge = false) {
  const s = stackedTimeline(optical, cartridge);
  return optical
    ? [{ at: 1240, name: 'lift' }, { at: s.hover[0], name: 'boot' }]
    : [{ at: 1240, name: 'lift' }, { at: s.drop[1], name: 'card-touch' }, { at: cartridge ? s.push[1] : s.push[0] + 100, name: 'card-seat' }];
}

/**
 * How far a cartridge has gone from the slot's mouth (0) to seated (1) at `time`, and how askew it still is. Pushed
 * from rest, it gives under the thumb, slows against the connector until it all but stops, then gives way at once
 * and seats with a click: a hair past, back to rest. No spring: a sprung card rocks, and on a cartridge that read as
 * a tremble. The click lands on `push`'s end, where its sound is cued; `feel` makes each push its own.
 */
export function cartridgeSeat(time, feel, push = STACKED.cartridge.push) {
  const [start, click] = push;
  const snap = 80 + feel.snap * 40, settle = 200 + feel.settle * 120;
  const give = .64 + feel.give * .14, past = .03 + feel.past * .03;
  const pressEnd = click - snap;
  let home;
  if (time <= start) home = 0;
  else if (time < pressEnd) {
    // Eased out of rest, most of the way early, then held back harder and harder: at rest at both ends.
    const u = smooth((time - start) / (pressEnd - start));
    home = give * (1 - (1 - u) ** (1.6 + feel.give));
  } else if (time < click) {
    const u = (time - pressEnd) / snap;
    home = give + (1 - give) * u * u;
  } else {
    // Stopped by the latch: it carries on a hair, slowing, and springs back once.
    const u = clamp((time - click) / settle);
    home = 1 + past * Math.sin(Math.PI * u) * (1 - u);
  }
  const lean = feel.lean * (1 - smooth(Math.min(home, 1) / give));
  return { home, lean };
}

export function cartridgeFeel(random = Math.random) {
  return {
    lean: (random() < .5 ? -1 : 1) * (.012 + random() * .02),
    give: random(), past: random(), snap: random(), settle: random(),
    drift: (random() - .5) * .08, bob: random() * Math.PI * 2,
  };
}

// One screen, opted into with `view: 'bay'`: the case opens where the carousel shows it, and its media is carried
// up over the library and then down into a slot along that screen's bottom edge, on the stacked screens' instants
// and with their cues. Closing and set back, the case darkens into the library under the page, done before the drop.
export const bayTimeline = stackedTimeline;
export const bayCues = stackedCues;

export function bayFrameAt(time, optical, cartridge = false) {
  const f = stackedFrameAt(time, optical, cartridge);
  return { ...f, shade: phase(f.t, 2400, 3000) };
}

export function safeTextureSource(value) {
  // Textures arrive from the native cache; the scene never fetches remote images. The Android launch page also gets
  // them by an address its own app serves from memory: written into the script, a game's scans held its main thread.
  return typeof value === 'string' && value.length <= 12_000_000
    && (/^data:image\/(png|jpeg|jpg|webp);base64,[a-zA-Z0-9+/=\r\n]+$/.test(value)
      || /^https:\/\/emufii-launch\.local\/launch-art\/[0-9a-f-]+$/.test(value)) ? value : null;
}

// `print` is a printed face's width over its height. A wrap scan's spine is what is left once two faces are taken
// out: GameTDB's DS wrap is two 768 px faces and an 80 px spine, thinner than the model's case, and its Switch wrap
// (2454 by 1888) is narrower than 1.3 to 1.
export function wrapRegions(width, height, spineFraction, print) {
  const ratio = width / height;
  if (ratio < 1.2 || ratio > 3.5) return null;
  const scanned = print ? 1 - 2 * height * print / width : NaN;
  const spine = scanned >= 0.02 && scanned <= 0.12 ? scanned : clamp(spineFraction, 0.025, 0.12);
  return { back: [0, (1 - spine) / 2], spine: [(1 - spine) / 2, spine], front: [(1 + spine) / 2, (1 - spine) / 2] };
}
