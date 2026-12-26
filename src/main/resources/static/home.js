// The Home page: numbers, the two-week chart, what is scheduled and the latest chats.
const utc = ts => new Date(ts.replace(' ', 'T') + 'Z');
const dayKey = date => date.toISOString().slice(0, 10);
const say = (date, options) => date.toLocaleString([], options);

function when(date) {
  const time = say(date, {hour: '2-digit', minute: '2-digit'}), today = new Date().toDateString();
  if (date.toDateString() === today) return time;
  return say(date, Math.abs(date - Date.now()) < 6 * 864e5 ? {weekday: 'short'} : {day: 'numeric', month: 'short'}) + ' ' + time;
}

function showBars(days) {
  const byDay = new Map(days.map(d => [d.day, d]));
  const all = Array.from({length: 14}, (_, i) => {
    const date = new Date(Date.now() - (13 - i) * 864e5);
    return {date, in: 0, out: 0, ...byDay.get(dayKey(date))};
  });
  const most = Math.max(...all.map(d => d.in + d.out), 1);
  $('bars').replaceChildren(...all.map(d => {
    const label = say(d.date, {weekday: 'short', day: 'numeric', timeZone: 'UTC'}) + ': ' + d.in + ' in, ' + d.out + ' out';
    const bar = make('button', {type: 'button', ariaLabel: label});
    bar.dataset.tip = label;
    bar.style.setProperty('--h', (d.in + d.out) / most);
    return bar;
  }));
  $('firstDay').textContent = say(all[0].date, {day: 'numeric', month: 'short', timeZone: 'UTC'});
  const today = all[13];
  $('todayCount').textContent = today.in + today.out;
  $('todaySplit').textContent = today.in + ' in, ' + today.out + ' out';
}

let shown = '';
function showActivity(activity, people) {
  // redraw only on change, so the 10 second refresh never closes what you are pointing at
  const now = JSON.stringify([activity, people, dayKey(new Date())]);
  if (now === shown) return;
  shown = now;
  showBars(activity.days);
  const {tasks, chats} = activity, known = new Map(people.map(p => [p.number, p]));
  $('taskCount').textContent = tasks.length;
  $('taskNext').textContent = tasks.length ? 'next ' + when(new Date(tasks[0].runAt)) : 'nothing waiting';
  $('soon').replaceChildren(...tasks.slice(0, 4).map(t => make('li', {},
    make('small', {textContent: when(new Date(t.runAt)) + (t.repeatMs ? ', repeats' : '')}),
    make('b', {textContent: t.channel === 'send' ? 'Text ' + t.chatId : t.prompt}),
    t.channel === 'send' ? make('p', {textContent: t.prompt}) : '')));
  if (!tasks.length) $('soon').append(make('li', {}, make('p', {textContent: 'Nothing yet. Text Anditu "remind me at 5" and it shows here.'})));
  $('chats').replaceChildren(...chats.map(c => {
    const person = known.get(c.number);
    return item('whatsapp', c.number, (c.theirs ? '' : 'Anditu: ') + c.text, () => edit(person || {number: c.number, gender: '', note: ''}),
      person?.gender, person ? when(utc(c.ts)) : 'Add');
  }));
  [...$('chats').children].forEach((li, i) => li.classList.toggle('new', !known.has(chats[i].number)));
  if (!chats.length) $('chats').append(make('li', {className: 'empty', textContent: 'No chats in the last two weeks.'}));
}
