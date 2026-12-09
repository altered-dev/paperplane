/* All three art directions use the same semantic scene and the same hit targets. */
const designColorRoles = new Map(Object.entries(AIRPLAY_KIT.color).map(([role, hex]) => [hex, role]));

function markDesignLayer(el, node) {
  const p = node.props;
  el.dataset.layer = p.name;
  const role = designColorRoles.get(p.fills?.[0]?.color);
  if (role) el.dataset.ink = role;
  if (node.kind === 'text' && p.fontSize >= 48) el.classList.add('display-type');
  if (node.kind === 'text' && p.textAlignHorizontal === 'CENTER') el.dataset.centerLine = '';
  if (node.kind === 'frame' && p.name.startsWith('→ ') && p.width >= 400 &&
      (p.height === 88 || p.height === 96)) el.classList.add('option-row');
  if (node.kind === 'frame' && node.children.some(child => child.props.name === 'Матовая клавиша')) {
    el.classList.add('media-key');
  }
}

function composeDirection(screen, key, format) {
  const direction = document.documentElement.dataset.direction;
  const portrait = format === 2;
  const width = portrait ? 1200 : 1920;
  const height = [1080, 1200, 1920][format];
  const margin = AIRPLAY_KIT.layout.side[format];
  const gutter = AIRPLAY_KIT.layout.gutter[format];
  const snap = value => Math.round(value / AIRPLAY_KIT.layout.step) * AIRPLAY_KIT.layout.step;
  const home = key.startsWith('home');
  const cover = screen.querySelector('[data-cover]')?.parentElement;
  const media = !!screen.querySelector('[data-layer="Поля исходного кадра"], [data-layer="До первого кадра"]');
  screen.dataset.surface = home ? 'home' : cover ? 'music' : media ? 'media' : 'paper';
  screen.dataset.format = ['tv', 'landscape', 'portrait'][format];
  screen.dataset.scene = key;
  const layers = Array.from(screen.children);
  const named = name => layers.find(layer => layer.dataset.layer === name);
  const action = label => layers.find(layer => layer.getAttribute('aria-label') === label);
  const move = (layer, x, y, w) => {
    if (!layer) return;
    if (x != null) layer.style.left = x + 'px';
    if (y != null) layer.style.top = y + 'px';
    if (w != null) layer.style.width = w + 'px';
  };

  if (home) {
    const title = named('Название приёмника'), status = named('Готово к подключению');
    const copy = named('Подключение через AirPlay');
    const group=named('Группа действий');
    const y = height * (portrait ? .54 : .37);
    for (const layer of [title, status, copy]) layer.style.textAlign = direction === 'liquid' ? 'center' : 'left';
    if (direction === 'liquid') {
      const nameY = snap(height * (portrait ? .55 : .39));
      const measure = width - 2 * margin;
      move(status, margin, nameY - 56, measure);
      move(title, margin, nameY, measure);
      move(copy, margin, nameY + (portrait ? 176 : 160), measure);
      title.style.fontSize = portrait ? '120px' : '112px';
    } else if (direction === 'graphite') {
      const nameY = height * .557;
      move(status, margin + 2, nameY - 66);
      move(title, margin, nameY, width - 2 * margin);
      move(copy, margin + 4, nameY + (portrait ? 241 : 190), portrait ? 980 : 1050);
      title.style.fontSize = portrait ? '121px' : '134px';
    } else {
      move(status, margin, y - 51);
      move(title, margin, y, portrait ? 1040 : 1200);
      move(copy, margin, y + (portrait ? 239 : 211));
      title.style.fontSize = portrait ? '133px' : '149px';
    }
    // Treat the pair as one control group even when the loaded font changes
    // the width of the text button. Both controls share an optical centreline.
    group.style.justifyContent=direction==='liquid'?'center':direction==='graphite'&&!portrait?'flex-end':'flex-start';
  }

  if (cover) {
    cover.classList.add('record-cover');
    const type = layers.filter(layer => layer.hasAttribute('data-center-line'));
    const [track, artist] = type;
    track?.classList.add('track-title');
    const hasArtist = artist && !artist.textContent.includes('iPhone');
    if (hasArtist) artist.classList.add('track-artist');
    if (!portrait && direction !== 'liquid') {
      const folded = direction === 'fold';
      const {controlGap,rowGap,sectionGap}=AIRPLAY_KIT.layout.spacing;
      const size = parseFloat(cover.style.width);
      const columnWidth=(width-2*margin-gutter)/2,secondColumn=margin+columnWidth+gutter;
      const left=(folded?margin:secondColumn)+(columnWidth-size)/2;
      const top=snap((height-size)/2), copyX=folded?secondColumn:margin;
      move(cover, left, top);
      const prev=action('Предыдущий трек'),next=action('Следующий трек');
      if(prev&&next){
        move(prev,left-controlGap-prev.offsetWidth,top+(size-prev.offsetHeight)/2);
        move(next,left+size+controlGap,top+(size-next.offsetHeight)/2);
      }
      move(named('Подтверждение перемотки'), left + 16, top + size - 84);
      const note=named('Управление на iPhone');
      const copy=[track,hasArtist?artist:null,note].filter(Boolean);
      for(const line of copy){
        move(line,copyX,null,columnWidth);line.style.textAlign='left';
      }
      if(track)track.style.fontSize=folded?'68px':'72px';
      const gapBefore=line=>line===track?0:line===note?sectionGap:rowGap;
      const textHeight=copy.reduce((sum,line)=>sum+gapBefore(line)+line.offsetHeight,0);
      let y=top+(size-textHeight)/2;
      for(const line of copy){
        y+=gapBefore(line);move(line,copyX,y);y+=line.offsetHeight;
      }
    }
  }

  const settingsPage = ['settings', 'pinOff', 'bgOff', 'permGranted'].includes(key);
  if (settingsPage && direction === 'liquid' && !portrait) {
    const plate = named('Карточка приёмника');
    const listX = margin + parseFloat(plate.style.width) + gutter;
    move(named('Карточка приёмника'), margin, null);
    for (const row of screen.querySelectorAll('.option-row')) move(row, listX, null);
    move(action('Показ поверх приложений')||action('Показ разрешён'), margin, null);
    move(named('Группа действий'), listX, null);
  }

  // Symmetric information pages and a centered code have the same Back target
  // as the other directions. The layout change never relies on DOM order.
  const block = named('Блок сообщения');
  const message = block?.querySelector('[data-layer="Сообщение"]');
  if (direction === 'graphite' && message && !portrait && message.children.length > 1) {
    const [heading, body] = message.children;
    message.style.width = (width - 2 * margin) + 'px';
    message.style.flexDirection = 'row';
    message.style.gap = gutter+'px';
    heading.style.width = (width-2*margin-gutter)/2+'px';
    heading.style.flex = 'none';
    heading.style.fontSize = '72px';
    body.style.width = heading.style.width;
    body.style.paddingTop = '11px';
  }
  if (direction === 'liquid' && message) {
    const measure = portrait ? width - 2 * margin : 1430;
    move(block,(width-measure)/2,null,measure);
    message.style.width=measure+'px';
    block.style.alignItems='center';
    for (const line of message.children) {
      line.style.width = '100%';
      line.style.textAlign = 'center';
    }
    move(named('Акцент'), (width - 81) / 2, null);
  }
  if (key === 'pin' && direction === 'liquid') {
    for (const layer of layers) {
      if (layer.dataset.layer === 'Панель подключения') move(layer, (width - parseFloat(layer.style.width)) / 2, null);
      else if (layer.classList.contains('action-key')) move(layer, (width - layer.offsetWidth) / 2, null);
      else if (layer.dataset.layer === 'Подсказка к коду') {
        move(layer, margin, null, width - 2 * margin);
        layer.style.textAlign = 'center';
      }
    }
  }
}
