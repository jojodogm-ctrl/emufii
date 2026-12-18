import { tau, smooth, pulse, surface, clip, cut, fill, stroke, place, skin } from './rig.mjs';

const { sin, cos, atan2, hypot, PI } = Math;

export function vermilion(art) {
  const outline = `M228 42 Q258 -8 327 9 L511 0 L512 371 L477 368 L478 345 L454 349
    Q478 339 467 320 L460 316 Q448 326 427 336
    L441 337 Q444 342 440 354 L425 368 L373 395 L352 394 L352 338 L350 246 L407 236
    Q425 239 430 247 L434 237 L430 224 L404 219 L402 181
    Q420 188 445 193 Q438 167 426 161 Q420 155 410 151
    Q386 143 363 126 L346 116 L333 109 Q308 104 287 101
    L263 89 Q252 91 239 96 L236 92 Q253 83 269 83
    Q251 65 235 59 L240 56 Q276 75 295 57 Q311 50 326 58
    Q294 16 228 42Z`;
  const fish = cut(art, outline);
  const colors = fish.getContext('2d');
  const whiskers = colors.getImageData(352, 338, 90, 60);
  for (let i = 0; i < whiskers.data.length; i += 4) {
    const [r, g] = whiskers.data.subarray(i, i + 2);
    if (r < 122 || r < g * 1.26) whiskers.data[i + 3] = 0;
  }
  colors.putImageData(whiskers, 352, 338);
  const ink = surface(c => {
    c.drawImage(art, 0, 0);
    c.globalCompositeOperation = 'destination-out';
    clip(c, 'M0 0 H512 V338 H352 V420 H0Z M442 338 H512 V400 H442Z', () => fill(c, outline, '#000'));
    c.drawImage(fish, 0, 0);
    c.globalCompositeOperation = 'destination-over';
    clip(c, outline, () => {
      stroke(c, 'M251 72 C375 70 481 192 440 318 L425 348', '#29211b', 34);
      stroke(c, 'M256 58 Q390 59 451 199', '#574637', 3);
      stroke(c, 'M257 64 Q413 78 448 210', '#453529', 2);
      stroke(c, 'M427 342 Q469 262 429 189', '#161313', 6);
    });
  });
  const swim = skin(fish, [224, 0, 288, 424], 4);
  function pose(c, t, turn) {
    c.drawImage(ink, 0, 0);
    const beat = pulse(0, .13, .70, 1, t);
    const glide = turn ? .064 * pulse(.16, .45, .54, 1, t) : .229 * pulse(.02, .44, .49, 1, t);
    const curl = turn ? pulse(.08, .35, .43, .84, t) : 0;
    const fan = turn ? pulse(.18, .46, .52, .94, t) : pulse(.13, .51, .55, .97, t);
    swim(c, (x, y) => {
      const a = atan2(y - 256, x - 256);
      const r = hypot(x - 256, y - 256);
      const tail = smooth(-.54, -1.32, a);
      const head = smooth(-.32, .42, a);
      const caudal = smooth(-.46, -.93, a);
      const phase = tau * ((turn ? 2.45 : 1.8) * t + .52 * a);
      const flex = beat * sin(phase);
      const reach = smooth(215, 287, r);
      const angle = a + glide * (1 - .63 * tail) - .047 * tail * flex;
      const bank = (.48 * curl + .20 * flex) * caudal;
      const z = (r - 197) * sin(bank) + 10 * beat * cos(phase);
      const radius = 197 + (r - 197) * cos(bank)
        + flex * (4 + 11 * tail) - head * 17 * curl - (turn ? 8 : 13) * fan * caudal
        - reach * 15 * beat - 6 * beat;
      let px = 256 + radius * cos(angle);
      let py = 256 + radius * sin(angle);
      const fin = smooth(454, 412, x) * smooth(176, 195, y) * smooth(252, 218, y);
      const gill = smooth(462, 493, x) * smooth(283, 303, y);
      const beatFin = beat * sin(phase * 1.45);
      px -= fin * (7 * beatFin + 8 * curl) + gill * 5 * fan;
      py += fin * 12 * beatFin + gill * 9 * beatFin;
      return [px, py, z, 1 + .045 * sin(bank)];
    });
  }
  return [
    { count: 80, draw: (c, t) => pose(c, t, false) },
    { count: 62, draw: (c, t) => pose(c, t, true) },
  ];
}

