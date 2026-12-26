// A drawn portrait for each person. The clothes take their colour from the number, so two people rarely look the same.
const CLOTHS = ['#0f766e', '#b4571f', '#2b4a80', '#8c2f4a', '#c08a1e', '#4d6b2c'];
const SKIN = 'url(#skin)', HAIR = '#140c08';
const SHOULDERS = 'M3 64c0-12 6-16 15-18.500L26.500 43h11L46 45.500C55 48 61 52 61 64Z';
const FACE = 'M21.300 19c0-9 5-12.500 10.700-12.500S42.700 10 42.700 19c0 7-1.200 11.500-4 15-2 2.500-4.300 4-6.700 4s-4.700-1.500-6.700-4c-2.800-3.500-4-8-4-15Z';

const eye = (x, lash) => shape(`M${x - 2.4} 22.400q2.300-2 4.800 0-2.400 1.500-4.800 0Z`, '#eadfd3') + disc(x, 22.2, 1.05, '#241208') + disc(x - .3, 21.9, .28, '#fff')
  + line(`M${x - 2.5} 22.300q2.400-2.200 5 0`, HAIR, lash) + line(`M${x - 2} 20.500q2-1.200 4 0`, '#3b2012', .4, 'opacity=".6"');
const features = (lash, brow, lips) => eye(27.3, lash) + eye(36.7, lash)
  + line('M24.300 18.700q2.800-1.700 5.400-.4M34.300 18.300q2.600-1.300 5.400.4', HAIR, brow, 'opacity=".85"')
  + line('M30.800 22.500q-.300 3-1.300 4.800', '#4b2a18', .7, 'opacity=".5"') + line('M32.300 20.500v5.500', '#d39a6e', 1.2, 'opacity=".5"')
  + line('M29.500 28q1 .9 1.600.3.900.6 1.800 0 .6.600 1.600-.3', '#371c0f', .7)
  + shape('M28 32.200q2.300-1.500 4-.8 1.700-.7 4 .8-2 .5-4 .4t-4-.4Z', lips[0]) + shape('M28 32.200q2 .5 4 .4t4-.4q-1.600 2.600-4 2.600t-4-2.600Z', lips[1]) + line('M30.800 34q1.200.4 2.400 0', '#fff', .4, 'opacity=".35"')
  + shape('M23.500 25q1-1.500 3.500-1 0 3-2 4.500-1.300-1.500-1.500-3.500Z', '#d9a074', 'opacity=".3" filter="url(#soft)"');
const cloth = (d, colour, more = '') => shape(d, colour, more) + shape(d, 'url(#sheen)');
const EARS = shape('M21.500 21c-2-1.500-3 .5-2.500 3s1.800 4 3.300 3.500ZM42.500 21c2-1.500 3 .5 2.500 3s-1.800 4-3.300 3.500Z', '#6a3e23');

const male = colour => cloth(SHOULDERS, colour) + shape('M26.500 32h11v10.500l1.500 2q-1.800 5.500-7 8.500-5.200-3-7-8.500l1.500-2Z', 'url(#neck)')
  + line('M25 44.500q1.800 5.500 7 8.500 5.200-3 7-8.500', '#ecc873', 1.5) + line('M32 53.500V64', '#ecc873', 2.4) + line('M32 55v9', colour, .9, 'stroke-dasharray=".1 2.200"')
  + line('M12 50q3 5 3 14M52 50q-3 5-3 14', '#000', .8, 'opacity=".25"') + EARS + shape(FACE, SKIN)
  + shape('M21.500 24c.3 5 1.500 8 3.800 10.500 2 2.500 4.300 4 6.700 4s4.700-1.500 6.700-4C41 32 42.200 29 42.500 24q-1 4.500-3.500 6-3-1.500-7-1.300T25 30q-2.500-1.500-3.500-6Z', HAIR, 'opacity=".34"')
  + features(.7, 1.35, ['#5a2b20', '#7a4031'])
  + shape('M20.800 21.500C19.500 10 23.500 4.500 32 4.500s12.500 5.500 11.200 17l-1.200-1.500q.2-5-1.800-7.500-4-1.700-8.200-1.700t-8.200 1.700Q21.800 15 22 20Z', HAIR) + line('M25.500 7.800q3-1.900 7-1.800', '#fff', .8, 'opacity=".16"');

const WRAP = 'M20.300 19.500C15 13 17.500 2.500 28 .8 40 -1.500 50 4 45.800 14.500q-.8 2.500-2.400 5Q41 13 32 12.500q-9 .5-11.700 7Z';
const female = colour => cloth(SHOULDERS, colour) + shape('M26.500 32h11v10q1 2 3.700 3.500-2.700 8.300-9.200 8.800-6.500-.5-9.200-8.800 2.700-1.500 3.700-3.500Z', 'url(#neck)')
  + line('M22.800 45.500q2.700 8.300 9.200 8.800 6.500-.5 9.200-8.800', '#ecc873', 1) + line('M13 49.500q4 5 4 14.500M51 49.500q-4 5-4 14.500', '#000', .8, 'opacity=".25"')
  + line('M25.500 43.500q6.500 6.500 13 0', '#f0cf80', 1.3, 'stroke-dasharray=".1 1.700"') + EARS + shape(FACE, SKIN) + features(1.15, .9, ['#7d2b30', '#a8464a'])
  + cloth(WRAP, colour) + line('M21.500 16Q27 6 43 4M23.500 14.500Q32 8 46 9.500M20 10Q25 4 34 1.800M32 12.300q7-1.500 13 1.500', '#000', .7, 'opacity=".28"') + line('M21 15q5-9 18-11.500M24 13.500q8-5 20.500-5', '#fff', .6, 'opacity=".3"')
  + cloth('M39 3.500c3-5 10-4.500 11-.5s-3 7-8 6.500Z', colour, 'stroke="#0003" stroke-width=".5"') + line('M41 6q4-3 7.500-3', '#000', .6, 'opacity=".3"')
  + [20.3, 43.7].map(x => disc(x, 30.5, 1.9, 'none', 'stroke="#d5a13c" stroke-width="1"') + disc(x, 28.2, .7, '#f7dc92')).join('');

function portrait(gender, number = '') {
  let seed = 7;
  for (const c of number) seed = (seed * 31 + c.charCodeAt(0)) >>> 0;
  const colour = number ? CLOTHS[seed % 101 % CLOTHS.length] : gender === 'male' ? CLOTHS[0] : CLOTHS[1];
  const picture = svg('portrait', gender === 'male' ? male(colour) : female(colour));
  return number ? picture.replace('0 0 64 64', '9 -3 46 46') : picture; // small in the list, so closer on the face
}

document.querySelectorAll('[data-person]').forEach(el => el.insertAdjacentHTML('afterbegin', portrait(el.dataset.person)));
