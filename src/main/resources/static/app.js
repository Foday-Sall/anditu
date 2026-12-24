const $ = id => document.getElementById(id);
const make = (tag, props, ...children) => { const el = Object.assign(document.createElement(tag), props); el.append(...children); return el; };
let password = sessionStorage.getItem('anditu') || '', toastTimer, opened = false;

function toast(text) {
  // inside the sheet while it is open, or the backdrop would cover it
  ($('sheet').open ? $('sheet') : document.body).append($('toast'));
  $('toast').textContent = text;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => $('toast').textContent = '', 4000);
}

async function api(path, body) {
  const r = await fetch('/admin/api' + path, {
    method: body ? 'POST' : 'GET',
    headers: {'X-Admin-Password': password, 'Content-Type': 'application/json'},
    body: body && JSON.stringify(body)
  });
  const data = await r.json().catch(() => ({}));
  if (r.ok) return data;
  const why = {401: 'Wrong password.', 403: 'Open this through the SSH tunnel and set ANDITU_ADMIN_PASSWORD.', 429: 'Too many tries. Wait 5 minutes.'};
  throw new Error(why[r.status] || data.error || 'Something went wrong.');
}

function showTab(name) {
  for (const s of document.querySelectorAll('main > section')) s.hidden = s.id !== name;
  document.querySelectorAll('[data-tab]').forEach((b, i) => {
    b.toggleAttribute('aria-current', b.dataset.tab === name);
    if (b.dataset.tab === name) b.parentElement.style.setProperty('--tab', i);
  });
}

function item(channel, number, text, action, gender, label = 'Edit') {
  const picture = make('i', {className: 'tile', innerHTML: (gender ? portrait(gender, number) : tag(number)) + icon(channel)});
  return make('li', {}, make('button', {type: 'button', onclick: action}, picture,
    make('span', {}, make('b', {textContent: number}), make('small', {textContent: text})), make('em', {className: 'go', textContent: label})));
}

// a person with no note yet is new: someone who wrote but is not on the list
function edit(person) {
  const saved = Boolean(person?.note);
  $('person').reset();
  $('sheetTitle').textContent = saved ? 'Edit person' : 'Add person';
  $('remove').hidden = !saved;
  if (person) {
    $('person').elements.gender.value = person.gender;
    $('number').value = person.number;
    $('note').value = person.note;
  }
  showGender();
  $('sheet').showModal();
}

const GENDER_HINTS = {
  male: 'Anditu will talk to him as a man, like "Good morning, sir".',
  female: 'Anditu will talk to her as a woman, like "Good morning, madam".',
  '': 'Pick one so Anditu uses the right words.'
};
const showGender = () => $('genderHint').textContent = GENDER_HINTS[$('person').elements.gender.value];

function step(id, done, text) {
  $(id).classList.toggle('done', done);
  $(id).querySelector('small').textContent = text;
}

// the radio gives a small jolt when something new connects
function knock() {
  if (matchMedia('(prefers-reduced-motion: reduce)').matches) return;
  document.querySelector('#hero .mark').animate([
    {transform: 'none'}, {transform: 'translateY(-7px) rotate(-1.6deg)', offset: .3}, {transform: 'none', offset: .55},
    {transform: 'translateY(-2px) rotate(.8deg)', offset: .75}, {transform: 'none'}
  ], {duration: 420, easing: 'ease-out'});
}

// prompt boxes are only filled on sign-in, so a refresh never wipes what you are typing
async function load(first) {
  const s = await api('/state');
  $('login').hidden = true;
  $('app').hidden = false;
  const owners = ['whatsapp', 'telegram'].flatMap(c => s.owners[c].map(n => [c, n]));
  const done = [s.whatsapp, s.telegram, owners.length > 0];
  step('stepWa', done[0], done[0] ? 'Linked' : 'Not linked yet');
  step('stepTg', done[1], done[1] ? (s.bot ? '@' + s.bot : 'Bot saved') : 'No bot yet');
  step('stepMe', done[2], done[2] ? owners.length + (owners.length > 1 ? ' admins' : ' admin') : 'No admin yet');
  $('tgNext').hidden = !done[1] || !s.bot;
  const left = done.filter(d => !d).length;
  const mood = left === 3 ? 'asleep' : left ? 'awake' : 'happy';
  if (mood !== 'asleep' && !$('hero').classList.contains(mood)) knock();
  $('hero').classList.remove('asleep', 'awake', 'happy');
  $('hero').classList.add(mood);
  $('headline').textContent = left ? left + (left > 1 ? ' steps left' : ' step left') : 'Anditu is ready';
  $('subline').textContent = left === 3 ? 'Connect an app to switch it on.' : left ? 'Almost there.' : 'Text it from your phone any time.';
  $('nudge').hidden = !left;
  $('nudgeTitle').textContent = $('headline').textContent;
  $('nudge').children[1].textContent = 'Anditu needs this before it can work for you.';
  $('stepsCount').textContent = left || '';
  $('peopleCount').textContent = $('peopleBig').textContent = s.people.length;
  $('botName').textContent = s.bot ? '@' + s.bot : 'Your assistant';
  $('voice').textContent = s.voice ? 'Voice notes are on.' : 'Voice notes are off. Set ANDITU_TRANSCRIBE on the server.';
  $('voice').parentElement.classList.toggle('off', !s.voice);
  if (s.bot) $('open').dataset.bot = s.bot;
  $('owners').replaceChildren(...owners.map(([channel, number]) => item(channel, number, channel === 'telegram' ? 'Telegram' : 'WhatsApp', () => {
    if (confirm('Remove ' + number + ' as admin?')) run(() => api('/owner/remove', {channel, number}));
  }, '', 'Remove')));
  $('peopleList').replaceChildren(...s.people.map(p => item('whatsapp', p.number, p.note, () => edit(p), p.gender)));
  if (!s.people.length) $('peopleList').append(make('li', {className: 'empty asleep', innerHTML: anditu() + '<p>Nobody yet. Only you can text Anditu.</p>'}));
  showActivity(await api('/activity'), s.people);
  if (!first) return;
  if (left === 3) showTab('connect');
  $('style').value = s.style;
  $('about').value = s.about;
  showStyles();
  // on arrival, open the first thing still to do
  if (!opened) ['stepWa', 'stepTg', 'stepMe'].some((id, i) => !done[i] && ($(id).open = opened = true));
}

