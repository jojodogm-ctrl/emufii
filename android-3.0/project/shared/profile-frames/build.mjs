import { writeFileSync } from 'node:fs';

const angles = [0, 72, 144, 216, 288];
const repeat = id => angles.map(angle =>
  `    <use xlink:href="#${id}" transform="rotate(${angle})"/>`).join('\n');

const svg = `<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" viewBox="0 0 512 512" width="512" height="512" stroke-linecap="round" stroke-linejoin="round">
<defs>
  <linearGradient id="rim" x1=".8" y1="0" x2=".2" y2="1">
    <stop stop-color="#ffbac7"/>
    <stop offset=".54" stop-color="#ff8bab"/>
    <stop offset="1" stop-color="#dc416d"/>
  </linearGradient>
  <radialGradient id="blush" gradientUnits="userSpaceOnUse" r="52" cx="0" cy="0">
    <stop stop-color="#ff7599"/>
    <stop offset=".76" stop-color="#ffdcdf"/>
    <stop offset="1" stop-color="#fff0e9"/>
  </radialGradient>
  <path id="petal" d="M0 0C-12 -6 -24 -20 -23 -34Q-22 -48 -7 -50L0 -41L7 -50Q22 -48 23 -34C24 -20 12 -6 0 0Z"/>
  <g id="flower">
${repeat('petal')}
  </g>
  <g id="stamen">
    <path d="M0 -3V-17" stroke="#dc406a" stroke-width="3"/>
    <circle cy="-17" r="3.7" fill="#dc406a"/>
  </g>
  <g id="bloom">
    <use xlink:href="#flower" stroke="#df537a" stroke-width="4"/>
    <use xlink:href="#flower"/>
${repeat('stamen')}
    <circle r="8" fill="#dc406a"/>
    <circle r="5" fill="#ffd46a"/>
  </g>
</defs>
<circle cx="256" cy="256" r="195" fill="none" stroke="url(#rim)" stroke-width="9"/>
<g fill="#592838">
  <path d="M493 407Q454 425 413 436L400 444Q352 458 307 458L272 455Q202 463 145 432L113 406Q53 343 51 272L42 234Q40 197 61 147Q29 188 33 237L41 278Q38 348 101 415L139 445Q200 482 272 474L307 478Q359 478 413 459L434 445Q469 433 493 407Z"/>
  <path d="M48 294Q29 281 15 245Q19 279 50 312ZM222 464Q252 497 309 491Q272 489 248 466Z"/>
</g>
<path d="M470 418L436 435L408 448Q346 469 282 462L311 469Q372 472 416 450L435 441Z" fill="#b95d64"/>
<g fill="#df5175">
  <path d="M43 198Q8 189 15 139Q50 156 43 198ZM71 424Q32 422 19 467Q62 469 71 424ZM154 456Q166 424 215 435Q197 466 154 456ZM426 420Q441 370 485 356Q477 403 426 420Z"/>
  <path d="M430 451Q464 437 492 471Q453 484 430 451Z"/>
</g>
<path d="M43 198L15 139Q50 156 43 198ZM71 424L19 467Q62 469 71 424ZM154 456L215 435Q197 466 154 456ZM426 420L485 356Q477 403 426 420ZM430 451L492 471Q453 484 430 451Z" fill="#ff929f"/>
<use xlink:href="#bloom" transform="translate(43 218) rotate(-21) scale(.61)" fill="url(#blush)"/>
<use xlink:href="#bloom" transform="translate(47 323) rotate(25) scale(.62)" fill="#ffadc5"/>
<use xlink:href="#bloom" transform="translate(146 457) rotate(13) scale(.73)" fill="#ffa1b7"/>
<use xlink:href="#bloom" transform="translate(87 397) rotate(-13) scale(1.16)" fill="url(#blush)"/>
<use xlink:href="#bloom" transform="translate(412 445) rotate(11) scale(.85)" fill="url(#blush)"/>
<use xlink:href="#petal" transform="translate(60 158) rotate(37) scale(.55 .73)" fill="#ff98ad"/>
<use xlink:href="#petal" transform="translate(300 473) rotate(120) scale(.45 .60)" fill="#ff9abb"/>
<use xlink:href="#petal" transform="translate(384 71) rotate(51) scale(.68 1)" fill="#ff95ae"/>
<use xlink:href="#petal" transform="translate(446 139) rotate(122) scale(.48 .65)" fill="#ffc5ca"/>
<use xlink:href="#petal" transform="translate(361 45) rotate(-9) scale(.32 .46)" fill="#ffb5ce"/>
</svg>\n`;

writeFileSync(new URL('./src/sakura.svg', import.meta.url), svg);
