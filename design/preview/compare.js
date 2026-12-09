(() => {
  'use strict';
  const directions = { fold: 'Складка', liquid: 'Ртуть', graphite: 'Графит' };
  const editorial = {
    key: 'homeEditorial',
    title: 'Главная · фон каждого стиля',
    scenes: {fold: 'home0', liquid: 'home1', graphite: 'home3'}
  };
  const devices = [
    { title: 'ТВ', ratio: '16 / 9', singleWidth: 'max(660px, 114vh)' },
    { title: 'Альбомный планшет', ratio: '16 / 10', singleWidth: 'max(610px, 104vh)' },
    { title: 'Портретный планшет', ratio: '10 / 16', singleWidth: 'max(320px, 54vh)' }
  ];
  // The catalog owns titles and membership; grouping is only navigation within this viewer.
  const families = [
    ['Приёмник и подключение', /^(home|off$|permission$|sys$|starting$|booterror$|pin$|lost$)/],
    ['Настройки и оформление', /^(settings$|gallery|rename|empty$|long$|pinOff$|bgOff$|permGranted$|motion|reduced$|confirm$)/],
    ['Музыка', /^(music|paused$|next$|previous$|nodacp|noart|hidden$)/],
    ['Фильмы и видео', /^(video|vback$|vforward$|unknownVideo|load$|buffer$|streamTimeout$)/],
    ['Сериалы', /^series/],
    ['Прямой эфир', /^live/],
    ['Повтор экрана', /^mirror/],
    ['Справка', /^(help|capabilities$)/],
    ['Карта и компоненты', /.*/]
  ];
  const scenario = document.querySelector('#scenario');
  const format = document.querySelector('#format');
  const gallery = document.querySelector('#gallery');
  const template = document.querySelector('#sample');
  const views = [...document.querySelectorAll('[data-view]')];
  scenario.append(new Option(editorial.title, editorial.key));
  const groupedScenes = families.map(([title]) => ({ title, keys: [] }));
  for (const key of Object.keys(SCREEN_CATALOG)) {
    groupedScenes[families.findIndex(([, pattern]) => pattern.test(key))].keys.push(key);
  }
  for (const group of groupedScenes) {
    if (!group.keys.length) continue;
    const optgroup = document.createElement('optgroup');
    optgroup.label = group.title;
    for (const key of group.keys) optgroup.append(new Option(SCREEN_CATALOG[key], key));
    scenario.append(optgroup);
  }
  const scenes = [...scenario.options].map(option => option.value);
  function readState() {
    const params = new URLSearchParams(location.search);
    for (const [key, value] of new URLSearchParams(location.hash.slice(1))) params.set(key, value);
    return {
      scene: scenes.includes(params.get('scene')) ? params.get('scene') : editorial.key,
      format: ['0', '1', '2'].includes(params.get('format')) ? params.get('format') : '0',
      view: params.get('view') === 'all' || Object.hasOwn(directions, params.get('view')) ? params.get('view') : 'liquid'
    };
  }
  function selection(next) {
    return '#' + new URLSearchParams({ ...readState(), ...next });
  }
  function change(next) {
    location.hash = selection(next);
  }
  function render() {
    const { scene, format: deviceIndex, view } = readState();
    const device = devices[Number(deviceIndex)];
    const isOverview = scene === editorial.key;
    const name = isOverview ? editorial.title : SCREEN_CATALOG[scene];
    const index = scenes.indexOf(scene);
    scenario.value = scene;
    format.value = deviceIndex;
    document.querySelector('#scene-title').textContent = name;
    document.querySelector('#position').textContent = isOverview ? 'Обзор' : index + ' / ' + (scenes.length - 1);
    document.title = name + ' · ' + device.title + ' · paperplane';
    for (const button of views) button.setAttribute('aria-pressed', String(button.dataset.view === view));
    gallery.classList.toggle('single', view !== 'all');
    gallery.classList.toggle('portrait', deviceIndex === '2');
    gallery.style.setProperty('--ratio', device.ratio);
    gallery.style.setProperty('--single-width', device.singleWidth);
    const focusWasInGallery = gallery.contains(document.activeElement);
    const cards = [];
    for (const [id, title] of Object.entries(directions)) {
      if (view !== 'all' && id !== view) continue;
      const card = template.content.firstElementChild.cloneNode(true);
      const frame = card.querySelector('iframe');
      const zoom = card.querySelector('.zoom');
      const open = card.querySelector('.open');
      const preview = new URL('index.html', location.href);
      const actualScene = isOverview ? editorial.scenes[id] : scene;
      preview.search = new URLSearchParams({ format: deviceIndex, scene: actualScene, direction: id });
      open.href = preview.href;
      open.setAttribute('aria-label', 'Открыть прототип «' + title + '» в новой вкладке');
      preview.searchParams.set('compare', '1');
      frame.src = preview.href;
      frame.title = [title, name, device.title].join(' · ');
      if (view === 'all') {
        zoom.href = selection({view: id});
        zoom.setAttribute('aria-label', 'Увеличить вариант «' + title + '»');
      } else {
        zoom.href = open.href;
        zoom.target = '_blank';
        zoom.rel = 'noopener';
        zoom.style.cursor = 'pointer';
        zoom.setAttribute('aria-label', open.getAttribute('aria-label'));
        // The adjacent text link performs the same action with a visible label.
        zoom.tabIndex = -1;
        zoom.setAttribute('aria-hidden', 'true');
      }
      card.querySelector('h2').textContent = title;
      cards.push(card);
    }
    gallery.replaceChildren(...cards);
    if (focusWasInGallery) views.find(button => button.dataset.view === view)?.focus({preventScroll: true});
  }
  function step(offset) {
    const index = scenes.indexOf(scenario.value);
    change({scene: scenes[(index + offset + scenes.length) % scenes.length]});
  }
  format.addEventListener('change', () => change({format: format.value}));
  scenario.addEventListener('change', () => change({scene: scenario.value}));
  document.querySelector('#previous').addEventListener('click', () => step(-1));
  document.querySelector('#next').addEventListener('click', () => step(1));
  for (const button of views) button.addEventListener('click', () => change({view: button.dataset.view}));
  window.addEventListener('hashchange', render);
  render();
})();
