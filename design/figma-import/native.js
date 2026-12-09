// Small immediate adapter for the screen recipes shared with the Figma MCP design.
// Every handle wraps a regular editable Figma node or variable.
function nativeBuilder(buttons, fonts, documentNodes) {
  function handle(node) {
    documentNodes.set(node.id,node);
    return {
      node,
      image(hash,scaleMode) { node.fills=[{type:'IMAGE',imageHash:hash,scaleMode}];return this; },
      set(opts) { assign(node,opts);return this; },
      append(child) { const x=child.node.x,y=child.node.y;node.appendChild(child.node);if(node.layoutMode==='NONE'){child.node.x=x;child.node.y=y;}return this; }
    };
  }
  function assign(node,opts) {
    const dimensions='width' in opts||'height' in opts;
    if(opts.fontName)node.fontName=fonts[opts.fontName.style]||fonts.Regular;
    if(opts.characters!==undefined)node.characters=opts.characters;
    const skip=['width','height','fontName','characters','textAutoResize','x','y'];
    for(const prop of Object.keys(opts)) if(!skip.includes(prop))node[prop]=opts[prop];
    if(dimensions)node.resize(opts.width===undefined?node.width:opts.width,opts.height===undefined?node.height:opts.height);
    if(opts.textAutoResize)node.textAutoResize=opts.textAutoResize;
    if(opts.x!==undefined)node.x=opts.x;
    if(opts.y!==undefined)node.y=opts.y;
  }
  function build(raw,opts,children) {
    assign(raw,opts||{});
    if(children)for(const c of children){const x=c.node.x,y=c.node.y;raw.appendChild(c.node);if(raw.layoutMode==='NONE'){c.node.x=x;c.node.y=y;}}
    return handle(raw);
  }
  function varHandle(c){
    const make=(type,o)=>{
      const v=figma.variables.createVariable(o.name,c,type);
      v.scopes=o.scopes||[];
      v.setValueForMode(c.defaultModeId,Object.values(o.values)[0]);
      return {variable:v};
    };
    return {numVar:o=>make('FLOAT',o),boolVar:o=>make('BOOLEAN',o),stringVar:o=>make('STRING',o)};
  }
  return {
    done:async()=>{},
    get(id){const n=documentNodes.get(id);if(!n)throw Error('Слой '+id+' отсутствует на странице');return handle(n);},
    rectangle:o=>build(figma.createRectangle(),o),
    ellipse:o=>build(figma.createEllipse(),o),
    text:o=>build(figma.createText(),o),
    svg:(markup,o)=>build(figma.createNodeFromSvg(markup),o),
    frame:(o,c)=>build(figma.createFrame(),o,c),
    autoLayout(o,c){const h=build(figma.createFrame(),o,c);h.node.primaryAxisSizingMode='AUTO';h.node.counterAxisSizingMode='AUTO';return h;},
    instance(componentId,o){
      const component=buttons.find(b=>b.id===componentId);
      const node=component.createInstance();
      const label=Object.keys(component.componentPropertyDefinitions).find(k=>k.split('#')[0]==='Label');
      if(!label)throw Error('У кнопки отсутствует текстовое свойство Label');
      node.setProperties({[label]:o.props.Label});
      return build(node,{name:o.name,x:o.x,y:o.y});
    },
    varCollection(o){
      const c=figma.variables.createVariableCollection(o.name);
      c.renameMode(c.defaultModeId,o.modes[0]);
      documentNodes.set(c.id,c);return varHandle(c);
    },
    getVarCollection(id){return varHandle(documentNodes.get(id));}
  };
}
function matchesDeviceFrame(n){
  const parts=n.name.split(' / ');
  return n.type==='FRAME'&&parts.length===3&&['TV','Land','Port'].includes(parts[0])&&SCREEN_CATALOG[parts[1]]===parts[2];
}
// Reuse the revision key written by earlier importers so upgrades preserve the original frame IDs.
const MEDIA_LAYOUT_VERSION='paperplane-copy-2026-11-v6';
const legacyMediaTitles={
  map:'Карта сценариев',music:'Музыка · управление',musicclean:'Музыка · без панели',paused:'Музыка · пауза',
  next:'Следующий трек',previous:'Предыдущий трек',musicseek:'Музыка · перемотка',nodacp:'Управление на iPhone',noart:'Без метаданных',
  video:'Видео · панель',videoclean:'Видео · просмотр',videopause:'Видео · пауза',vback:'Назад на 10 секунд',vforward:'Вперёд на 10 секунд',
  live:'Видео · без длительности',load:'Загрузка видео',buffer:'Буферизация'
};
function migrateKey(n) {
  const parts=n.name.split(' / ');
  if(n.type!=='FRAME'||parts.length!==3||!['TV','Land','Port'].includes(parts[0]))return null;
  const k=parts[1];
  if(!(k in SCREEN_CATALOG))return null;
  return parts[2]===SCREEN_CATALOG[k]||parts[2]===legacyMediaTitles[k]?k:null;
}
function activeNodes(root,test) {
  // Figma findAll also walks invisible frames. The retained original layouts have their own reactions.
  const result=[];
  function walk(parent){
    for(const n of parent.children){
      if(n.getPluginData('ppPreviousLayout')==='yes'||n.visible===false)continue;
      if(parent===root&&root.getPluginData('ppMediaRevision')===MEDIA_LAYOUT_VERSION&&n.getPluginData('ppManaged')!=='yes')continue;
      if(test(n))result.push(n);
      if(n.type!=='INSTANCE'&&'children' in n)walk(n);
    }
  }
  walk(root);return result;
}
function legacyLayoutLayer(n,freshNames,taggedLayout){
  if(n.getPluginData('ppPreviousLayout')==='yes')return false;
  if(n.getPluginData('ppManaged')==='yes')return true;
  if(/^Фокус пульта · \d+$/.test(n.name))return true;
  if(n.type==='RECTANGLE'&&(MATERIAL_TITLES.some(title=>n.name==='Материал · '+title)||n.name==='Вуаль · читаемость интерфейса'))return true;
  if(taggedLayout)return false;
  if(n.type==='FRAME'&&n.name==='Карточка приёмника'&&n.children.some(c=>c.name==='Шлифованный никель · гравировка'))return true;
  if(freshNames.has(n.type+'|'+n.name))return true;
  const legacyChoice=/^→ ([A-Za-z0-9]+) \| (.+)$/.exec(n.name);
  if(legacyChoice&&Object.prototype.hasOwnProperty.call(SCREEN_CATALOG,legacyChoice[1])){
    const labels=['Запуск','Настройки','Видеоплеер','Музыка','Подключение с кодом','Подключение без кода',
      'Вертикальный экран','Горизонтальный экран','Ошибка видео','Буферизация','Восстановить связь','Музыка без DACP',
      'Галерея фонов','Без метаданных','Включение с ошибкой','Непрерывный поток','Загрузка','К приёмнику','Показать управление',
      'Скрыть управление','Перемотать по шкале','Завершить','−10 с','+10 с','Пауза','Продолжить','Скрыть плеер','Завершить сеанс',
      'OK · Управление','Управление','Предыдущий','Следующий','Назад','Вперёд',
      'Как подключиться','Разрешение Android','Разрешение получено','Имя в AirPlay','Запрашивать код','Принимать в фоне','Фон ожидания','Движение'];
    if(labels.includes(legacyChoice[2]))return true;
  }
  const names=['AirPlay','Музыка','Сценарии AirPlay','Выберите точку входа в прототип.','Пластинка · обложка альбома',
    'Полярные записи','На паузе','Полярный свет','Вечер на побережье','Тихая орбита','Северный ансамбль','Студия Форма',
    'Музыка с iPhone','Управляйте музыкой на iPhone.','Команда перемотки отправлена','Дуга управления',
    'Поля исходного кадра','Демонстрационный кадр','Загрузка','Дымчатое затемнение','Затемнение заголовка','Северный берег',
    'Длительность','Позиция','Время у бегунка','Оставшееся время','Отклик перемотки',
    'Подключение','Готов к подключению','Готово к подключению','Подключите оба устройства к одной сети Wi-Fi.',
    'Сообщение','Акцент','Клавиатура · состояние ввода','Имя и подключение'];
  return names.includes(n.name)||(n.type==='TEXT'&&/^\d+:\d\d(?: \/ \d+:\d\d)?$/.test(n.name));
}
function locallyMove(to,index,node){
  const x=node.x,y=node.y;
  to.insertChild(index,node);
  node.x=x;node.y=y;
}
function generatedTrigger(trigger,isFrame) {
  if(!trigger)return false;
  if(!isFrame)return trigger.type==='ON_CLICK';
  if(trigger.type==='AFTER_TIMEOUT')return true;
  return trigger.type==='ON_KEY_DOWN'&&trigger.device==='KEYBOARD'&&trigger.keyCodes.length===1&&
    [8,13,27,37,38,39,40,67,75,76,77,80].includes(trigger.keyCodes[0]);
}
async function migrateLayouts(existing,art,fjord,buttonIds,api){
  let count=0;
  for(const original of existing){
    const k=migrateKey(original);
    if(!k)continue;
    if(original.getPluginData('ppMediaRevision')===MEDIA_LAYOUT_VERSION){
      const hasRetiredControl=original.children.some(n=>n.getPluginData('ppManaged')==='yes'&&n.name==='→ hidden | Скрыть плеер');
      if(!hasRetiredControl)continue;
    }
    const d=['TV','Land','Port'].indexOf(original.name.split(' / ')[0]);
    const result=await buildScreens(d,[k],art,fjord,buttonIds,api,true);
    if(result.created.length!==1)throw Error('Не удалось собрать новый вариант '+original.name);
    const stage=api.get(result.created[0][0]).node;
    const newChildren=stage.children.slice();
    if(!newChildren.length||stage.width!==original.width||stage.height!==original.height){stage.remove();throw Error('Размер или содержимое нового кадра не подходит: '+original.name);}
    const names=new Set(newChildren.map(n=>n.type+'|'+n.name));
    const taggedLayout=Boolean(original.getPluginData('ppMediaRevision'))||original.children.some(n=>n.getPluginData('ppManaged')==='yes');
    const older=original.children.filter(c=>legacyLayoutLayer(c,names,taggedLayout));
    let archive=null;
    if(older.length){
      archive=figma.createFrame();
      archive.name='Предыдущий макет · '+k;archive.resize(original.width,original.height);archive.fills=[];
      archive.setPluginData('ppPreviousLayout','yes');
      original.insertChild(0,archive);archive.x=0;archive.y=0;archive.visible=false;
      for(const c of older)locallyMove(archive,archive.children.length,c);
    }
    // Original frame and unrelated child IDs survive. Material retained for rollback sits below new art.
    let at=archive?1:0;
    for(const c of newChildren){locallyMove(original,at++,c);c.setPluginData('ppManaged','yes');}
    original.name=stage.name;original.fills=stage.fills;
    original.setPluginData('ppMediaRevision',MEDIA_LAYOUT_VERSION);
    stage.remove();count++;
  }
  return count;
}
async function selectFonts(){
  const all=await figma.listAvailableFontsAsync();
  const family=[AIRPLAY_KIT.type.family,'Golos Text','Inter','Roboto'].find(name=>['Regular','Medium'].every(style=>all.some(f=>f.fontName.family===name&&f.fontName.style===style)));
  if(!family)throw Error('Нужен Manrope, Golos Text, Inter или Roboto с начертаниями Regular и Medium');
  const fonts={Regular:{family,style:'Regular'},Medium:{family,style:'Medium'}};
  await Promise.all(Object.values(fonts).map(f=>figma.loadFontAsync(f)));
  return fonts;
}
function buttonMetal(stops,width,height){
  // The projection matches CSS linear-gradient(155deg) at the master's dimensions.
  const dx=Math.sin(155*Math.PI/180),dy=-Math.cos(155*Math.PI/180),length=dx*width+dy*height;
  const rgb=hex=>{const value=parseInt(hex.slice(1),16);return {r:(value>>16)/255,g:((value>>8)&255)/255,b:(value&255)/255,a:1};};
  return {type:'GRADIENT_LINEAR',gradientTransform:[[dx*width/length,dy*height/length,0],[-dy,dx,(1+dy-dx)/2]],
    gradientStops:stops.map((hex,i)=>({position:i/(stops.length-1),color:rgb(hex)}))};
}
function loadButtons(page,fonts){
  return ['Матовая','Акцент'].map((v,i)=>{
    const name='Paperplane · кнопка / '+v;
    const prior=page.children.find(n=>n.type==='COMPONENT'&&n.name===name);
    if(prior&&prior.getPluginData('ppButtonStyle')==='matte-v2')return prior;
    function solidMatches(paints,hex){
      if(!Array.isArray(paints)||paints.length!==1||paints[0].type!=='SOLID')return false;
      const paint=paints[0],color=paint.color;
      if(paint.visible===false||paint.opacity!==undefined&&paint.opacity!==1)return false;
      if(typeof color==='string')return color.toLowerCase()===hex.toLowerCase();
      return ['r','g','b'].every((channel,index)=>Math.abs(color[channel]-parseInt(hex.slice(1+index*2,3+index*2),16)/255)<.001);
    }
    if(prior){
      // Only migrate values the previous published component supplied. Custom typography, fills and borders stay editable.
      const label=prior.findOne(n=>n.type==='TEXT'&&n.componentPropertyReferences?.characters);
      if(!label)throw Error('Не найден редактируемый текст Label компонента '+name);
      if(solidMatches(prior.fills,i?'#A2F7D4':'#263033')&&label.fontSize===29){
        prior.fills=[buttonMetal(AIRPLAY_KIT.metal[i?'selected':'satin'],prior.width,prior.height)];label.fontSize=AIRPLAY_KIT.type.label;
      }
      if(prior.strokeWeight===1.5&&solidMatches(prior.strokes,i?AIRPLAY_KIT.color.silver:AIRPLAY_KIT.color.line)){
        prior.strokes=[];prior.strokeWeight=0;
      }
      prior.setPluginData('ppButtonStyle','matte-v2');return prior;
    }
    const c=figma.createComponent();c.name=name;c.x=6500+i*450;c.y=-180;
    const t=figma.createText();t.fontName=fonts.Medium;t.characters='Продолжить';c.appendChild(t);
    const key=c.addComponentProperty('Label','TEXT','Продолжить');
    t.componentPropertyReferences={...t.componentPropertyReferences,characters:key};
    t.fontName=fonts.Medium;t.fontSize=AIRPLAY_KIT.type.label;
    t.fills=[figma.util.solidPaint(i?AIRPLAY_KIT.color.darkText:AIRPLAY_KIT.color.paper)];
    c.layoutMode='HORIZONTAL';c.primaryAxisSizingMode='AUTO';c.counterAxisSizingMode='AUTO';
    c.primaryAxisAlignItems='CENTER';c.counterAxisAlignItems='CENTER';
    c.paddingLeft=c.paddingRight=32;c.paddingTop=c.paddingBottom=0;c.minHeight=76;c.cornerRadius=AIRPLAY_KIT.radius.pill;
    c.fills=[buttonMetal(AIRPLAY_KIT.metal[i?'selected':'satin'],c.width,c.height)];
    c.strokeAlign='INSIDE';c.strokeWeight=0;c.strokes=[];
    c.setPluginData('ppButtonStyle','matte-v2');return c;
  });
}
function fullBleedMaterial(frame,k,hash,fromMotion) {
  const source=frame.children.find(n=>n.name.startsWith('Материал ·')&&n.type==='RECTANGLE');
  const cover=source||figma.createRectangle();
  cover.name='Материал · '+MATERIAL_TITLES[k];
  cover.resize(frame.width,frame.height);cover.x=0;cover.y=0;cover.cornerRadius=0;
  cover.setPluginData('ppManaged','yes');
  const sourceAspect=fromMotion?16/9:[1280/960,1280/960,1280/960,1920/1241,16/9,16/9][k], aspect=frame.width/frame.height;
  const zoom=fromMotion?1:[1.68,1.70,1.65,1.45,1,1][k];
  const sw=Math.min(1,aspect/sourceAspect)/zoom, sh=Math.min(1,sourceAspect/aspect)/zoom;
  const cx=frame.width<frame.height?[.77,.54,.54,.61,.71,.65][k]:[.61,.54,.56,.55,.5,.5][k];
  const clamp=(v,max)=>Math.min(Math.max(v,0),max);
  const tx=clamp(cx-sw/2,1-sw),ty=clamp(.50-sh/2,1-sh);
  cover.fills=[{type:'IMAGE',imageHash:hash,scaleMode:'CROP',imageTransform:[[sw,0,tx],[0,sh,ty]]}];
  frame.insertChild(0,cover);
  const nm='Вуаль · читаемость интерфейса';
  const veil=frame.children.find(n=>n.name===nm&&n.type==='RECTANGLE')||figma.createRectangle();
  veil.name=nm;veil.resize(frame.width,frame.height);veil.x=0;veil.y=0;veil.cornerRadius=0;
  veil.setPluginData('ppManaged','yes');
  const port=frame.height>frame.width;
  const stop=(position,a)=>({position,color:{r:.019,g:.026,b:.03,a}});
  // Gradient transforms map node positions into gradient space; darkness anchors UI left or below.
  veil.fills=[{type:'GRADIENT_LINEAR',gradientTransform:port?[[0,1,0],[-1,0,1]]:[[1,0,0],[0,1,0]],
    gradientStops:port?[stop(0,.20),stop(.26,.13),stop(.50,.73),stop(1,.90)]:[stop(0,.89),stop(.32,.82),stop(.58,.38),stop(1,.06)]}];
  frame.insertChild(1,veil);
  const c=['#AAF7D4','#A4ECDC','#9FDFF9','#C1E9DC','#B1F5DF','#B6ECD9'][k];
  for(const n of frame.children){if(n.type==='ELLIPSE'&&n.name==='Готов к подключению'||n.type==='TEXT'&&n.characters==='Готово к подключению')n.fills=[figma.util.solidPaint(c)];}
}
function updateImages(page,hashes,images){
  for(const f of page.children.filter(matchesDeviceFrame)){
    const key=f.name.split(' / ')[1];
    if(/^home(\d+|Name)$/.test(key)){
      const k=key==='homeName'?0:Number(key.slice(-1));
      const still=images[MATERIALS[k]+'-0'];
      fullBleedMaterial(f,k,still||hashes[k],Boolean(still));
    }
    if(/^gallery\d+$/.test(key)){
      for(const row of f.children){
        const match=/^→ gallery(\d+) \| /.exec(row.name);
        if(match&&'children' in row){
          const art=row.children.find(c=>c.type==='RECTANGLE'&&c.fills.some(p=>p.type==='IMAGE'));
          if(art)art.fills=[{type:'IMAGE',imageHash:images[MATERIALS[Number(match[1])]+'-0']||hashes[Number(match[1])],scaleMode:'FILL'}];
        }
      }
    }
  }
}
