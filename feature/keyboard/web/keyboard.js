'use strict';
const $ = id => document.getElementById(id);
const {pinValue, clearPin} = bindPinEntry($);
const tokenKey = 'paperplane.keyboard.token';
const pairingKey = 'paperplane.keyboard.pairing';
const inactiveLabel = 'Выделите пультом текстовое поле';
let token = sessionStorage.getItem(tokenKey);
let pairingId = sessionStorage.getItem(pairingKey);
let invitation = readPairingInvitation();
const retryKey = 'paperplane.keyboard.retry';
let epoch = 0, timer, connecting = false, running = false;
let model, draft, pendingAction, sendingEdit, composing = false;
let editor = $('editor');

async function api(path, body) {
  const headers = {};
  if (token) headers.Authorization = 'Bearer ' + token;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 6500);
  try {
    const response = await fetch('/api/v1/' + path, {
      method: body === undefined ? 'GET' : 'POST',
      headers, signal:controller.signal, cache:'no-store',
      body:body === undefined ? undefined : JSON.stringify(body),
    });
    const data = await response.json();
    if (!response.ok) throw Object.assign(new Error(data.code), {status:response.status});
    return data;
  } finally { clearTimeout(timeout); }
}

function message(title, detail = '', actionLabel = '', action = null) {
  $('connected').hidden = true;
  $('message').hidden = false;
  $('title').textContent = title;
  $('detail').textContent = detail;
  $('join').hidden = true;
  $('action').textContent = actionLabel;
  $('action').hidden = !action;
  $('action').onclick = action;
}

function clearPairing() {
  pairingId = null;
  sessionStorage.removeItem(pairingKey);
  sessionStorage.removeItem(retryKey);
}

function ended(detail, cancelled = false) {
  ++epoch;
  clearTimeout(timer);
  clearPairing();
  token = null;
  sessionStorage.removeItem(tokenKey);
  discardField();
  render(null);
  message(cancelled ? 'Что-то пошло не так' : 'Подключение завершено', detail,
    'Подключиться снова', () => connect());
}

function showPin(version, error = '') {
  message('Введите код с устройства', 'чтобы подключить клавиатуру к устройству');
  $('join').hidden = false;
  clearPin(error);
  $('pin').focus();
  async function watch() {
    try { await api('pairings/' + pairingId); }
    catch (failure) {
      if (epoch === version && failure.status === 410) {
        const cancelled = failure.message === 'pairing_cancelled';
        ended(cancelled ? 'На устройстве отменили подключение' : 'Время для ввода кода истекло.', cancelled);
      }
    }
    if (epoch === version) timer = setTimeout(watch, 1000);
  }
  timer = setTimeout(watch, 1000);
}

async function connect(pin) {
  if (connecting) return;
  connecting = true;
  const version = ++epoch;
  clearTimeout(timer);
  if (!pairingId) {
    pairingId = Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
    sessionStorage.setItem(pairingKey, pairingId);
  }
  message('Подключение к Paperplane');
  try {
    let retrySecret = sessionStorage.getItem(retryKey);
    if (!retrySecret) {
      retrySecret = Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');
      sessionStorage.setItem(retryKey, retrySecret);
    }
    const result = await api('clients', {pairingId, pin, invite:invitation, retrySecret, desktopIPad:usesDesktopIPadAgent()});
    if (version !== epoch) return;
    if (!result.token) return showPin(version);
    token = result.token;
    invitation = undefined;
    sessionStorage.setItem(tokenKey, token);
    clearPairing();
    schedule(0);
  } catch (failure) {
    if (version !== epoch) return;
    if (failure.message === 'invalid_pin') showPin(version, 'Неправильный код');
    else if (failure.message === 'pin_rate_limit') showPin(version, 'Слишком много попыток. Попробуйте позже.');
    else if (failure.status === 410) {
      const cancelled = failure.message === 'pairing_cancelled';
      ended(cancelled ? 'На устройстве отменили подключение' : 'Время для ввода кода истекло.', cancelled);
    } else if (failure.message === 'keyboard_busy' || failure.message === 'pairing_busy') {
      clearPairing();
      const busy = failure.message === 'keyboard_busy';
      message(busy ? 'Клавиатура уже подключена' : 'Не удалось подключиться',
        busy ? 'Отключите текущий телефон на телевизоре и попробуйте снова' : 'На ТВ уже запрашивают код. Попробуйте после завершения подключения.',
        'Повторить', () => connect());
    } else message('Не удалось подключиться', 'Проверьте соединение с сетью и брандмауэр', 'Повторить', () => connect());
  } finally { connecting = false; }
}

