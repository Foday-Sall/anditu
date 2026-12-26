const $ = id => document.getElementById(id);
const make = (tag, props, ...children) => { const el = Object.assign(document.createElement(tag), props); el.append(...children); return el; };
let password = sessionStorage.getItem('anditu') || '', toastTimer, opened = false, changingBot = false, botName = '', misses = 0, drawn = '';
let session = sessionStorage.getItem('anditu-session') || '';

function toast(text) {
  // inside the sheet while it is open, or the backdrop would cover it
  ($('sheet').open ? $('sheet') : document.body).append($('toast'));
  $('toast').textContent = text;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => $('toast').textContent = '', 4000);
}

// a calm screen in place of the browser's own error words
function reconnect(why) {
  $('offlineWhy').textContent = why;
  $('offline').hidden = false;
  return new Error(why);
}

async function api(path, body, code, quiet) {
  let r;
  try {
    r = await fetch('/admin/api' + path, {
      method: body ? 'POST' : 'GET',
      headers: {'X-Admin-Password': password, 'X-Session': session, 'X-Code': code || '', 'Content-Type': 'application/json'},
      body: body && JSON.stringify(body)
    });
  } catch {
    // one missed check in the background, as when a phone wakes up, is no reason to cover the screen
    if (quiet && ++misses < 3) throw new Error('No answer yet.');
    throw reconnect('Anditu did not answer. If this keeps happening, send /link to your bot for your newest link.');
  }
  misses = 0;
  $('offline').hidden = true;
  if (r.headers.get('X-Session')) sessionStorage.setItem('anditu-session', session = r.headers.get('X-Session'));
  const data = await r.json().catch(() => ({}));
  if (r.ok) return data;
  const why = {401: 'Wrong password.', 403: 'The dashboard is not available from here.', 422: 'That code is not right, or it is too old.',
    428: 'Please sign in again.', 429: 'Too many tries. Wait 5 minutes.', 503: 'I could not send the code. Is your bot still connected?'};
  throw Object.assign(new Error(why[r.status] || data.error || 'Something went wrong.'), {needCode: r.status === 428, signedOut: r.status === 428 || r.status === 401});
}

