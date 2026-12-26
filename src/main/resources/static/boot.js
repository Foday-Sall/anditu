// Runs before anything is drawn: the chosen colours, and no login screen for someone who is already signed in.
// storage can be blocked (private windows), then the page starts as for a first visit
try {
  const theme = localStorage.getItem('anditu-theme');
  if (theme) document.documentElement.dataset.theme = theme;
  if (sessionStorage.getItem('anditu')) document.documentElement.classList.add('returning');
} catch {}
