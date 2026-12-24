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
  for (const b of document.querySelectorAll('[data-tab]')) b.toggleAttribute('aria-current', b.dataset.tab === name);
}

function item(icon, title, text, action) {
  const button = make('button', {type: 'button', onclick: action}, make('img', {className: 'tile', src: 'icons/' + icon + '.svg', alt: ''}),
    make('span', {}, make('b', {textContent: title}), make('small', {textContent: text})));
  return make('li', {}, button);
}

function edit(person) {
  $('person').reset();
  $('sheetTitle').textContent = person ? 'Edit person' : 'Add person';
  $('remove').hidden = !person;
  if (person) {
    $('person').elements.channel.value = person.channel;
    $('number').value = person.number;
    $('note').value = person.note;
  }
  $('sheet').showModal();
}

function step(id, done, text) {
  $(id).classList.toggle('done', done);
  $(id).querySelector('small').textContent = text;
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
  step('stepMe', done[2], done[2] ? 'Paired' : 'Not paired yet');
  document.querySelectorAll('.bar i').forEach((bar, i) => bar.classList.toggle('done', done[i]));
  const left = done.filter(d => !d).length;
  $('headline').textContent = left ? left + (left > 1 ? ' steps left' : ' step left') : 'Anditu is ready';
  $('voice').textContent = s.voice ? 'Voice notes are on.' : 'Voice notes are off. Set ANDITU_TRANSCRIBE on the server.';
  if (s.bot) $('open').dataset.bot = s.bot;
  $('owners').replaceChildren(...owners.map(([channel, number]) => item(channel, number, 'Tap to remove', () => {
    if (confirm('Remove ' + number + ' as owner?')) run(() => api('/owner/remove', {channel, number}));
  })));
  $('peopleList').replaceChildren(...s.people.map(p => item(p.channel, p.number, p.note, () => edit(p))));
  if (!s.people.length) $('peopleList').append(make('li', {className: 'empty', textContent: 'Nobody yet. Only you can text Anditu.'}));
  if (!first) return;
  $('style').value = s.style;
  $('about').value = s.about;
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
const person = () => ({channel: $('person').elements.channel.value, number: $('number').value, note: $('note').value});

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
onSubmit('person', async () => { await api('/person', person()); $('sheet').close(); }, 'Saved');
onSubmit('promptForm', () => api('/prompt', {style: $('style').value, about: $('about').value}), 'Prompt saved');
$('remove').onclick = () => run(async () => { await api('/person/remove', person()); $('sheet').close(); }, 'Removed');
$('add').onclick = () => edit();
$('close').onclick = () => $('sheet').close();
$('pair').onclick = () => run(async () => {
  const {code} = await api('/pair-code', {});
  $('pairCode').textContent = code;
  $('pairResult').hidden = false;
  const bot = $('open').dataset.bot;
  $('open').hidden = !bot;
  if (bot) $('open').href = 'https://t.me/' + encodeURIComponent(bot) + '?text=' + encodeURIComponent(code);
});
// clipboard only exists on localhost or HTTPS
$('copy').onclick = () => navigator.clipboard?.writeText($('pairCode').textContent).then(() => toast('Copied'), () => toast('Select the code and copy it'));
// a chip adds its line, so it never wipes what is already written
document.querySelectorAll('[data-style]').forEach(chip => chip.onclick = () => {
  const box = $('style'), line = chip.dataset.style;
  if (box.value.includes(line)) return toast('Already added');
  box.value = (box.value.trim() + '\n' + line).trim();
  toast('Added. Press Save prompt.');
});
document.querySelectorAll('[data-tab]').forEach(b => b.onclick = () => showTab(b.dataset.tab));
showTab('connect');
const prefersDark = matchMedia('(prefers-color-scheme: dark)');
const isDark = () => (document.documentElement.dataset.theme || (prefersDark.matches ? 'dark' : 'light')) === 'dark';
const labelTheme = () => {
  $('theme').lastElementChild.textContent = isDark() ? 'Light' : 'Dark';
  $('theme').firstElementChild.src = isDark() ? 'icons/sun.svg' : 'icons/moon.svg';
};
// storage can be blocked (private windows), then the choice just lasts until reload
try { const saved = localStorage.getItem('anditu-theme'); if (saved) document.documentElement.dataset.theme = saved; } catch {}
$('theme').onclick = () => {
  const theme = document.documentElement.dataset.theme = isDark() ? 'light' : 'dark';
  try { localStorage.setItem('anditu-theme', theme); } catch {}
  labelTheme();
};
prefersDark.onchange = labelTheme;
labelTheme();
setInterval(() => !$('app').hidden && document.visibilityState === 'visible' && load().catch(() => {}), 10000);
if (password) load(true).catch(() => {});
