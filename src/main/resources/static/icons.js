// Our own icon set: real objects in metal, glass, paper and leather. Materials are the gradients in index.html.
const rect = (x, y, w, h, r, fill, more = '') => `<rect x="${x}" y="${y}" width="${w}" height="${h}" rx="${r}" fill="${fill}" ${more}/>`;
const disc = (x, y, r, fill, more = '') => `<circle cx="${x}" cy="${y}" r="${r}" fill="${fill}" ${more}/>`;
const shape = (d, fill, more = '') => `<path d="${d}" fill="${fill}" ${more}/>`;
const line = (d, colour, width, more = '') => `<path d="${d}" fill="none" stroke="${colour}" stroke-width="${width}" stroke-linecap="round" stroke-linejoin="round" ${more}/>`;
const part = (name, body) => `<g class="${name}">${body}</g>`;
const shadow = (x, y, w) => `<ellipse cx="${x}" cy="${y}" rx="${w}" ry="1.800" fill="#000" opacity=".28" filter="url(#soft)"/>`;
const [TEAL, STEEL, BRASS, PAPER, LEATHER, BLACK] = ['teal', 'steel', 'brass', 'paper', 'leather', 'black'].map(m => `url(#${m})`);

const bulb = lit => (lit ? disc(32, 24, 27, 'url(#glow)') : '')
  + shape('M32 5a18 18 0 0 1 11 32c-3 3-4 5-4 8H25c0-3-1-5-4-8A18 18 0 0 1 32 5Z', lit ? 'url(#lit)' : 'url(#glass)', `stroke="${lit ? '#d99a2b' : '#7f9294'}" stroke-width=".8"`)
  + line('M27 44l-2-15 4 3 3-4 3 4 4-3-2 15', lit ? '#a85c00' : '#5d6b6d', 1.2) + line('M20 22q1-9 9-12', '#fff', 2.5, 'opacity=".8"')
  + rect(25, 45, 14, 4, 1.5, STEEL) + rect(25.5, 49.5, 13, 4, 1.5, STEEL) + rect(26.5, 54, 11, 3, 1.5, STEEL) + rect(29, 57, 6, 3, 1.5, '#20292b');

