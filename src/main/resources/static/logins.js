// Website logins, under Connect. The list never holds a password, so there is nothing here to leak.
function showLogins(all) {
  step('stepLogins', all.length > 0, all.length ? all.length + (all.length > 1 ? ' websites saved' : ' website saved') : 'None saved');
  $('logins').replaceChildren(...all.map(l => make('li', {}, make('button', {type: 'button', onclick: () => editLogin(l)},
    make('i', {className: 'tile', innerHTML: icon('padlock')}),
    make('span', {}, make('b', {textContent: l.name}), make('small', {textContent: l.host + ' · ' + l.email})),
    make('em', {className: 'go', textContent: 'Edit'})))));
}

// the saved email and password cannot be shown, so changing a login means typing them again
function editLogin(login) {
  $('loginName').value = login?.name || '';
  $('loginUrl').value = login?.url || '';
  $('loginEmail').value = $('loginPassword').value = '';
  $('loginName').readOnly = Boolean(login);
  $('loginRemove').hidden = $('loginCancel').hidden = !login;
  if (login) $('loginEmail').focus();
}

onSubmit('loginForm', async () => {
  await api('/logins', {name: $('loginName').value, url: $('loginUrl').value, email: $('loginEmail').value, password: $('loginPassword').value});
  editLogin();
}, 'Login saved');
$('loginCancel').onclick = () => editLogin();
$('loginRemove').onclick = () => {
  const name = $('loginName').value;
  if (confirm('Remove ' + name + '?')) run(async () => { await api('/logins/remove', {name}); editLogin(); }, 'Removed');
};
