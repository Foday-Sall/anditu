// Our own icon set: every part is a solid block with a darker edge under it. Colours come from the gradients in index.html.
const solid = (d, face, edge, name = '') => `<g class="${name}"><path d="${d}" fill="${edge}" transform="translate(0 3.500)"/><path d="${d}" fill="${face}"/></g>`;
const box = (x, y, w, h, r) => `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1 ${-r} ${r}h${2 * r - w}a${r} ${r} 0 0 1 ${-r} ${-r}v${2 * r - h}a${r} ${r} 0 0 1 ${r} ${-r}z`;
const disc = (x, y, r) => box(x - r, y - r, 2 * r, 2 * r, r);
const line = (d, colour, width, more = '') => `<path d="${d}" fill="none" stroke="${colour}" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round" ${more}/>`;
const shine = d => line(d, '#fff', 3, 'opacity=".55"');
const teal = (d, name) => solid(d, 'url(#teal)', '#0a5a51', name);
const deep = (d, name) => solid(d, 'url(#deep)', '#04302c', name);
const amber = (d, name) => solid(d, 'url(#amber)', '#b9621a', name);
const INK = '#04302c';
const DROP = 'M33 5c15 0 26 11 26 25S48 55 33 55H11c-3 0-4-3-2-5l4-5C8 41 6 36 6 30 6 16 18 5 33 5Z';

const ICONS = {
  connect: line('M3 46c5 0 6-6 9-10', 'url(#deep)', 5) + line('M61 16c-5 0-6 6-9 10', 'url(#amber)', 5)
    + `<g class="left">${line('M29 27h7M29 37h7', '#b9621a', 4)}${teal(box(9, 19, 21, 25, 8))}${shine('M14 27q1-3 5-3')}</g>`
    + `<g class="right">${amber(box(37, 19, 19, 25, 8))}${shine('M42 27q1-3 4-3')}</g>`,
  people: `<g class="right">${amber(disc(44, 21, 9))}${amber('M30 52c0-12 5-18 14-18s15 6 15 16q0 4-4 4H34q-4 0-4-2Z')}</g>`
    + `<g class="left">${teal(disc(23, 18, 12))}${teal('M4 52c0-13 7-19 19-19s19 6 19 19q0 4-4 4H8q-4 0-4-4Z')}${shine('M16 16q1-5 6-6')}</g>`,
  prompt: teal(box(6, 7, 52, 47, 14)) + line('M17 20h30M17 31h30M17 42h30', INK, 4, 'opacity=".55"')
    + amber(disc(38, 19, 5), 'knob k1') + amber(disc(24, 30, 5), 'knob k2') + amber(disc(41, 41, 5), 'knob k3'),
  whatsapp: deep(box(9, 4, 30, 53, 9)) + `<path d="${box(14, 11, 20, 37, 4)}" fill="#d9f3ee"/>`
    + `<g class="pop">${teal('M30 19h22a7 7 0 0 1 7 7v10a7 7 0 0 1-7 7H39l-9 7 1-7a7 7 0 0 1-8-7V26a7 7 0 0 1 7-7Z')}`
    + '<g fill="#fff"><circle cx="32" cy="31" r="2.800"/><circle cx="41" cy="31" r="2.800"/><circle cx="50" cy="31" r="2.800"/></g></g>',
  telegram: line('M32 17V9', INK, 4) + amber(disc(32, 8, 5), 'pop') + deep(box(2, 28, 12, 16, 5)) + deep(box(50, 28, 12, 16, 5))
    + teal(box(8, 16, 48, 39, 16)) + `<path d="${box(15, 24, 34, 22, 10)}" fill="${INK}"/>`
    + '<g class="eyes" fill="url(#amber)"><circle cx="25" cy="33" r="3.800"/><circle cx="39" cy="33" r="3.800"/></g>' + line('M28 40q4 3 8 0', '#ffc65c', 2.5),
  owner: `<g class="swing">${amber('M36 33l20 20v7h-9v-5h-6v-6h-6L29 42Z')}${amber(disc(23, 23, 17))}<circle cx="19" cy="19" r="6" fill="#7a3d0c"/>${shine('M11 23q0-9 8-11')}</g>`,
  mic: teal(box(21, 4, 22, 34, 11)) + shine('M27 17q0-6 5-7') + line('M12 29c0 12 8 19 20 19s20-7 20-19M32 48v9M22 58h20', 'url(#amber)', 5),
  quick: amber('M36 3 12 34c-2 2 0 5 2 5h13l-4 20c0 3 3 4 5 1l24-31c2-2 0-5-2-5H37l4-19c0-3-3-4-5-2Z'),
  friendly: amber(disc(32, 30, 26)) + `<circle cx="23" cy="25" r="3.500" fill="${INK}"/><circle cx="41" cy="25" r="3.500" fill="${INK}"/>` + line('M19 36q13 14 26 0', INK, 5),
  formal: teal('M6 17q0-5 5-3l17 9v14l-17 9q-5 2-5-3Z') + teal('M58 17q0-5-5-3l-17 9v14l17 9q5 2 5-3Z') + amber(box(25, 21, 14, 18, 6)),
  language: teal('M12 5h26a8 8 0 0 1 8 8v13a8 8 0 0 1-8 8H21l-10 8V34a8 8 0 0 1-7-8V13a8 8 0 0 1 8-8Z') + line('M15 19q5-7 9 0t9 0', '#fff', 4)
    + amber('M33 27h19a8 8 0 0 1 8 8v9a8 8 0 0 1-7 8v8l-9-8H33a8 8 0 0 1-8-8v-9a8 8 0 0 1 8-8Z') + line('M35 40h16', INK, 4),
  sun: line('M32 5v5M32 54v5M5 32h5M54 32h5M13 13l3 3M48 48l3 3M51 13l-3 3M16 48l-3 3', 'url(#amber)', 6) + amber(disc(32, 31, 13)),
  moon: teal('M37 6A26 26 0 1 0 58 40 21 21 0 0 1 37 6Z') + amber('M49 10l3 7 7 3-7 3-3 7-3-7-7-3 7-3Z', 'pop')
};

