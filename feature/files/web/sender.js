'use strict';
const $ = id => document.getElementById(id);
const endpoint = '/api/v1';
const records = new Map();
const cards = new Map();
const startedAttempts = new Map();
const live = new Set(['queued', 'ready', 'writing', 'committing']);
const number = new Intl.NumberFormat('ru', {maximumFractionDigits: 1});
const plural = new Intl.PluralRules('ru');
let token = sessionStorage.getItem('paperplane.token');
let known = JSON.parse(sessionStorage.getItem('paperplane.files') || '{}');
let snapshot = null, etag = null, timer = null, polling = false, wake = false;
let upload = null, waitingMutation = null, mutating = false, delay = 1000;
let connecting = false, pairingTimer = null, pairingVersion = 0;
let pairingId = sessionStorage.getItem('paperplane.pairing');
let invitation = readPairingInvitation();
let armed = null, selectionTarget = null;
let scene = 'connecting', mutationGeneration = 0, action = null;
let thumbnailBusy = false;
const {pinValue, clearPin} = bindPinEntry($);

function randomId() {
  return Array.from(crypto.getRandomValues(new Uint8Array(16)), byte => byte.toString(16).padStart(2, '0')).join('');
}
function size(bytes) {
  const units = ['Б','КБ','МБ','ГБ','ТБ'];
  let i = 0;
  while (bytes >= 1000 && i < units.length - 1) { bytes /= 1000; i++; }
  return number.format(bytes) + ' ' + units[i];
}
function sentFileCount(saved, total) {
  const form = plural.select(saved);
  const count = form === 'one' ? 'Отправлен ' + saved + ' файл' :
    'Отправлено ' + saved + (form === 'few' ? ' файла' : ' файлов');
  return saved === total ? count : count + ' из ' + total;
}
function message(name, title, detail, label, handler) {
  scene = name;
  $('dashboard').hidden = true;
  $('message').hidden = false;
  $('title').textContent = title;
  $('detail').textContent = detail;
  $('hero').hidden = name !== 'empty';
  $('join').hidden = name !== 'join';
  $('action').hidden = !label;
  $('action').textContent = label || '';
  action = handler;
}
function notify(text = '') {
  $('notice').textContent = text;
  $('notice').hidden = !text;
}
function choose(target = null) {
  selectionTarget = target;
  $('picker').multiple = !target;
  $('picker').click();
}
function supportsDrop() {
  return matchMedia('(any-pointer:fine)').matches && 'ondrop' in document.documentElement;
}
function showEmpty() {
  const name = snapshot.receiverName;
  message('empty', supportsDrop() ? 'Перетащите или выберите файлы' : 'Выберите файлы',
    'чтобы отправить их на «' + name + '»', 'Выбрать файлы', () => choose());
}
function resetSession() {
  if (upload) upload.xhr.abort();
  clearTimeout(timer);
  for (const id of records.keys()) forget(id);
  known = {};
  startedAttempts.clear();
  sessionStorage.removeItem('paperplane.token');
  sessionStorage.removeItem('paperplane.files');
  token = snapshot = etag = waitingMutation = null;
}
function forget(id) {
  const entry = records.get(id);
  entry?.previewController?.abort();
  if (entry?.url) URL.revokeObjectURL(entry.url);
  records.delete(id);
}
function remember(id, file) {
  forget(id);
  records.set(id, {file, kind:thumbnailKind(file), attempts:0, retryAfter:0});
  known[id] = {name:file.name, size:file.size, lastModified:file.lastModified};
}
function failure(status, code) {
  const error = new Error(code || String(status));
  error.status = status;
  return error;
}
async function api(path, method = 'GET', body, tag) {
  const headers = {};
  if (token && path !== '/clients') headers.Authorization = 'Bearer ' + token;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (tag) headers['If-None-Match'] = tag;
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 12000);
  try {
    const res = await fetch(endpoint + path, {method, headers, cache:'no-store', signal:controller.signal,
      body:body === undefined ? undefined : JSON.stringify(body)});
    if (res.status === 304) return {data:null, tag};
    const data = await res.json();
    if (!res.ok) throw failure(res.status, data.code);
    return {data, tag:res.headers.get('ETag')};
  } finally { clearTimeout(timeout); }
}
function clearPairing() {
  clearTimeout(pairingTimer);
  pairingVersion++;
  pairingId = null;
  sessionStorage.removeItem('paperplane.pairing');
  clearPin();
}
function pairingEnded(reason) {
  clearPairing();
  notify();
  const cancelled = reason === 'pairing_cancelled';
  message('expired',cancelled ? 'Что-то пошло не так' : 'Подключение завершено',
    cancelled ? 'На устройстве отменили подключение' : 'Время для ввода кода истекло.',
    'Подключиться снова',() => connect());
}
function watchPairing() {
  clearTimeout(pairingTimer);
  const version = pairingVersion;
  pairingTimer = setTimeout(async () => {
    try { await api('/pairings/' + encodeURIComponent(pairingId)); }
    catch (error) {
      if (version === pairingVersion && error.status === 410) pairingEnded(error.message);
    } finally {
      if (version === pairingVersion && pairingId) watchPairing();
    }
  },1000);
}
function showPin(detail = '') {
  message('join','Введите код с устройства','чтобы передать на него файлы','',null);
  clearPin(detail);
  $('pin').focus();
  $('pin').select();
  watchPairing();
}
async function connect(pin) {
  if (connecting) return;
  connecting = true;
  clearTimeout(pairingTimer);
  pairingVersion++;
  if (!pairingId) {
    pairingId = randomId();
    sessionStorage.setItem('paperplane.pairing',pairingId);
  }
  notify();
  message('connecting','Подключение к Paperplane','','',null);
  try {
    const body = {pairingId, desktopIPad:usesDesktopIPadAgent(), invite:invitation};
    if (pin !== undefined) body.pin = pin;
    const {data} = await api('/clients','POST',body);
    if (!data.token && data.pairingId === pairingId) { showPin(); return; }
    if (typeof data.token !== 'string' || !data.token.length) throw Error('Unexpected pairing response');
    clearPairing();
    resetSession();
    token = data.token;
    invitation = undefined;
    sessionStorage.setItem('paperplane.token',token);
    schedule(0);
  } catch (error) {
    if (error.status === 410) pairingEnded(error.message);
    else if (error.status === 403 && error.message === 'invalid_pin') showPin('Неправильный код');
    else if (error.status === 429 && error.message === 'pin_rate_limit' && pin !== undefined) {
      showPin('Слишком много попыток. Попробуйте позже.');
    } else {
      const busy = error.status === 429 && error.message === 'pairing_busy';
      if (busy) clearPairing();
      const detail = busy ? 'На ТВ уже запрашивают код. Попробуйте после завершения подключения.' :
        error.status === 429 ? 'Слишком много подключений. Попробуйте позже.' :
        'Проверьте соединение с сетью и брандмауэр';
      message('error','Не удалось подключиться',detail,'Повторить',() => connect());
    }
  } finally { connecting = false; }
}
function renewSession() {
  resetSession();
  clearPairing();
  invitation = undefined;
  message('disconnected','Подключение завершено','','Подключиться снова',() => connect());
}
function schedule(ms) {
  clearTimeout(timer);
  if (!token) return;
  if (polling && ms === 0) { wake = true; return; }
  timer = setTimeout(poll,ms);
}
async function poll() {
  if (!token || polling) return;
  polling = true;
  wake = false;
  try {
    const generation = mutationGeneration;
    const {data,tag} = await api('/state','GET',undefined,etag);
    if (generation !== mutationGeneration) { wake = true; return; }
    if (data && (!snapshot || data.revision >= snapshot.revision)) {
      snapshot = data;
      etag = tag;
    }
    if (snapshot) {
      render();
      sendThumbnails();
      if (waitingMutation && !mutating) await sendMutation();
      else if (!mutating) sendReady();
    }
    delay = snapshot?.summary.active || snapshot?.offers.some(o => o.state === 'pending') ? 1000 : 5000;
  } catch (error) {
    if (error.status === 401) renewSession();
    else {
      message('error','Что-то пошло не так','Проверьте соединение с сетью и брандмауэр','Обновить',() => schedule(0));
      delay = Math.min(8000,delay * 2);
    }
  } finally {
    polling = false;
    if (token) schedule(wake ? 0 : delay);
  }
}
async function prepareThumbnail(entry, controller) {
  if (!entry.kind || entry.jpeg) return;
  try { entry.jpeg = await mediaThumbnail(entry.file,entry.kind,controller.signal); }
  catch { entry.jpeg = null; }
  if (!entry.jpeg || controller.signal.aborted) { entry.kind = null; return; }
  entry.url = URL.createObjectURL(entry.jpeg);
}
async function prepareOffer(ids) {
  // Decode before obtaining the receiver's time-limited ready slot.
  for (const id of ids) {
    const entry = records.get(id);
    if (!entry?.kind || entry.jpeg) continue;
    const controller = new AbortController();
    entry.previewController = controller;
    try { await prepareThumbnail(entry,controller); }
    finally { entry.previewController = null; }
  }
}
async function sendThumbnails() {
  if (thumbnailBusy) return;
  thumbnailBusy = true;
  try {
    while (token && snapshot) {
      const next = snapshot.files.find(f => {
        const entry = records.get(f.clientFileId);
        return (live.has(f.state) || f.state === 'saved') && entry?.kind &&
          entry.attempts < 3 && entry.retryAfter <= Date.now();
      });
      if (!next) break;
      const entry = records.get(next.clientFileId);
      const controller = new AbortController();
      entry.previewController = controller;
      entry.attempts++;
      let timeout;
      try {
        if (!entry.jpeg) {
          await prepareThumbnail(entry,controller);
          if (!entry.kind || controller.signal.aborted) continue;
          if (cards.has(next.fileId)) updateCard(snapshot.files.find(f => f.fileId === next.fileId) || next);
        }
        timeout = setTimeout(() => controller.abort(),8000);
        const res = await fetch(endpoint + '/files/' + encodeURIComponent(next.fileId) + '/thumbnail', {
          method:'PUT', headers:{Authorization:'Bearer ' + token,'Content-Type':'image/jpeg'},
          signal:controller.signal,body:entry.jpeg
        });
        if (res.ok || (res.status < 500 && ![409,429].includes(res.status))) entry.kind = null;
      } catch {
        // Polling retries a transient preview failure, up to three attempts.
      } finally {
        clearTimeout(timeout);
        entry.previewController = null;
        entry.retryAfter = Date.now() + 1000 * entry.attempts;
      }
    }
  } finally { thumbnailBusy = false; }
  if (token && snapshot && !waitingMutation && !mutating) sendReady();
}
async function sendMutation() {
  const command = waitingMutation;
  if (!command || mutating) return;
  mutating = true;
  mutationGeneration++;
  try {
    if (command.added.length) {
      if (!snapshot?.files.length) message('preparing','Подготовка передачи','','',null);
      await prepareOffer(command.added);
      if (waitingMutation !== command) return;
    }
    const {data} = await api(command.path,command.method,command.body);
    for (const id of command.added) {
      if (known[id]) known[id].offerId = data.offerId;
    }
    if (command.added.length) sessionStorage.setItem('paperplane.files',JSON.stringify(known));
    waitingMutation = null;
    notify();
  } catch (error) {
    if ((error.status && error.status < 500 || [503,507].includes(error.status)) || !command.repeatable) {
      waitingMutation = null;
      if (error.status === 401) renewSession();
      else if (error.status === 507) notify('На приёмнике недостаточно места.');
      else if (error.status === 413) notify('Выберите меньше файлов за один раз.');
      else if (error.status === 503) notify('Откройте Paperplane на приёмнике и повторите отправку.');
      else if (error.status === 429) notify('Очередь заполнена. Попробуйте ещё раз позже.');
      else notify('Проверьте состояние передачи и повторите действие.');
      for (const id of command.added || []) { forget(id); delete known[id]; }
      sessionStorage.setItem('paperplane.files',JSON.stringify(known));
    } else notify('Восстанавливаем соединение…');
  } finally {
    mutationGeneration++;
    mutating = false;
    etag = null;
    schedule(waitingMutation ? 1500 : 0);
  }
}
function command(path, method, body, repeatable = true, added = []) {
  if (waitingMutation) { notify('Подождите завершения предыдущего действия.'); return false; }
  waitingMutation = {path,method,body,repeatable,added};
  sendMutation();
  return true;
}
function add(files) {
  if (!files.length || waitingMutation) return;
  notify();
  const entries = [], added = [];
  for (const file of files) {
    const target = selectionTarget;
    selectionTarget = null;
    const id = target?.clientFileId;
    if (id && known[id]?.name === file.name && known[id].size === file.size && known[id].lastModified === file.lastModified) {
      remember(id,file);
      if (target.state === 'failed') command('/files/' + target.fileId + '/retry','POST',{requestId:randomId()});
      else schedule(0);
      continue;
    }
    const clientFileId = randomId();
    remember(clientFileId,file);
    entries.push({clientFileId,name:file.name,size:file.size,mime:file.type || 'application/octet-stream'});
    added.push(clientFileId);
  }
  sessionStorage.setItem('paperplane.files',JSON.stringify(known));
  if (entries.length) command('/offers','POST',{requestId:randomId(),files:entries},true,added);
}
function sendReady() {
  if (upload) return;
  const f = snapshot.files.find(f => f.state === 'ready' && records.has(f.clientFileId) &&
    startedAttempts.get(f.fileId) !== f.attempt);
  if (!f) return;
  // Once content starts, it can monopolise the connection. Publish every
  // available preview in this offer before sending its first original byte.
  const pendingPreview = snapshot.files.some(item => {
    if (item.offerId !== f.offerId || !live.has(item.state)) return false;
    const entry = records.get(item.clientFileId);
    return entry?.kind && (entry.previewController || entry.attempts < 3);
  });
  if (pendingPreview) return;
  const xhr = new XMLHttpRequest();
  startedAttempts.set(f.fileId, f.attempt);
  upload = {id:f.fileId,xhr};
  xhr.open('PUT',endpoint + '/files/' + encodeURIComponent(f.fileId) + '/content?attempt=' + f.attempt);
  xhr.setRequestHeader('Authorization','Bearer ' + token);
  xhr.setRequestHeader('Content-Type','application/octet-stream');
  xhr.onloadend = () => {
    if (upload?.xhr !== xhr) return;
    upload = null;
    if (xhr.status === 429) startedAttempts.delete(f.fileId);
    etag = null;
    schedule(xhr.status === 429 ? 1000 : 0);
  };
  xhr.send(records.get(f.clientFileId).file);
}
function makeCard(f) {
  const card = $('tile').content.firstElementChild.cloneNode(true);
  const button = card.querySelector('.thumb');
  let touch = false;
  button.onpointerdown = e => { touch = e.pointerType === 'touch' || e.pointerType === 'pen'; };
  button.onclick = event => {
    if (touch && event.detail !== 0 && armed !== f.fileId) {
      cards.get(armed)?.querySelector('.thumb').classList.remove('armed');
      armed = f.fileId;
      button.classList.add('armed');
      return;
    }
    if (command('/files/' + encodeURIComponent(f.fileId),'DELETE') && upload?.id === f.fileId) upload.xhr.abort();
  };
  cards.set(f.fileId,card);
  $('grid').append(card);
  return card;
}
function updateCard(f) {
  const card = cards.get(f.fileId) || makeCard(f);
  const thumb = card.querySelector('.thumb');
  thumb.disabled = !live.has(f.state) && f.state !== 'failed' || f.state === 'committing';
  thumb.setAttribute('aria-label','Отменить отправку ' + f.name);
  card.querySelector('svg').toggleAttribute('hidden', !live.has(f.state));
  card.querySelector('.line').setAttribute('stroke-dasharray',(f.size ? 100*f.written/f.size : 0) + ' 100');
  const preview = card.querySelector('.preview'), url = records.get(f.clientFileId)?.url;
  if (url && preview.getAttribute('src') !== url) {
    preview.src = url;
    preview.hidden = false;
    preview.onerror = () => { preview.hidden = true; };
  }
  card.querySelector('.name span').textContent = f.storedName || f.name;
  const label = card.querySelector('.size');
  label.textContent = f.state === 'failed' ? 'Ошибка' : size(f.size);
  label.classList.toggle('error',f.state === 'failed');
  const retry = card.querySelector('.retry');
  const missing = !records.has(f.clientFileId);
  retry.hidden = !(f.state === 'failed' && f.retryable || missing && ['ready','queued'].includes(f.state));
  retry.textContent = missing ? 'Выбрать файл' : 'Повторить';
  retry.onclick = () => missing ? choose(f) : command('/files/' + encodeURIComponent(f.fileId) + '/retry','POST',{requestId:randomId()});
}
function render() {
  const {offers,files,summary} = snapshot;
  const visible = files.filter(f => live.has(f.state) || f.state === 'saved' || f.state === 'failed');
  const ids = new Set(visible.map(f => f.fileId));
  let removedFocusIndex = null;
  for (const [id,card] of cards) if (!ids.has(id)) {
    if (card.contains(document.activeElement)) removedFocusIndex = Array.from($('grid').children).indexOf(card);
    card.remove();
    cards.delete(id);
    startedAttempts.delete(id);
  }
  const retained = new Set(files.filter(f => !['cancelled','denied','expired'].includes(f.state)).map(f => f.clientFileId));
  for (const offer of offers) {
    if (offer.state === 'pending') {
      for (const id of Object.keys(known)) if (known[id].offerId === offer.offerId) retained.add(id);
    }
  }
  if (!waitingMutation && !mutating) {
    for (const id of Object.keys(known)) if (!retained.has(id)) {forget(id); delete known[id];}
    sessionStorage.setItem('paperplane.files',JSON.stringify(known));
  }
  const last = offers[offers.length-1];
  if (!visible.length) {
    if (mutating && waitingMutation?.added.length && scene === 'preparing') return;
    const pending = offers.find(o => o.state === 'pending');
    if (pending) message('pending','Подготовка передачи','','Отменить',
      () => command('/offers/' + encodeURIComponent(pending.offerId),'DELETE'));
    else if (last?.state === 'denied') {
      const noSpace = last.errorCode === 'no_space';
      message('denied', noSpace ? 'Недостаточно места' : 'Запрос отклонён',
        noSpace ? 'Освободите место на приёмнике или выберите меньше файлов.' : 'Получатель отклонил передачу файлов.',
        'Выбрать файлы',() => choose());
    } else if (last?.state === 'expired') {
      message('expired','Время ожидания истекло','Выберите файлы, чтобы отправить новый запрос.',
        'Выбрать файлы',() => choose());
    }
    else showEmpty();
    return;
  }
  scene = 'dashboard';
  $('dashboard').hidden = false;
  $('message').hidden = true;
  visible.forEach(updateCard);
  if (removedFocusIndex !== null) {
    const buttons = Array.from($('grid').querySelectorAll('.thumb:enabled'));
    (buttons[Math.min(removedFocusIndex,buttons.length - 1)] || $('finish')).focus();
  }
  const done = summary.savedCount === summary.totalCount && summary.totalCount > 0;
  $('count').textContent = sentFileCount(summary.savedCount, summary.totalCount);
  $('amount').textContent = done ? size(summary.totalBytes) : size(summary.writtenBytes) + ' из ' + size(summary.totalBytes);
  $('total').value = summary.totalBytes ? summary.writtenBytes/summary.totalBytes : Number(done);
  $('finish').textContent = done ? 'Готово' : 'Отменить всё';
  $('finish').onclick = () => {
    if (done) command('/dismiss','POST',{throughRevision:snapshot.revision});
    else if (command('/cancel-all','POST',undefined,false)) upload?.xhr.abort();
  };
  fade();
}
function fade() {
  const grid = $('grid');
  const bottom = Math.max(0,grid.scrollHeight-grid.clientHeight-grid.scrollTop);
  grid.style.setProperty('--fade-top', Math.min(32,Math.max(0,grid.scrollTop)) + 'px');
  grid.style.setProperty('--fade-bottom',(matchMedia('(orientation:portrait)').matches ? Math.min(32,bottom) : 0) + 'px');
}
$('picker').onchange = event => { add(event.target.files); event.target.value = ''; };
$('join').onsubmit = event => {
  event.preventDefault();
  if (/^[0-9]{4}$/.test(pinValue())) connect(pinValue());
};
$('action').onclick = () => action?.();
$('attach').onclick = () => choose();
$('grid').onscroll = fade;
window.addEventListener('resize',fade);
document.addEventListener('dragover',event => {
  if (!event.dataTransfer.types.includes('Files')) return;
  event.preventDefault();
  if (scene === 'empty' || scene === 'dashboard') document.body.classList.add('drag');
});
document.addEventListener('dragleave',event => { if (!event.relatedTarget) document.body.classList.remove('drag'); });
document.addEventListener('drop',event => {
  event.preventDefault();
  document.body.classList.remove('drag');
  if (scene === 'empty' || scene === 'dashboard') { selectionTarget = null; add(event.dataTransfer.files); }
});
window.addEventListener('online',() => schedule(0));
document.addEventListener('visibilitychange',() => { if (!document.hidden) schedule(0); });
if (location.hash || location.search) history.replaceState(null,'',location.pathname);
if (token) schedule(0);
else connect();