function showTab(name) {
  try { sessionStorage.setItem('anditu-tab', name); } catch {}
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
  // no choice of their own: show the one made for everyone
  $('person').elements.mode.value = person?.mode || replyAs;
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
async function load(first, code, quiet) {
  const get = path => api(path, undefined, undefined, quiet);
  const s = await api('/state', undefined, code, quiet);
  const [logins, dreams, activity, profile] = await Promise.all([get('/logins'), get('/dreams'), get('/activity'), first && get('/profile')]);
  // everything is here, so it is drawn in one go. The check every 10 seconds draws only what changed
  const now = JSON.stringify([s, logins, dreams, activity, new Date().toDateString()]);
  if (quiet && now === drawn) return;
  drawn = now;
  $('login').hidden = true;
  $('app').hidden = false;
  document.documentElement.classList.remove('returning');
  const owners = ['whatsapp', 'telegram'].flatMap(c => s.owners[c].map(n => [c, n]));
  const done = [s.whatsapp, s.telegram, owners.length > 0];
  const admins = n => n ? n + (n > 1 ? ' admins' : ' admin') : 'no admin yet';
  step('stepWa', done[0], done[0] ? 'Linked, ' + admins(s.owners.whatsapp.length) : 'Not linked yet');
  step('stepTg', done[1] && !s.telegramProblem, s.telegramProblem ? 'Not working' : done[1] ? (s.bot ? '@' + s.bot : 'Bot saved') + ', ' + admins(s.owners.telegram.length) : 'No bot yet');
  $('waLink').hidden = done[0];
  $('waFoot').hidden = !done[0];
  $('waAdd').hidden = s.owners.whatsapp.length > 1;
  $('tgProblem').textContent = s.telegramProblem;
  $('tgProblem').hidden = !s.telegramProblem;
  $('tgLinkBot').hidden = done[1] && !changingBot && !s.telegramProblem;
  $('tgBot').hidden = !done[1];
  $('tgNone').hidden = s.owners.telegram.length > 0;
  $('tgAdd').hidden = s.owners.telegram.length > 1;
  botName = s.bot;
  step('stepKeys', s.keys.length > 0, s.keys.length ? s.keys.length + (s.keys.length > 1 ? ' keys saved' : ' key saved') : 'None saved');
  $('keys').replaceChildren(...s.keys.map(name => make('li', {}, make('button', {type: 'button', onclick: () => {
    if (confirm('Remove ' + name + '?')) run(() => api('/key/remove', {name}), 'Removed');
  }}, make('span', {}, make('b', {textContent: name}), make('small', {textContent: 'Hidden'})), make('em', {className: 'go', textContent: 'Remove'})))));
  showLogins(logins);
  if (first) showProfile(profile);
  showDreams(dreams, first);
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
  for (const [channel, list] of [['whatsapp', 'waOwners'], ['telegram', 'tgOwners']]) {
    $(list).replaceChildren(...s.owners[channel].map(number => item(channel, number, 'Full control', () => {
      const last = owners.length === 1 ? ' This is your only admin, so nobody could give orders.' : '';
      if (confirm('Remove ' + number + ' as admin?' + last)) run(() => api('/owner/remove', {channel, number}), 'Removed');
    }, '', 'Remove')));
  }
  $('peopleList').replaceChildren(...s.people.map(p => item('whatsapp', p.number, p.note, () => edit(p), p.gender)));
  if (!s.people.length) $('peopleList').append(make('li', {className: 'empty asleep', innerHTML: anditu() + '<p>Nobody yet. Only you can text Anditu.</p>'}));
  showActivity(activity, s.people);
  if (!first) return;
  if (left === 3 && $('home').hidden === false) showTab('connect');
  $('style').value = s.style;
  $('about').value = s.about;
  showStyles();
  // on arrival, open the first thing still to do
  if (!opened) ['stepWa', 'stepTg'].some((id, i) => (!done[i] || !s.owners[i ? 'telegram' : 'whatsapp'].length) && ($(id).open = opened = true));
}

async function run(action, message) {
  try {
    await action();
    await load();
    if (message) toast(message);
  } catch (e) { toast(e.message); }
}

const onSubmit = (id, action, message) => $(id).onsubmit = e => { e.preventDefault(); run(action, message); };
// matching everyone's choice is saved as no choice, so they keep following it
const person = () => ({mode: $('person').elements.mode.value === replyAs ? '' : $('person').elements.mode.value, gender: $('person').elements.gender.value, number: $('number').value, note: $('note').value});

function askForCode(on) {
  $('code').hidden = !on;
  $('code').required = on;
  if (on) $('code').focus();
}
// on an open page nothing is reloaded, so what you were typing stays
$('again').onclick = () => $('app').hidden ? location.reload() : load().catch(err => err.signedOut ? showLogin(err) : toast(err.message));
$('login').onsubmit = async e => {
  e.preventDefault();
  password = $('password').value;
  const button = $('login').querySelector('.main');
  button.disabled = true;
  try {
    await load(true, $('code').value.trim());
    sessionStorage.setItem('anditu', password);
    $('code').value = '';
    askForCode(false);
  } catch (err) {
    if (!err.needCode) return toast(err.message);
    // over the link: have the bot send the code, then wait for it here
    await api('/state', undefined, 'new').catch(sent => {
      if (!sent.needCode) return toast(sent.message);
      askForCode(true);
      toast('I sent a code to your bot.');
    });
  } finally { button.disabled = false; }
};
onSubmit('wa', async () => {
  const {code} = await api('/whatsapp/code', {phone: $('phone').value});
  $('waCode').replaceChildren(...[...code].map(c => make('b', {textContent: c, className: c === '-' ? 'dash' : ''})));
  [...$('waCode').children].forEach((box, i) => box.style.animationDelay = i * 45 + 'ms');
  $('waResult').hidden = false;
});
onSubmit('tg', async () => { await api('/telegram', {token: $('token').value}); $('token').value = ''; changingBot = false; $('tgChange').textContent = 'Change token'; }, 'Bot saved');
onSubmit('key', async () => {
  await api('/key', {name: $('keyName').value.trim().toUpperCase(), value: $('keyValue').value});
  $('keyName').value = $('keyValue').value = '';
}, 'Key saved');
onSubmit('admin', async () => {
  const number = $('adminNumber').value;
  if (!confirm('Give ' + number + ' full control of your server?')) throw new Error('Not added.');
  await api('/owner', {channel: 'whatsapp', number});
  $('adminNumber').value = '';
}, 'Admin added');
onSubmit('person', async () => { await api('/person', person()); $('sheet').close(); }, 'Saved');
onSubmit('promptForm', () => api('/prompt', {style: $('style').value, about: $('about').value}), 'Prompt saved');
$('remove').onclick = () => run(async () => { await api('/person/remove', person()); $('sheet').close(); }, 'Removed');
$('person').onchange = showGender;
$('add').onclick = () => edit();
$('invite').onclick = () => run(async () => {
  const {code} = await api('/invite-code', {});
  $('inviteCode').textContent = code;
  $('inviteResult').hidden = false;
});
$('inviteCopy').onclick = () => navigator.clipboard?.writeText($('inviteCode').textContent).then(() => toast('Copied'), () => toast('Select the code and copy it'));
$('close').onclick = () => $('sheet').close();
// a one-time code makes whoever sends it an admin. On Telegram it travels inside the link
for (const button of document.querySelectorAll('[data-pair]')) button.onclick = () => run(async () => {
  const {code} = await api('/pair-code', {});
  const tg = button.dataset.pair === 'tg', box = $(tg ? 'tgPair' : 'waPair');
  // a bot set in the .env file has no known name: then show the code itself
  const link = tg && botName;
  box.dataset.value = link ? 'https://t.me/' + encodeURIComponent(botName) + '?start=' + code.replace(' ', '_') : code;
  if (tg) {
    const open = box.querySelector('a');
    open.hidden = !link;
    if (link) open.href = box.dataset.value;
    box.querySelector('p').textContent = link ? 'Press Start there. For someone else, send them the link. It works once, for 10 minutes.'
      : 'Send this to your bot: ' + code;
    box.querySelector('[data-copy]').textContent = link ? 'Copy link' : 'Copy';
  } else box.querySelector('.code').textContent = code;
  box.hidden = false;
});
// forms stay folded away until asked for
for (const button of document.querySelectorAll('[data-show]')) button.onclick = () => {
  const box = $(button.dataset.show);
  box.hidden = !box.hidden;
  button.setAttribute('aria-expanded', !box.hidden);
  button.textContent = box.hidden ? 'Add admin' : 'Cancel';
};
// clipboard only exists on localhost or HTTPS
for (const button of document.querySelectorAll('[data-copy]')) button.onclick = () => navigator.clipboard?.writeText(button.closest('[data-value]').dataset.value)
  .then(() => toast('Copied'), () => toast('Press and hold to copy it'));
$('waOff').onclick = () => {
  if (confirm('Disconnect WhatsApp? Anditu stops answering there until you link a number again.')) run(() => api('/whatsapp/remove', {}), 'Disconnected');
};
$('tgOff').onclick = () => {
  if (confirm('Disconnect this Telegram bot? Your chats and memory stay.')) run(() => api('/telegram/remove', {}), 'Disconnected');
};
$('tgChange').onclick = () => {
  changingBot = !changingBot;
  $('tgLinkBot').hidden = !changingBot;
  $('tgChange').textContent = changingBot ? 'Cancel' : 'Change token';
  if (changingBot) $('token').focus();
};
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
let lastTab = '';
try { lastTab = sessionStorage.getItem('anditu-tab') || ''; } catch {}
showTab(['home', 'people', 'prompt', 'connect'].includes(lastTab) ? lastTab : 'home');
const prefersDark = matchMedia('(prefers-color-scheme: dark)');
const isDark = () => (document.documentElement.dataset.theme || (prefersDark.matches ? 'dark' : 'light')) === 'dark';
const labelTheme = () => {
  $('theme').lastElementChild.textContent = isDark() ? 'Light' : 'Dark';
  $('theme').firstElementChild.innerHTML = icon(isDark() ? 'sun' : 'moon');
};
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
// a sign-in over the link ends after a while: back to the first screen
function showLogin(err) {
  document.documentElement.classList.remove('returning');
  $('app').hidden = true;
  $('login').hidden = false;
  $('password').value = err.needCode ? password : '';
}
setInterval(() => !$('app').hidden && document.visibilityState === 'visible' && load(false, undefined, true).catch(err => err.signedOut && showLogin(err)), 10000);
if (password) load(true).catch(err => {
  if (!$('offline').hidden) return; // it says so itself, and Try again starts over
  if (err.signedOut) showLogin(err);
  else reconnect(err.message);
});