const ICONS = {
  whatsapp: shadow(32, 61.5, 15) + rect(16.500, 2, 31, 59, 6.500, STEEL) + rect(17.5, 3, 29, 57, 5.500, '#0b1113') + rect(19, 5, 26, 53, 4, 'url(#screen)')
    + rect(27, 7, 10, 2.5, 1.2, '#0b1113') + rect(21.5, 15, 15, 8, 2.5, '#fff') + line('M24 18h10M24 20.500h6', '#93a5a6', 1)
    + part('pop', rect(26, 26, 16.500, 8, 2.5, '#0f766e') + line('M28.500 29h11M28.500 31.500h7', '#c8f3ec', 1)) + rect(21.5, 37, 12, 6, 2.5, '#fff') + line('M24 40h7', '#93a5a6', 1)
    + rect(21.5, 50, 21, 5, 2.5, '#fff', 'opacity=".85"') + shape('M34 5h11v20L23 58h-4V40Z', '#fff', 'opacity=".13"'),
  telegram: shadow(32, 54.5, 26) + rect(4, 13, 56, 40, 2.5, PAPER) + shape('M5 52 26 32M59 52 38 32', 'none', 'stroke="#b8ac92" stroke-width="1"')
    + part('flap', shape('M4.500 15.500 32 38.500l27.500-23z', '#000', 'opacity=".16" filter="url(#soft)"') + shape('M5 14.500Q5 13 7 13h50q2 0 2 1.500L34 35q-2 1.500-4 0Z', 'url(#flap)', 'stroke="#c9bea6" stroke-width=".7"'))
    + part('pop', shape('M32 26c4-1 5 2 7 3s2 4 1 6-2 5-5 5-4 2-7 0-5-2-5-5 0-4 1-6 4-2 8-3Z', TEAL) + disc(32, 33.300, 4.600, 'none', 'stroke="#064c44" stroke-width="1.100"') + line('M27 30q2-2 4-2.400', '#fff', 1, 'opacity=".6"')),
  owner: `<g transform="rotate(-38 32 32)">${part('swing', shape('M32 2a12 12 0 1 1 0 24 12 12 0 0 1 0-24Zm0 6a6 6 0 1 0 0 12 6 6 0 0 0 0-12Z', BRASS, 'fill-rule="evenodd" stroke="#7a4d10" stroke-width=".7"')
    + shape('M34 44h8v5h-3v3h4v6h-9Z', BRASS, 'stroke="#7a4d10" stroke-width=".7"') + rect(29.300, 27, 5.500, 35, 1.8, BRASS, 'stroke="#7a4d10" stroke-width=".7"') + rect(27, 25, 10, 4, 1.5, BRASS, 'stroke="#7a4d10" stroke-width=".7"')
    + line('M24 11q2-5 7-6M31 31v28', '#fff', 1.2, 'opacity=".75"'))}</g>`,
  padlock: shadow(32, 60.5, 19) + part('pop', shape('M17 32V19a15 15 0 0 1 30 0v13h-6.500V19a8.500 8.500 0 0 0-17 0v13Z', STEEL, 'stroke="#5f6b6f" stroke-width=".7"') + line('M20 29V19a12 12 0 0 1 8-11', '#fff', 1.6, 'opacity=".75"'))
    + rect(11, 28, 42, 32, 6, '#7d5013') + rect(11, 27, 42, 31.500, 6, BRASS, 'stroke="#7a4d10" stroke-width=".7"') + rect(14.500, 30.500, 35, 24.500, 3.500, 'none', 'stroke="#7a4d10" stroke-width=".9" opacity=".55"')
    + disc(32, 40, 6.200, STEEL, 'stroke="#5f6b6f" stroke-width=".6"') + disc(32, 39, 2.600, '#10181a') + shape('M31 40h2l1.400 7h-4.800Z', '#10181a') + line('M15.500 31q8-2 20-1.500', '#fff', 1.6, 'opacity=".7"')
    + [[17, 33], [47, 33], [17, 52.500], [47, 52.500]].map(([x, y]) => disc(x, y, 1.300, '#7a4d10')).join(''),
  face: shadow(32, 60.5, 19) + part('pop', shape('M11 59c0-13 9-20 21-20s21 7 21 20Z', TEAL, 'stroke="#0b5249" stroke-width=".7"') + shape('M26 39l6 8 6-8Z', PAPER)
    + disc(32, 24, 14, '#b9784f', 'stroke="#6e4128" stroke-width=".7"') + shape('M18 23c0-10 6-16 14-16s14 6 14 16c-5-1-9-4-11-8-4 5-10 8-17 8Z', BLACK)
    + disc(27, 26, 1.700, '#231410') + disc(37, 26, 1.700, '#231410') + line('M27 32q5 4 10 0', '#4a2416', 1.800) + line('M22 17q5-6 12-6', '#fff', 1.6, 'opacity=".35"')),
  mic: shadow(32, 61, 15) + rect(30, 42, 4, 14, 1, STEEL) + rect(19, 55, 26, 5, 2.5, BLACK) + line('M17 24v4a15 15 0 0 0 30 0v-4', '#59666a', 3)
    + rect(21, 3, 22, 36, 11, STEEL) + rect(21, 3, 22, 22, 10, 'url(#mesh)') + rect(21, 23, 22, 4, 0, TEAL) + line('M25 10v22', '#fff', 1.5, 'opacity=".6"'),
  quick: shadow(32, 60.5, 17) + rect(28, 3, 8, 9, 2, BRASS) + `<g transform="rotate(42 32 36)">${rect(29.5, 8, 5, 6, 1.5, STEEL)}</g>` + disc(32, 36, 23, STEEL) + disc(32, 36, 19, '#4e5a5e') + disc(32, 36, 18, PAPER)
    + line('M32 20.500v4M32 47.500v4M16.500 36h4M43.500 36h4M21 25l2 2M43 25l-2 2M21 47l2-2M43 47l-2-2', '#20292b', 1.4) + shape('M32 36V21A15 15 0 0 1 45 28.500Z', '#1a9484', 'opacity=".3"') + line('M30 39.500 43.500 29', '#c0392b', 1.8) + disc(32, 36, 2.2, '#20292b') + line('M17 27q4-8 11-10', '#fff', 1.8, 'opacity=".8"'),
  // a glass of attaya, the tea you share with friends
  friendly: shadow(32, 60, 13) + shape('M18 10h28l-4 46a4 4 0 0 1-4 3.500H26a4 4 0 0 1-4-3.500Z', 'url(#glass)', 'stroke="#8ea3a5" stroke-width=".8"') + shape('M19.800 24h24.400l-2.800 30a3 3 0 0 1-3 2.500H25.600a3 3 0 0 1-3-2.500Z', 'url(#tea)')
    + shape('M19.300 19q3-3 6-1t7-1 7 1 5.300 1l-.600 7q-6 3-12 1t-12-1Z', '#f3e3c3') + `<g fill="#fff" opacity=".8">${disc(25, 21, 1.5, '#fff')}${disc(33, 20, 1.8, '#fff')}${disc(39, 22, 1.2, '#fff')}</g>`
    + '<ellipse cx="32" cy="10" rx="14" ry="2.500" fill="#fff" fill-opacity=".35" stroke="#8ea3a5" stroke-width=".8"/>' + line('M23 15l3 38', '#fff', 2, 'opacity=".6"'),
  formal: shape('M32 17 18 5 7 12l13 19 12-14Zm0 0L46 5l11 7-13 19-12-14Z', PAPER, 'stroke="#b8ac92" stroke-width=".8"') + shape('M28 24 21 52l11 10 11-10-7-28Z', TEAL)
    + shape('M27 28.500l11 6 1 4-13-7ZM24.500 38l16 8.500 1 4-18-9.500ZM22 48l13 7-2.500 6Z', BRASS, 'opacity=".85"') + shape('M26 15h12l-2.500 10h-7Z', TEAL, 'stroke="#064c44" stroke-width=".8"') + line('M29 17l1.500 6', '#fff', 1.3, 'opacity=".5"'),
  language: shadow(32, 61, 15) + shape('M21 57q11-7 22 0v3H21Z', LEATHER) + rect(30, 48, 4, 8, 1, BRASS) + line('M44 5a24 24 0 1 1-29 34', '#b98324', 2.6) + disc(31, 26, 18.5, 'url(#sea)')
    + shape('M25 11.500l8-1.500 7 4 2 6 6 2-5 7-2 7-5 5.500-4-1-1.500-8.500-3-4.500-7 .500-4-5 2-6Z', '#d8bd84') + shape('M14 19l4-3-1 6-3 3Z', '#d8bd84') + line('M13 26q18 7 36 0M31 7.500q-9 18 0 37', '#fff', .7, 'opacity=".35"') + line('M18 18q3-6 9-8', '#fff', 2, 'opacity=".6"'),
  sun: bulb(true),
  moon: bulb(false)
};