const svg = (name, body) => `<svg class="ico ${name}" viewBox="0 0 64 64" aria-hidden="true">${body}</svg>`;
const icon = name => svg(name, ICONS[name]);

// Anditu itself. The mood class on any parent (asleep, awake, happy) picks the eyes.
const anditu = () => svg('anditu', `<g class="body">${teal(DROP)}${shine('M15 24q3-10 14-11')}<path d="${box(14, 21, 38, 20, 10)}" fill="${INK}"/>`
  + '<g class="open"><g class="look" fill="url(#amber)"><rect x="21" y="26" width="7" height="10" rx="3.500"/><rect x="38" y="26" width="7" height="10" rx="3.500"/></g></g>'
  + line('M20 32q4.500 3 9 0M37 32q4.500 3 9 0', '#ffc65c', 3, 'class="shut"') + line('M20 33q4.500-7 9 0M37 33q4.500-7 9 0', '#ffc65c', 3.500, 'class="smile"') + '</g>');

// The same number always gives the same character, so people can be told apart at a glance.
const COATS = [['#2fc2ae', '#0a5a51'], ['#ffb84d', '#b9621a'], ['#ff8f73', '#a8432b'], ['#8fa3ff', '#4354b8'], ['#a5d160', '#54801c'], ['#e08bd0', '#8f3d80']];
const HATS = [
  (a, b) => solid('M14 21C14 9 22 5 32 5s18 4 18 16q-18-6-36 0Z', a, b),
  (a, b) => solid('M20 16V8q0-3 3-3h18q3 0 3 3v8Z', a, b) + solid(box(13, 14, 38, 7, 3), a, b),
  (a, b) => [18, 27, 37, 46].map((x, i) => solid(disc(x, i % 3 ? 10 : 15, 7), a, b)).join(''),
  (a, b) => solid('M32 3q9 5 5 14H27Q23 8 32 3Z', a, b)
];
const EYES = [
  '<circle cx="24" cy="34" r="3.500"/><circle cx="40" cy="34" r="3.500"/>',
  line('M20 35q4-6 8 0M36 35q4-6 8 0', INK, 3.5),
  line(disc(24, 34, 6) + disc(40, 34, 6) + 'M30 34h4', INK, 3) + '<circle cx="24" cy="34" r="2"/><circle cx="40" cy="34" r="2"/>'
];
function face(number) {
  let seed = 7;
  for (const c of number) seed = (seed * 31 + c.charCodeAt(0)) >>> 0;
  const coat = seed % COATS.length, hat = COATS[(coat + 1 + (seed >>> 5) % (COATS.length - 1)) % COATS.length];
  return svg('face', solid(box(9, 13, 46, 42, 19), ...COATS[coat]) + HATS[(seed >>> 9) % HATS.length](...hat)
    + `<g fill="${INK}">${EYES[(seed >>> 13) % EYES.length]}</g>` + line('M27 44q5 4 10 0', INK, 3.5));
}

document.querySelectorAll('[data-icon]').forEach(el => el.insertAdjacentHTML('afterbegin', el.dataset.icon === 'anditu' ? anditu() : icon(el.dataset.icon)));