async function run(action, message) {
  try {
    await action();
    await load();
    if (message) toast(message);
  } catch (e) { toast(e.message); }
}

const onSubmit = (id, action, message) => $(id).onsubmit = e => { e.preventDefault(); run(action, message); };
const person = () => ({gender: $('person').elements.gender.value, number: $('number').value, note: $('note').value});

$('login').onsubmit = async e => {
  e.preventDefault();
  password = $('password').value;
  try {
    await load(true);
    sessionStorage.setItem('anditu', password);
  } catch (err) { toast(err.message); }
};
onSubmit('wa', async () => {
  const {code} = await api('/whatsapp/code', {phone: $('phone').value});
  $('waCode').replaceChildren(...[...code].map(c => make('b', {textContent: c, className: c === '-' ? 'dash' : ''})));
  [...$('waCode').children].forEach((box, i) => box.style.animationDelay = i * 45 + 'ms');
  $('waResult').hidden = false;
});
onSubmit('tg', async () => { await api('/telegram', {token: $('token').value}); $('token').value = ''; }, 'Bot saved');
onSubmit('admin', async () => {
  const number = $('adminNumber').value;
  if (!confirm('Give ' + number + ' full control of your server?')) throw new Error('Not added.');
  await api('/owner', {channel: 'whatsapp', number});
  $('adminNumber').value = '';
}, 'Admin added');
$('tgAdd').onclick = () => run(async () => {
  const {code} = await api('/pair-code', {});
  $('tgLink').href = 'https://t.me/' + encodeURIComponent($('open').dataset.bot) + '?start=' + code.replace(' ', '_');
  $('tgLink').hidden = false;
});
onSubmit('person', async () => { await api('/person', person()); $('sheet').close(); }, 'Saved');
onSubmit('promptForm', () => api('/prompt', {style: $('style').value, about: $('about').value}), 'Prompt saved');
$('remove').onclick = () => run(async () => { await api('/person/remove', person()); $('sheet').close(); }, 'Removed');
$('person').onchange = showGender;
$('add').onclick = () => edit();
$('close').onclick = () => $('sheet').close();
$('pair').onclick = () => run(async () => {
  const {code} = await api('/pair-code', {});
  $('pairCode').textContent = code;
  $('pairResult').hidden = false;
  const bot = $('open').dataset.bot;
  $('open').hidden = !bot;
  if (bot) $('open').href = 'https://t.me/' + encodeURIComponent(bot) + '?start=' + code.replace(' ', '_');
});
// clipboard only exists on localhost or HTTPS
$('copy').onclick = () => navigator.clipboard?.writeText($('pairCode').textContent).then(() => toast('Copied'), () => toast('Select the code and copy it'));
const chips = [...document.querySelectorAll('[data-style]')];
function showStyles() {
  for (const chip of chips) chip.ariaPressed = $('style').value.includes(chip.dataset.style);
}
function showExample(text) {
  $('example').replaceWith(make('p', {id: 'example', textContent: text}));
}
// a chip only adds or removes its own line, so what you wrote yourself stays
for (const chip of chips) chip.onclick = () => {
  const box = $('style'), line = chip.dataset.style;
  box.value = (box.value.includes(line) ? box.value.replace(line, '') : box.value + '\n' + line).replace(/\n{2,}/g, '\n').trim();
  showStyles();
  if (chip.ariaPressed === 'true') showExample(chip.dataset.example);
};
$('style').oninput = showStyles;
showExample('Hello! He is at work. Can I pass on a message?');
document.querySelectorAll('[data-tab]').forEach(b => b.onclick = () => showTab(b.dataset.tab));
document.querySelectorAll('[data-go]').forEach(b => b.onclick = () => showTab(b.dataset.go));
showTab('home');
const prefersDark = matchMedia('(prefers-color-scheme: dark)');
const isDark = () => (document.documentElement.dataset.theme || (prefersDark.matches ? 'dark' : 'light')) === 'dark';
const labelTheme = () => {
  $('theme').lastElementChild.textContent = isDark() ? 'Light' : 'Dark';
  $('theme').firstElementChild.innerHTML = icon(isDark() ? 'sun' : 'moon');
};
// storage can be blocked (private windows), then the choice just lasts until reload
try { const saved = localStorage.getItem('anditu-theme'); if (saved) document.documentElement.dataset.theme = saved; } catch {}
$('theme').onclick = () => {
  const theme = document.documentElement.dataset.theme = isDark() ? 'light' : 'dark';
  try { localStorage.setItem('anditu-theme', theme); } catch {}
  labelTheme();
};
// the radio on the login page switches on when you start
const loginRadio = document.querySelector('#login .mark').classList;
$('password').onfocus = () => loginRadio.replace('asleep', 'awake');
$('password').onblur = () => loginRadio.replace('awake', 'asleep');
prefersDark.onchange = labelTheme;
labelTheme();
setInterval(() => !$('app').hidden && document.visibilityState === 'visible' && load().catch(() => {}), 10000);
if (password) load(true).catch(() => {});