// The tabs: solid shapes in three shades of one colour, set in app.css. a is the deep shade, b the main one, c the pale one. The "go" part moves when its tab is picked.
const [A, B, C] = ['a', 'b', 'c'].map(shade => `var(--${shade})`);
const TABS = {
  home: rect(21.500, 4.500, 4, 8, 1.200, A) + rect(6, 13, 20, 14.500, 2, C) + shape('M14.100 3.900a3 3 0 0 1 3.800 0l11.300 9.300c1.300 1.100.600 3.300-1.200 3.300H4c-1.800 0-2.500-2.200-1.200-3.300Z', B)
    + part('go', shape('M12.500 28v-5.500a3.500 3.500 0 0 1 7 0V28Z', A)) + rect(3.500, 26.500, 25, 3, 1.500, B),
  people: disc(22.500, 10.500, 4.200, C) + shape('M22.500 16.500c4.800 0 8 3.200 8 8 0 .9-.7 1.500-1.500 1.500H17v-8c1.500-1 3.400-1.500 5.500-1.500Z', C)
    + part('go', shape('M12 17.500c-6 0-10 3.800-10 9.500 0 1.100.900 2 2 2h16c1.100 0 2-.9 2-2 0-5.700-4-9.500-10-9.500Z', A) + shape('M8.300 18.100c.4 2.400 1.900 3.900 3.700 3.900s3.300-1.500 3.700-3.900A13 13 0 0 0 12 17.500a13 13 0 0 0-3.700.6Z', C) + disc(12, 11.500, 6, B) + shape('M9.500 14h5v4.500a2.500 2.500 0 0 1-5 0Z', B)),
  prompt: rect(4, 3, 20, 26, 4, C) + shape('M8 3h12a4 4 0 0 1 4 4v1.500H4V7a4 4 0 0 1 4-4Z', B) + rect(8, 12.500, 10, 2.400, 1.200, B) + rect(8, 17.500, 6.500, 2.400, 1.200, B)
    + `<g transform="translate(20.500 21) rotate(42)">${part('go', shape('M-2.700 3h5.400L.900 8a1 1 0 0 1-1.800 0Z', B) + rect(-2.700, -9, 5.400, 12.500, .6, A) + rect(-2.700, -12.500, 5.400, 4.500, 1.800, B))}</g>`,
  connect: `<g transform="rotate(45 16 16)">${rect(14.500, -3, 3, 8, 1.500, C) + shape('M9 11.500V8.500a5.500 5.500 0 0 1 5.500-5.500h3A5.500 5.500 0 0 1 23 8.500v3a1 1 0 0 1-1 1H10a1 1 0 0 1-1-1Z', B)
    + part('go', rect(11.500, 13.700, 2.600, 6, 1.100, B) + rect(17.900, 13.700, 2.600, 6, 1.100, B) + rect(14.500, 26, 3, 9, 1.500, C) + shape('M9 19.500a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v3a5.500 5.500 0 0 1-5.500 5.500h-3A5.500 5.500 0 0 1 9 22.500Z', A))}</g>`
};
const tab = name => `<svg class="ico tab" viewBox="0 0 32 32" aria-hidden="true">${TABS[name]}</svg>`;