export function kickflip(art) {
  const deck = `M367 115 C365 101 374 96 385 103 Q412 116 449 147
    C463 160 454 179 437 172 L433 173 L426 169 L425 166 L387 139
    L382 135 Q369 128 367 115Z`;
  const front = `M361 57 L398 47 L395 66 L383 74 L385 84 L373 86
    L373 97 L363 96 Q343 90 335 91 Q334 82 341 82 L352 79 L352 70Z`;
  const back = `M400 64 Q422 50 440 60 L452 81 L465 89 L465 96
    Q476 102 466 110 L460 115 L471 128 L448 139 L444 122
    Q430 118 423 108 L414 87Z`;
  const board = cut(art, deck);
  const left = skin(cut(art, front), [332, 36, 76, 64], 2);
  const right = skin(cut(art, back), [400, 40, 76, 104], 2);
  const trucksOnArt = surface(c => {
    c.drawImage(board, 0, 0);
    c.globalCompositeOperation = 'source-atop';
    clip(c, 'M394 105 L403 111 L387 137 L377 133Z M442 143 L452 149 L434 175 L424 167Z', () => {
      c.drawImage(art, 405, 132, 11, 12, 376, 103, 80, 77);
    });
  });
  const sky = surface(c => {
    c.drawImage(art, 0, 0);
    c.globalCompositeOperation = 'source-atop';
    const paper = '#c2bab7';
    fill(c, front + back + deck, paper);
    stroke(c, front + back + deck, paper, 3.6);
    clip(c, 'M332 55 L364 50 L396 44 L377 77 L355 83 L355 107 L326 93Z', () => {
      c.drawImage(art, 337, 65, 12, 12, 331, 50, 67, 60);
    });
    clip(c, 'M390 48 L438 46 L423 77 L410 74 L400 65Z', () => {
      c.drawImage(art, 410, 43, 16, 11, 390, 40, 50, 40);
    });
  });
  const grip = surface(c => {
    c.translate(411, 137);
    c.rotate(.632);
    c.beginPath();
    c.roundRect(-52, -13, 104, 26, 13);
    c.fillStyle = '#242224';
    c.fill();
    c.strokeStyle = '#eee3d7';
    c.lineWidth = 1.6;
    c.stroke();
    c.clip();
    for (let i = 0; i < 10; i++) {
      for (let j = 0; j < 3; j++) if ((i + j) % 2) {
        c.fillStyle = '#ff6822';
        c.fillRect(-21 + i * 4 - j * 2, j * 4 - 6, 4, 4);
      }
    }
    for (const x of [-35, -29, 29, 35]) for (const y of [-6, 6]) {
      c.fillStyle = '#ede2ce';
      c.fillRect(x - 1, y - 1, 2, 2);
    }
  });

  function trick(c, t, spin) {
    const pop = pulse(0, .13, .15, .29, t);
    const jump = Math.max(0, 1 - ((t - .455) / .315) ** 2);
    const catchBoard = pulse(.62, .775, .78, 1, t);
    const turn = smooth(.18, .72, t);
    const flick = pulse(.12, .26, .3, .46, t);
    const lift = 15 * jump - 5 * pop - 8 * catchBoard;
    c.drawImage(sky, 0, 0);
    left(c, (x, y) => {
      const knee = smooth(50, 86, y);
      const toe = smooth(370, 335, x);
      return [x - knee * (11 * flick + 4 * jump - 5 * pop), y - knee * (lift + 4 * flick - toe * 14 * flick)];
    });
    right(c, (x, y) => {
      const knee = smooth(57, 116, y);
      const toe = smooth(448, 469, x);
      return [x + knee * (9 * jump + 5 * pop - 6 * catchBoard),
        y - knee * (lift + (spin ? 8 : 3) * jump + 7 * toe * flick)];
    });

    const roll = spin ? .92 * sin(PI * turn) : tau * turn;
    const yaw = spin ? -tau * turn : -.25 * sin(tau * turn);
    const pitch = .32 * sin(tau * turn) + .17 * pop - .08 * catchBoard;
    const axis = .632 + yaw + pitch;
    const across = cos(roll);
    const near = sin(roll);
    c.save();
    c.translate(411 + jump * (spin ? 16 : 8), 137 - lift * (spin ? .42 : .61) + flick * 7);
    c.rotate(axis);
    c.scale(1 - (spin ? .22 : .04) * jump, 1);
    const extension = smooth(0, .28, Math.abs(near));
    const trucks = () => {
      c.save();
      c.globalAlpha = extension;
      for (const x of [-31, 31]) {
        c.fillStyle = '#76716b';
        c.fillRect(x - 2, -9 * near, 4, 9 * near);
        c.fillRect(x - 1.5, -10 * across - 8 * near, 3, 20 * across);
        for (const y of [-10, 10]) {
          c.beginPath();
          c.ellipse(x, y * across - 8 * near, 4.4, 4, 0, 0, tau);
          c.fillStyle = '#fff3d4';
          c.fill();
          c.strokeStyle = '#65564c';
          c.lineWidth = 1;
          c.stroke();
        }
      }
      c.restore();
    };
    if (across <= 0) trucks();
    c.fillStyle = '#ac521c';
    c.fillRect(-49, -1.6, 98, 3.2);
    if (Math.abs(across) > .015) {
      c.save();
      c.scale(1, across);
      c.rotate(-.632);
      c.drawImage(across > 0 ? board : grip, -411, -137);
      if (across > 0) {
        c.globalAlpha = extension;
        c.drawImage(trucksOnArt, -411, -137);
      }
      c.restore();
    }
    if (across > 0) trucks();
    c.restore();
  }
  return [
    { count: 48, draw: (c, t) => trick(c, t, false) },
    { count: 56, draw: (c, t) => trick(c, t, true) },
  ];
}

