import { createCanvas, Path2D } from '@napi-rs/canvas';
import sharp from 'sharp';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { renderStudies } from './motion/render.mjs';

const root = fileURLToPath(new URL('.', import.meta.url));
const side = 384;
const canvas = createCanvas(side, side);
const ctx = canvas.getContext('2d');
const tau = 2 * Math.PI;
const { sin, cos, abs, PI } = Math;
const fade = t => Math.min(1, t * 7, (1 - t) * 6);
const ease = t => t * t * (3 - 2 * t);

function paint(color, alpha, draw) {
  ctx.save();
  ctx.globalAlpha *= Math.max(0, Math.min(1, alpha));
  ctx.fillStyle = ctx.strokeStyle = color;
  draw();
  ctx.restore();
}

function shape(outline, color, alpha = 1) {
  paint(color, alpha, () => ctx.fill(new Path2D(outline)));
}

function dot(x, y, radius, color, alpha = 1) {
  paint(color, alpha, () => {
    ctx.beginPath();
    ctx.arc(x, y, radius, 0, tau);
    ctx.fill();
  });
}

function halo(x, y, radius, color, alpha) {
  const gradient = ctx.createRadialGradient(x, y, 0, x, y, radius);
  gradient.addColorStop(0, color);
  gradient.addColorStop(1, color + '00');
  dot(x, y, radius, gradient, alpha);
}

function at(x, y, angle, scale, draw) {
  ctx.save();
  ctx.translate(x, y);
  ctx.rotate(angle);
  ctx.scale(scale, scale);
  draw();
  ctx.restore();
}

function shine(x, y, s, color = '#ffeda9') {
  halo(x, y, s * 1.8, color, .58);
  at(x, y, .12, s / 10, () =>
    shape('M0 -12 Q1 -1 9 0 Q1 1 0 12 Q-1 1 -9 0 Q-1 -1 0 -12', '#fffdeb'));
}

function line(points, width, color, alpha = 1) {
  paint(color, alpha, () => {
    ctx.beginPath();
    ctx.lineWidth = width;
    for (const [x, y] of points) ctx.lineTo(x, y);
    ctx.stroke();
  });
}

function ring(x, y, radius, width, color, alpha = 1, aspect = 1) {
  paint(color, alpha, () => {
    ctx.lineWidth = width;
    ctx.beginPath();
    ctx.ellipse(x, y, radius, radius * aspect, 0, 0, tau);
    ctx.stroke();
  });
}

function sequence(t, count, duration, draw) {
  for (let i = 0; i < count; i++) {
    const u = (t - i * (1 - duration) / Math.max(1, count - 1)) / duration;
    if (u > 0 && u < 1) paint('#fff', fade(u), () => draw(u, i));
  }
}

function twinkle(t, points, size, color) {
  sequence(t, points.length, .34, (u, i) => shine(...points[i], size * sin(PI * u), color));
}

function arcPoint(angle, radius = 108) {
  return [128 + radius * cos(angle), 128 + radius * sin(angle)];
}

function trace(t, point, color, width, length = .23) {
  for (let j = 14; j >= 0; j--) {
    const u = t - j * length / 15;
    if (u > 0) line([point(u), point(Math.max(0, u - length / 15))], width * (1 - j / 16), color, 1 - j / 15);
  }
}

function pixel(x, y, size, color) {
  ctx.fillStyle = color;
  ctx.fillRect(Math.round(x / 2) * 2, Math.round(y / 2) * 2, size, size);
}

function flock(t, track, color, size) {
  sequence(t, 3, .7, (u, i) => {
    const [x, y] = track(u);
    const lift = sin(tau * (u * 4 + i * .35));
    at(x, y + (i - 1) * 7, -.16, size * (1 - .16 * i), () => {
      for (const sign of [-1, 1]) {
        ctx.save();
        ctx.scale(sign, 1);
        shape('M0 1 Q3 -3 9 ' + (-5 * lift) + ' Q4 0 0 3Z', color);
        ctx.restore();
      }
    });
  });
}