function discardField() {
  draft = pendingAction = sendingEdit = model = null;
  composing = false;
}

const actions = {2:['go','Перейти'], 3:['search','Найти'], 4:['send','Отправить'],
  5:['next','Далее'], 6:['done','Готово'], 7:['previous','Назад']};
function editorAction(field) {
  if (!field || field.readOnly || (field.imeOptions & 0x40000000)) return null;
  const action = actions[field.imeOptions & 255];
  return field.actionLabel ? [action?.[0] || 'enter', field.actionLabel] : action;
}

function attributes(field) {
  const type = field.inputType;
  const kind = type & 15, variation = type & 0xff0;
  if (kind === 2) editor.inputMode = (type & 0x2000) ? 'decimal' : 'numeric';
  else if (kind === 3) editor.inputMode = 'tel';
  else if (kind === 1 && [0x20,0xd0,0x30].includes(variation)) editor.inputMode = 'email';
  else if (kind === 1 && variation === 0x10) editor.inputMode = 'url';
  else editor.inputMode = 'text';
  editor.setAttribute('autocapitalize', kind !== 1 ? 'none' :
    type & 0x1000 ? 'characters' : type & 0x2000 ? 'words' : type & 0x4000 ? 'sentences' : 'none');
  editor.spellcheck = kind === 1 && !(type & 0x80000) && editor.inputMode === 'text';
  editor.setAttribute('autocorrect', kind === 1 && (type & 0x8000) ? 'on' : 'off');
  editor.enterKeyHint = editorAction(field)?.[0] || 'enter';
  if (Number.isInteger(field.maxLength) && field.maxLength >= 0) editor.maxLength = field.maxLength;
  else editor.removeAttribute('maxlength');
  editor.readOnly = field.readOnly;
}

function render(field, preserveDraft = false) {
  const multiline = field && (field.inputType & 15) === 1 && Boolean(field.inputType & 0x20000);
  if (editor.tagName !== (multiline ? 'TEXTAREA' : 'INPUT')) {
    const focused = document.activeElement === editor;
    const replacement = document.createElement(multiline ? 'textarea' : 'input');
    replacement.id = 'editor';
    replacement.autocomplete = 'off';
    if (multiline) replacement.rows = 2;
    editor.replaceWith(replacement);
    editor = replacement;
    if (focused && field) editor.focus({preventScroll:true});
  }
  editor.disabled = !field;
  $('label').textContent = field?.label || '';
  editor.placeholder = field ? field.hint : inactiveLabel;
  editor.setAttribute('aria-label', field?.label || editor.placeholder || 'Текст');
  editor.setAttribute('aria-invalid', String(Boolean(field?.error)));
  editor.setAttribute('aria-describedby', 'field-error');
  $('field-error').textContent = field?.error || '';
  const action = editorAction(field);
  $('ime-action').textContent = action?.[1] || '';
  $('ime-action').hidden = !action || !field.actionLabel;
  if (!field) { editor.value = ''; return; }
  attributes(field);
  if (preserveDraft) return;
  if (editor.value !== field.text) editor.value = field.text;
  const {selectionStart:start, selectionEnd:end} = field;
  const selection = readDraft();
  if (selection.selectionStart !== start || selection.selectionEnd !== end) {
    editor.setSelectionRange(Math.min(start,end), Math.max(start,end), start > end ? 'backward' : 'forward');
  }
}

