// The Dreams card under Prompt: when it dreams, with which model, and what it wrote down.
const clock = h => String(h).padStart(2, '0') + ':00';

function showDreams(d, first) {
  $('dreamState').textContent = d.asleep ? 'Dreaming right now.' : d.last ? 'Last dream: ' + d.last : 'It has not dreamed yet.';
  $('dreamNow').disabled = $('dreamUndo').disabled = d.asleep;
  $('dreamDiary').replaceChildren(...d.diary.map(l => make('li', {}, make('small', {textContent: l.day}), make('span', {textContent: l.text}))));
  $('dreamDiary').hidden = !d.diary.length;
  // only on sign-in, so a refresh never changes what you are choosing
  if (!first) return;
  $('dreamWhen').replaceChildren(make('option', {value: 'off', textContent: 'Never'}),
    ...Array.from({length: 24}, (_, h) => make('option', {value: h, textContent: 'Every night at ' + clock(h)})));
  $('dreamWhen').value = d.on ? d.hour : 'off';
  $('dreamWhen').dataset.hour = d.hour;
  $('dreamModel').replaceChildren(...Object.entries(d.models).map(([id, name]) => make('option', {value: id, textContent: name})));
  $('dreamModel').value = d.model;
}

onSubmit('dreams', () => {
  const when = $('dreamWhen').value, on = when !== 'off';
  return api('/dreams', {on, hour: Number(on ? when : $('dreamWhen').dataset.hour), model: $('dreamModel').value});
}, 'Saved');
$('dreamNow').onclick = () => run(() => api('/dreams/now', {}), 'Dreaming. Your bot will tell you when it wakes up.');
$('dreamUndo').onclick = () => confirm('Take back what the last dream changed?') && run(() => api('/dreams/undo', {}), 'Taken back');