const effects = {
  pilgrim: [
    t => {
      sequence(t, 26, .56, (u, i) => {
        const x = 25 + 193 * u, y = 200 + sin(u * PI) * (23 + 9 * sin(i * 35)) - 24 * u * u + i % 7;
        line([[x,y],[x + (i % 5 + 2),y - 2 * u]], .7 + i % 3 * .32, i % 2 ? '#f8bf5e' : '#fff3b2', .84);
      });
      halo(51, 187, 23, '#ffb330', .62 * sin(PI * t));
    },
    t => {
      sequence(t, 9, .35, (u, i) => {
        const [x, y] = [[121, 32],[141, 37],[159, 40],[177, 45],[194, 50],[211, 62],[223, 78],[225, 93],[220, 105]][i];
        halo(x, y, 12, '#ffc940', .9 * sin(PI * u));
        at(x, y, .78 + i * .12, sin(PI * u), () => {
          line([[-3, -3],[3, -3],[3, 3],[-3, 3],[-3, -3]], 1.1, '#fffbdc');
          dot(0, 0,1.3,'#ffd366');
        });
      });
    },
  ],
  'sunken-idol': [
    t => {
      sequence(t, 13, .52, (u, i) => {
        const x = 24 + 3.8 * cos(i * 5) - 6 * sin(u * PI);
        line([[x,64 + 141 * u],[x + .6, 72 + 141 * u]], .8 + (i % 3) * .55, '#bff6f8', .78);
        dot(25 + u * (9 + i * 2), 215 - abs(sin(tau * u)) * (i + 2) + u * 10, 1.6 - u, '#eaffff');
      });
      sequence(t, 4, .44, u => ring(44, 219, 23 * u,1.2,'#9bfbfa',1 - u,.22));
    },
    t => {
      const power = sin(PI * t) ** 2;
      halo(31, 22, 17,'#41fadb',power);
      dot(31, 22, 2.4,'#e1fff6',power);
      twinkle(t, [[31, 22],[52, 19],[124, 16],[214, 62],[239, 154],[205, 221],[123, 239]], 8, '#ffc065');
    },
  ],
  'south-wind': [
    t => {
      sequence(t, 12, .37, (u, i) => {
        const x = 181 - (i % 5) * 5 - 29 * u, y = 219 + (i % 4) * 2 - 20 * sin(u * PI);
        at(x, y, 4 * u, 1 - u * .49, () => shape('M-3 0 Q1 -6 3 -5 Q3 -1 0 2Z', i % 2 ? '#fefeea' : '#32daef'));
      });
      const wave = u => arcPoint(.87 + 1.65 * u, 106 + sin(u * 21) * 3);
      trace(t, wave, '#fbfff3', 2.8);
    },
    t => {
      const wind = u => arcPoint(3.55 + 1.82 * u, 108 + 5 * sin(u * 6));
      trace(t, wind, '#a8feff', 1.4);
      flock(t, wind, '#fffbea', .79);
      halo(209, 53, 24,'#ffec36',sin(PI * t) * .64);
    },
  ],
  'dropped-stitch': [
    t => {
      sequence(t, 11, .38, (u, i) => {
        const x = 168 - 10 * i, y = 229 + sin(i * .83) * 5;
        dot(x,y,1.9,'#fff2a1');
        if (i % 3 === 0) shine(x, y, 6 * sin(PI * u), '#ffdf86');
      });
      const u = Math.max(0, sin(t * PI * 4)) ** 4;
      at(162, 186 - 4 * u, -.24, u * .66, () =>
        shape('M0 6 C-13 -2 -5 -11 0 -5 C5 -11 13 -2 0 6','#ff8275'));
    },
    t => {
      sequence(t, 12, .31, (u, i) => {
        const [x, y] = arcPoint(2.74 + i * .171, 109);
        at(x, y, -1.96 + i * .171, 1, () => {
          line([[-5, -2],[0, 2],[5, -2]], 2, '#fff0ba', .9);
          line([[-5, 2],[0, 6],[5, 2]], 2, '#bbdbad');
        });
      });
      sequence(t, 5, .61, (u,i) => {
        const x = 186 + i * 10, y = 45 + 27 * u + 2 * cos(i * PI);
        line([[x,y],[x-3,y+5]], 1.6, '#90daee');
      });
    },
  ],
  'night-shift': [
    t => {
      sequence(t, 3, .31, (u, i) => {
        const r = 12 + 30 * u;
        at(196, 197, 2.64, 1, () => {
          const points = Array.from({length: 9}, (_, j) => [r * cos((j - 4) * .14), r * sin((j - 4) * .14)]);
          line(points, 4, '#080708');
          line(points, 2.3, i % 2 ? '#ff251a' : '#fff');
        });
        at(172 - 16 * u,201 + i * 5 + 9 * u,-.32, 1, () => shape('M0 -3 L-31 -5 L-19 -1 L-32 4 L0 2Z', '#fff'));
      });
    },
    t => {
      sequence(t, 3, .45, (u, i) => {
        const outline = i % 2 ? '#fff' : '#ff100b';
        const path = v => [46 + v * 170, 45 - 19 * v + (i - 1) * 5];
        trace(ease(u), path, outline, 3.2);
        at(216, 42, -.19 + u * .25,sin(u ** 3 * PI) * (1.3 - i * .15), () =>
          shape('M0 -17 L5 -6 L20 -7 L9 3 L13 18 L0 9 L-14 16 L-8 3 L-19 -8 L-5 -6Z', outline));
      });
    },
  ],
  'second-wind': [
    t => {
      sequence(t, 25, .6, (u, i) => {
        const angle = 3.64 + i * .08;
        const [x, y] = arcPoint(angle, 113 + 7 * sin(i * 31));
        const s = i % 5 ? 2 : 4;
        pixel(x - 9 * u + 3 * sin(i + u * tau), y + (16 + i % 14) * u, s, i % 2 ? '#aef6fe' : '#fffaff');
      });
    },
    t => {
      const location = u => arcPoint(1.76 - 1.23 * u, 112 + 5 * cos(10 * u));
      sequence(t, 22, .21, (u,i) => {
        const [x, y] = location(i / 21);
        pixel(x, y, 6 - 4 * u, i % 3 === 0 ? '#ff2876' : '#7eeaff');
        pixel(x - 3, y + 6, 2, '#fff');
      });
      sequence(t, 8, .27, (u,i) => {
        if (i < 6) return;
        const x = 214 + 16 * (i - 6), y = 174 - sin(u * PI) * 15;
        pixel(x, y - 4, 3, '#fff');
        pixel(x - 4,y,11,'#ffd3fb');
        pixel(x,y,3,'#fff');
        pixel(x,y+3, 3,'#fff');
      });
    },
  ],
  'roll-call': [
    t => {
      sequence(t, 6, .63, (u,i) => {
        const [x, y] = arcPoint(3.21 + 1.24 * u, 105 + i % 2 * 8 + 4 * sin(tau * u + i));
        at(x, y, 4 * u + i, .75 + sin(PI * u) * .32, () => {
          shape('M-4 -4H4V4H-4Z', ['#fe507d','#83d536','#fea923','#5aa9fe'][i % 4]);
          shape('M-4 -4 L-1 -7 H7 L4 -4Z','#fff2c2');
          shape('M4 4 L7 1 V-7 L4 -4Z','#aa5382');
          if (i % 2) dot(0, 0,1.3,'#fff');
        });
      });
      twinkle(t, [[38, 211],[83, 188],[52, 162],[32, 129]], 6, '#ffed91');
    },
    t => {
      const orbit = u => [213 + 34 * cos(tau * u) - 5 * sin(tau * u), 52 + 10 * cos(tau * u) + 18 * sin(tau * u)];
      trace(t, orbit, '#fff1be', 2, .38);
      const [x, y] = orbit(t);
      dot(x,y,5,'#ffb900');
      dot(x - 1,y - 2, 2.4,'#fff6ab');
      twinkle(t, [[219, 18],[191, 34],[145, 29],[122, 14],[92, 28]],7,'#ffeb99');
    },
  ],
  'sleeping-vale': [
    t => {
      sequence(t, 17, .62, (u,i) => {
        const x = 56 + 148 * u;
        const y = 228 - 12 * cos(u * tau) - (i % 4) * 4 + 8 * sin(i + u * tau);
        at(x, y, .63 * sin(i + 8 * u), .55 + i % 4 * .12, () =>
          shape('M-5 0 Q0 -3 5 -1 Q0 3 -5 0',i % 2 ? '#f5cb6b' : '#cdd375',.9));
      });
      flock(t, u => arcPoint(4.49 + 1.19 * u, 111), '#352f1c', .56);
    },
    t => {
      sequence(t, 4, .55, (u,i) => {
        const [x, y] = [[38, 172],[21, 137],[37, 70],[70, 32]][i];
        halo(x, y, 15, '#99ffe3', sin(PI * u) * .76);
        at(x, y, .73, .65 + .22 * u, () => {
          line([[-1, -1],[2, -1],[2, 2],[-3, 2],[-3, -4],[5, -4],[5, 5],[-6, 5],[-6, -7],[6, -7]],1.3,'#dafff4');
        });
      });
      twinkle(t, [[28, 161],[38, 70],[80, 40],[142, 25],[192, 46]],5,'#94ecff');
    },
  ],
  'lost-refrain': [
    t => {
      const wisp = u => [229 - 135 * u, 43 - 21 * sin(PI * u) + 7 * sin(u * tau * 2)];
      trace(t,wisp,'#8effff',1.5);
      const [x, y] = wisp(t);
      halo(x,y,15,'#57fbff',1);
      dot(x,y,3.8,'#fbffff');
      at(x,y,-.4, 1, () => {
        for (const sign of [-1, 1]) {
          ctx.save();
          ctx.scale(sign * (.58 + .36 * sin(tau * 12 * t)),1);
          shape('M0 0 Q3 -12 13 -12 Q13 -3 0 0','#e9ffff',.86);
          ctx.restore();
        }
      });
    },
    t => {
      sequence(t, 6, .42, (u,i) => {
        const [x, y] = arcPoint(1.42 - .23 * i - .35 * u,107 + 9 * sin(PI * u));
        const color = ['#eab3ff','#9281ff','#5cf7ff','#bced36','#ffe457','#ff9236'][i];
        halo(x,y,10,color,.62);
        at(x,y,-.28, .6 + .4 * sin(PI * u), () => {
          shape('M0 0V-10L7 -7V-4L2 -7V1Q0 6 -5 4Q-8 -1 0 0',color);
        });
      });
    },
  ],
  'leap-of-faith': [
    t => {
      sequence(t,3, .54,(u,i) => {
        const track = s => arcPoint(2.84 - 1.61 * s, 112 + 5 * i);
        trace(ease(u), track, ['#ef1316','#fffcf2','#e3200e'][i], 2.8 - .55 * i, .39);
      });
      twinkle(t, [[45, 75],[64, 39],[94, 32]],5,'#f3fdff');
    },
    t => {
      sequence(t, 5, .47, (u,i) => {
        const x = 90 + 100 * u;
        const y = 36 - 13 * sin(PI * u) + 3 * i;
        at(x,y,-.16 + .28 * u,1, () =>
          shape('M-9 -5 L0 0 L-9 5 L-5 0Z', i % 2 ? '#fff' : '#f40012'));
      });
      sequence(t, 4, .28, (u,i) => {
        const [x, y] = [[220, 90],[224, 121],[216, 158],[189, 188]][i];
        line([[x-4,y-8],[x+5,y+5]],2.5,'#a6eaff');
        halo(x, y, 10, '#7acbff', .75);
      });
    },
  ],
};

async function render(id, variant, effect) {
  const count = 64;
  const frames = [];
  const delay = [];
  for (let i = 0; i <= count; i++) {
    ctx.resetTransform();
    ctx.clearRect(0, 0, side, side);
    ctx.scale(side / 256, side / 256);
    ctx.lineJoin = ctx.lineCap = 'round';
    const t = i / count;
    if (i && i < count) paint('#fff', fade(t), () => effect(t));
    frames.push(Buffer.from(ctx.getImageData(0, 0, side, side).data));
    delay.push(i === count ? 3100 : 50);
  }
  const out = process.env.FRAME_OUTPUT || root;
  await sharp(Buffer.concat(frames), {
    raw: { width: side, height: side * frames.length, channels: 4, pageHeight: side },
  }).webp({ lossless: true, loop: 0, delay, effort: 5 }).toFile(join(out, id + '-' + variant + '.webp'));
}

await renderStudies();
for (const [id, pair] of Object.entries(effects)) {
  if (process.argv.length > 2 && !process.argv.slice(2).includes(id)) continue;
  await render(id, 'a', pair[0]);
  await render(id, 'b', pair[1]);
}