function readDraft() {
  const backwards = editor.selectionDirection === 'backward';
  return {text:editor.value, selectionStart:backwards ? editor.selectionEnd : editor.selectionStart,
    selectionEnd:backwards ? editor.selectionStart : editor.selectionEnd};
}

function queueEdit() {
  const field = model?.field;
  if (!field || field.readOnly || composing || editor.disabled) return;
  const next = readDraft();
  const baseline = draft || sendingEdit || field;
  if (next.text === baseline.text && next.selectionStart === baseline.selectionStart && next.selectionEnd === baseline.selectionEnd) return;
  draft = {...next, id:model.id};
  schedule(0);
}

function queueAction() {
  if (!editorAction(model?.field)) return;
  queueEdit();
  pendingAction = model.id;
  schedule(0);
}

function schedule(delay) {
  if (running || !token) return;
  clearTimeout(timer);
  timer = setTimeout(sync, delay);
}

// One request at a time keeps Enter behind the last edit and prevents old poll responses from winning.
async function sync() {
  if (running || !token) return;
  running = true;
  const version = epoch;
  const before = model;
  let interval = document.hidden ? 1600 : 350;
  try {
    let result;
    if (draft && draft.id === model?.id) {
      sendingEdit = draft;
      draft = null;
      result = await api('edit', {...sendingEdit, revision:model.revision});
    } else if (pendingAction != null && pendingAction === model?.id) {
      pendingAction = null;
      result = await api('action', {id:model.id, revision:model.revision});
    } else result = await api('state');
    if (version !== epoch) return;
    const sameField = result.id === before?.id && result.field && before?.field;
    const currentDraftValid = sameField && (before.revision === result.revision ||
      (sendingEdit && result.field.text === sendingEdit.text));
    if (!currentDraftValid) { draft = pendingAction = null; composing = false; }
    model = result;
    $('connected').hidden = false;
    $('message').hidden = true;
    render(result.field, currentDraftValid && Boolean(draft || composing));
  } catch (failure) {
    if (version !== epoch) return;
    discardField();
    render(null);
    if (failure.status === 401) ended('');
    else if (failure.status === 409 || failure.status === 400) interval = 0;
    else {
      message('Восстанавливаем соединение', 'Проверьте, что телефон и телевизор в одной сети.');
      interval = 1200;
    }
  } finally {
    running = false;
    sendingEdit = null;
    if (version === epoch) schedule(draft || pendingAction != null ? 0 : interval);
  }
}

$('join').onsubmit = event => {
  event.preventDefault();
  if (/^[0-9]{4}$/.test(pinValue())) connect(pinValue());
};
$('ime-action').onclick = queueAction;
$('entry').addEventListener('input', queueEdit);
$('entry').addEventListener('compositionstart', () => { composing = true; });
$('entry').addEventListener('compositionend', () => { composing = false; queueEdit(); });
$('entry').addEventListener('keydown', event => {
  if (event.target === editor && event.key === 'Enter' && !event.shiftKey && !event.isComposing && !composing && editorAction(model?.field)) {
    event.preventDefault();
    queueAction();
  }
});
document.addEventListener('selectionchange', () => { if (document.activeElement === editor) queueEdit(); });
editor.parentElement.addEventListener('select', event => { if (event.target === editor) queueEdit(); }, true);
document.addEventListener('visibilitychange', () => schedule(0));
function resize() {
  if (!window.visualViewport) return;
  const style = document.documentElement.style;
  style.setProperty('--viewport-top', visualViewport.offsetTop + 'px');
  style.setProperty('--viewport-height', visualViewport.height + 'px');
}
window.visualViewport?.addEventListener('resize', resize);
window.visualViewport?.addEventListener('scroll', resize);
resize();
if (token) schedule(0); else connect();
