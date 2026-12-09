'use strict';

const mirrorStates = ['mirror-loading', 'mirror-error', 'mirror-player', 'mirror-controls'];
const mirrorFormats = ['landscape', 'portrait', 'tablet'];
const mirrorQuery = new URLSearchParams(location.search);
let mirrorFormat = mirrorFormats.includes(mirrorQuery.get('frame')) ? mirrorQuery.get('frame') : 'landscape';
let mirrorErrorCode = null;
let mirrorAttempt = 0;

function isMirroring() {
  return mirrorStates.includes(state);
}

function disconnectMirror() {
  go(net ? 'ready' : 'network');
}

function failMirror(code) {
  mirrorErrorCode = Number.isSafeInteger(code) ? code : null;
  go('mirror-error');
}

function loadMirror() {
  const attempt = ++mirrorAttempt;
  view.innerHTML = '<div class="spin" role="status" aria-label="Загрузка повтора экрана"></div>';
  const image = new Image();
  image.onload = () => {
    if (state === 'mirror-loading' && attempt === mirrorAttempt) {
      timer = setTimeout(() => net ? go('mirror-player') : failMirror(null), 1100);
    }
  };
  image.onerror = () => {
    if (state === 'mirror-loading' && attempt === mirrorAttempt) failMirror(null);
  };
  image.src = 'frames/' + mirrorFormat + '.jpg';
}

function showMirror(next) {
  if (next === 'mirror-loading') return loadMirror();
  if (next === 'mirror-error') {
    message('Что-то пошло не так', 'Проверьте подключение и настройки сети Wi-Fi', [
      ['Повторить', () => go('mirror-loading')],
      ['Отключиться', disconnectMirror]
    ]);
    if (mirrorErrorCode !== null) {
      const code = document.createElement('p');
      code.className = 'mirror-code';
      code.textContent = 'Код ошибки: ' + mirrorErrorCode;
      view.querySelector('.actions').before(code);
    }
    return;
  }
  view.innerHTML = '<button class="mirror-surface" type="button"><img alt=""></button>';
  const surface = view.firstChild;
  const controls = next === 'mirror-controls';
  if (controls) surface.tabIndex = -1;
  surface.setAttribute('aria-label', controls ? 'Скрыть управление' : 'Показать управление');
  surface.onclick = () => go(controls ? 'mirror-player' : 'mirror-controls');
  const image = surface.firstChild;
  image.onerror = () => { if (surface.isConnected) failMirror(null); };
  image.src = 'frames/' + mirrorFormat + '.jpg';
  if (!controls) {
    surface.focus();
    return;
  }
  const hud = document.createElement('div');
  hud.className = 'mirror-hud';
  hud.innerHTML = '<button class="mirror-stop" type="button" aria-label="Отключиться"><svg aria-hidden="true" viewBox="0 -960 960 960"><path d="M240-320v-320q0-33 23.5-56.5T320-720h320q33 0 56.5 23.5T720-640v320q0 33-23.5 56.5T640-240H320q-33 0-56.5-23.5T240-320Z"/></svg></button>';
  hud.prepend(playerSource('mirror'));
  view.append(hud);
  const stop = hud.querySelector('button');
  stop.onclick = disconnectMirror;
  stop.focus();
  timer = setTimeout(() => go('mirror-player'), 5000);
}

// The prototype accepts the stream's numeric error, including zero and negative values.
addEventListener('airplay-mirror-error', event => {
  if (isMirroring()) failMirror(event.detail?.code);
});

function mirrorKey(event) {
  const key = event.key.toLowerCase();
  if (state === 'connected' && key === 'm') { go('mirror-loading'); return true; }
  if (!isMirroring()) return false;
  if (key.startsWith('arrow') && state === 'mirror-controls') {
    event.preventDefault();
    view.querySelector('.mirror-stop').focus();
    clearTimeout(timer);
    timer = setTimeout(() => go('mirror-player'), 5000);
    return true;
  }
  if (key === 'e') { failMirror(-1); return true; }
  if (key === 'r' && (state === 'mirror-player' || state === 'mirror-controls')) {
    mirrorFormat = mirrorFormats[(mirrorFormats.indexOf(mirrorFormat) + 1) % mirrorFormats.length];
    go(state);
    return true;
  }
  if (key === 'escape' || key === 'backspace') {
    event.preventDefault();
    if (state === 'mirror-controls') go('mirror-player');
    else disconnectMirror();
    return true;
  }
  return false;
}
