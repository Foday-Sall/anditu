// The card on top of People: your name, who replies, and which models.
let replyAs = 'assistant';
const HINTS = {
  assistant: 'It says it is your AI assistant.',
  me: 'It writes as you, in your own style, and never brings up AI on its own.',
};

function pickMode(mode) {
  replyAs = mode;
  for (const b of document.querySelectorAll('[data-mode]')) b.ariaPressed = b.dataset.mode === mode;
  $('modeHint').textContent = HINTS[mode];
}

// filled once per sign-in, so a refresh never wipes what you are typing
function showProfile(p) {
  $('myName').value = p.name;
  $('intro').value = p.intro;
  $('rules').value = p.rules;
  for (const [id, chosen] of [['modelMine', p.mine], ['modelTheirs', p.theirs]]) {
    const ids = Object.keys(p.models);
    // a model set on the server by its full name stays selectable
    $(id).replaceChildren(...(ids.includes(chosen) ? ids : [chosen, ...ids]).map(m => make('option', {value: m, textContent: p.models[m] || m})));
    $(id).value = chosen;
  }
  pickMode(p.mode);
}

for (const b of document.querySelectorAll('[data-mode]')) b.onclick = () => pickMode(b.dataset.mode);
onSubmit('profile', () => api('/profile', {name: $('myName').value, mode: replyAs, intro: $('intro').value, rules: $('rules').value,
  mine: $('modelMine').value, theirs: $('modelTheirs').value}), 'Saved');