export function observer(art) {
  const opening = 'M54 117 Q80 78 135 85 Q120 105 102 123 Q78 125 54 117Z';
  const lashes = 'M53 119 Q84 74 136 88 L145 54 L54 73Z';
  const sclera = surface(c => {
    c.drawImage(art, 0, 0);
    clip(c, opening, () => {
      const white = c.createRadialGradient(87, 118, 7, 86, 116, 37);
      white.addColorStop(0, '#fff8e9');
      white.addColorStop(.63, '#b8ac9b');
      white.addColorStop(1, '#1c1917');
      fill(c, opening, white);
    });
  });
  const iris = cut(art, 'M90 104 A12 12 0 1 1 114 104 A12 12 0 1 1 90 104Z');
  const eyelid = skin(cut(art, lashes), [50, 52, 98, 70], 2);
  const twist = skin(cut(art, 'M358 446 A68 68 0 1 0 494 446 A68 68 0 1 0 358 446Z'), [356, 376, 140, 136], 2);
  const border = 'M54 119 Q83 131 103 124 L149 77 L148 52 L56 69Z';
  function gaze(c, x, y, angle, lid, size) {
    clip(c, border, () => {
      c.drawImage(sclera, 0, 0);
      clip(c, opening, () => {
        c.fillStyle = '#0c0a09';
        c.beginPath();
        c.arc(102 + x, 103 + y, 21.3 * size, 0, tau);
        c.fill();
        place(c, iris, 102, 104, angle, x, y, size);
      });
      if (lid > 0) eyelid(c, (u, v) => {
        const span = Math.max(0, Math.min(64, u - 53));
        const travel = 3 + span * (1.35 - .011 * span);
        const fold = smooth(57, 109 - .75 * travel, v);
        return [u, v + lid * fold * travel, -fold * lid, 1 + .08 * fold * lid];
      });
    });
  }
  return [
    { count: 72, draw(c, t) {
      c.drawImage(art, 0, 0);
      const left = pulse(.03, .12, .43, .49, t);
      const right = pulse(.44, .54, .74, .83, t);
      const blink = pulse(.38, .44, .475, .55, t) + pulse(.74, .78, .8, .89, t);
      const active = pulse(0, .05, .91, 1, t);
      c.globalAlpha = active;
      gaze(c, -17 * left + 6 * right, 2 * left - 6 * right, -.5 * left, blink, 1);
    } },
    { count: 84, draw(c, t) {
      c.drawImage(art, 0, 0);
      const pull = pulse(0, .44, .52, 1, t);
      const wind = pulse(.09, .54, .56, .96, t);
      const look = pulse(.06, .16, .69, .8, t);
      clip(c, 'M366 446 A60 60 0 1 0 486 446 A60 60 0 1 0 366 446Z', () => {
        c.clearRect(364, 385, 124, 122);
        twist(c, (x, y) => {
          const r = hypot(x - 426, y - 446);
          const depth = smooth(57, 0, r);
          const a = atan2(y - 446, x - 426) + 2.45 * depth * wind;
          const radius = r * (1 - .24 * depth * pull);
          return [426 + radius * cos(a), 446 + radius * sin(a), -depth * wind, 1 - .26 * wind * depth];
        });
      });
      c.globalAlpha = pulse(0, .08, .92, 1, t);
      gaze(c, -7 * look, 4 * look, tau * smooth(0, 1, t), .19 * pull, 1 + .28 * pull);
    } },
  ];
}