const svg = (name, body) => `<svg class="ico ${name}" viewBox="0 0 64 64" aria-hidden="true">${body}</svg>`;
const icon = name => svg(name, ICONS[name]);

// Anditu is a desk radio. The mood class on any parent switches it: asleep is off, awake is on, happy raises the antenna.
const anditu = () => svg('anditu', shadow(32, 60, 28) + part('antenna', rect(52, -2, 1.6, 24, .8, STEEL) + disc(52.800, -2, 1.7, STEEL)) + line('M15 23v-7q0-4 4-4h20q4 0 4 4v7', '#6d7a7e', 3) + line('M15.500 22v-6q0-3.500 3.500-3.500h20', '#fff', .8, 'opacity=".7"')
  + rect(9, 56, 7, 4, 1, '#151c1e') + rect(48, 56, 7, 4, 1, '#151c1e') + rect(3, 21, 58, 37, 6, '#07473f') + rect(3, 20, 58, 36, 6, TEAL) + line('M9 21.300h46', '#fff', 1.2, 'opacity=".65"')
  + disc(20, 38.500, 14.5, STEEL) + disc(20, 38.500, 13, '#141b1d') + disc(20, 38.500, 13, 'url(#mesh)') + line('M10 33q3-6 9-7', '#fff', 1, 'opacity=".4"')
  + rect(37, 24.5, 21, 12, 2, BRASS) + rect(38, 25.5, 19, 10, 1.3, '#1d2628') + part('on', rect(38, 25.5, 19, 10, 1.3, 'url(#lit)'))
  + line('M40.500 28v2.500M43.500 28v1.500M46.500 28v2.500M49.500 28v1.500M52.500 28v2.500M55 28v1.500', '#6b4a16', .7) + part('needle', rect(43, 26.5, 1, 8, .5, '#c0392b')) + shape('M38 25.500h12l-6 10h-6Z', '#fff', 'opacity=".18"')
  + [42.5, 53].map(x => disc(x, 46.5, 5, '#063a34') + disc(x, 46, 4.6, BRASS) + disc(x, 46, 3, STEEL) + line(`M${x} 43.500v2`, '#20292b', .9)).join(''));

// Each person gets a leather tag stamped with the last two digits; the same number always gets the same leather.
const LEATHERS = ['#7a4526', '#0f5f56', '#8c2f22', '#2b3f63', '#a8752a', '#3f4a2a'];
function tag(number) {
  let seed = 7;
  for (const c of number) seed = (seed * 31 + c.charCodeAt(0)) >>> 0;
  const outline = 'M20 4h24l11 12v39a5 5 0 0 1-5 5H14a5 5 0 0 1-5-5V16Z';
  return svg('tag', shape(outline, LEATHERS[seed % 101 % LEATHERS.length]) + shape(outline, 'url(#sheen)') + line('M21.500 7.500h21L51.500 17.500v37q0 2-2 2h-35q-2 0-2-2v-37Z', '#fff', .9, 'stroke-dasharray="2.500 2" opacity=".55"')
    + disc(32, 14, 4.5, BRASS) + disc(32, 14, 2.3, '#10181a') + `<text x="32" y="47" text-anchor="middle" font-size="23" font-style="normal" font-weight="700" fill="#fff" fill-opacity=".92" font-family="ui-monospace,monospace">${number.slice(-2).replace(/\D/g, '')}</text>`);
}

document.querySelectorAll('[data-icon]').forEach(el => el.insertAdjacentHTML('afterbegin', el.dataset.icon === 'anditu' ? anditu() : el.dataset.tab ? tab(el.dataset.icon) : icon(el.dataset.icon)));
