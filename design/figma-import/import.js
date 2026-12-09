const MATERIALS=['satin','mercury','tide','graphite','bismuth','tungsten'];
const LOOPS=[16,12,20,30,18,24];
function matchesOriginalKey(master,sample){
  if(!sample||master.width!==sample.width||master.height!==sample.height)return false;
  // v1 → v2 retained the former decorative face as an explicitly marked backup inside the master.
  const current=n=>n.children.filter(c=>!(c.visible===false&&c.getPluginData('ppPreviousLayout')==='yes'));
  const left=current(master),right=current(sample);
  if(left.length!==right.length)return false;
  // Compare Figma vector geometry (including invisible descendants) without exporting a hidden archive.
  const signature=n=>JSON.stringify([n.name,n.type,...['relativeTransform','x','y','width','height','cornerRadius','rotation','opacity','visible','locked',
    'fills','strokes','strokeWeight','strokeAlign','dashPattern','effects','blendMode','isMask','vectorPaths','characters','constraints']
    .map(k=>k in n?n[k]:null),'children' in n?n.children.map(signature):[]]);
  return left.every((child,i)=>signature(child)===signature(right[i]));
}
async function addKitMasters(page){
  const kitFrame=page.children.find(n=>matchesDeviceFrame(n)&&n.name.startsWith('TV / kit / '));
  const definitions=[
    ['receiver','Карточка приёмника','Карточка приёмника','Гостиная','Имя приёмника'],
    ['toggle','Строка с переключателем','→ pinOff | Запрашивать код','Запрашивать код','Название настройки'],
    ['material','Карточка материала','→ gallery0 | Сатин','Сатин','Название материала'],
    ['play','Круглая клавиша плеера','→ music | Продолжить']
  ];
  const localMasters=page.findAllWithCriteria({types:['COMPONENT']});
  let x=6500;
  for(const [key,title,layer,textName,property] of definitions){
    // A user may rename, move or restyle a master after import. Its stable tag follows the node.
    const owned=localMasters.filter(n=>n.getPluginData('ppKitMaster')===key&&n.getPluginData('ppKitMasterId')===n.id);
    const revision=key==='receiver'?'paperplane-v3':'matte-v2';
    const existing=owned.find(n=>n.getPluginData('ppKitRevision')===revision)||owned.find(n=>n.getPluginData('ppKitRevision')==='matte-v2')||owned[0];
    const needsFreshFace=['play','receiver'].includes(key);
    if(existing&&(!needsFreshFace||existing.getPluginData('ppKitRevision')===revision)){
      if(!needsFreshFace&&existing.getPluginData('ppKitRevision')!==revision)existing.setPluginData('ppKitRevision',revision);
      x+=existing.width+64;continue;
    }
    const sample=kitFrame.children.find(n=>n.type==='FRAME'&&n.name===layer&&n.getPluginData('ppManaged')==='yes');
    if(!sample)throw Error('В витрине отсутствует образец '+title);
    if(existing&&needsFreshFace){
      const legacyTitle=key==='play'?'Никелевая фаска и матовый центр':'Шлифованный никель · гравировка';
      const newTitle=key==='play'?'Матовая клавиша':legacyTitle;
      const verified=kitFrame.children.filter(n=>n.getPluginData('ppPreviousLayout')==='yes').flatMap(a=>a.children)
        .some(n=>n.name===layer&&n.type==='FRAME'&&n.children.some(c=>c.name===legacyTitle)&&matchesOriginalKey(existing,n));
      if(verified){
        const old=existing.children.find(n=>n.name===legacyTitle&&n.visible!==false),newFace=sample.children.find(n=>n.name===newTitle);
        if(!newFace)throw Error('В витрине отсутствует поверхность '+newTitle);
        const copy=newFace.clone(),at=existing.children.indexOf(old);
        locallyMove(existing,at,copy);
        old.visible=false;old.setPluginData('ppPreviousLayout','yes');
        if(key==='receiver'){
          const priorHint=existing.children.find(n=>n.type==='TEXT'&&n.characters==='Так устройство видно на iPhone, iPad и Mac.');
          if(priorHint){priorHint.visible=false;priorHint.setPluginData('ppPreviousLayout','yes');}
        }
        existing.setPluginData('ppKitRevision',revision);x+=existing.width+64;continue;
      }
    }
    const clone=sample.clone();page.appendChild(clone);
    const master=figma.createComponentFromNode(clone);
    master.name='Paperplane / UI kit / '+title+(existing?(key==='receiver'?' · paperplane':' · матовая'):'');
    master.x=x;master.y=existing?(key==='receiver'?-1320:-980):-670;
    for(const n of [master,...master.findAll(()=>true)]){
      if('reactions' in n&&n.reactions.length)await n.setReactionsAsync([]);
    }
    if(property){
      const text=master.findOne(n=>n.type==='TEXT'&&n.characters===textName);
      if(!text)throw Error('У компонента '+title+' отсутствует текст '+textName);
      const id=master.addComponentProperty(property,'TEXT',text.characters);
      text.componentPropertyReferences={...text.componentPropertyReferences,characters:id};
    }
    master.setPluginData('ppKitMaster',key);master.setPluginData('ppKitMasterId',master.id);
    master.setPluginData('ppKitRevision',revision);x+=master.width+64;
  }
}
function stories(page,fonts,art,phaseHashes){
  let count=0;
  const notes=[
    ['Исходная складка никеля','Блик проходит по ребру','Блик покидает складку'],
    ['Две поверхности расходятся','Узкая перемычка ловит свет','Форма возвращается к началу'],
    ['Холодная кромка линзы','Внутренняя волна уходит в мяту','Холодный цвет возвращается'],
    ['Спокойная поверхность','Свет скользит по фаске','Фаска вновь в тени'],
    ['Ступени в прохладном свете','Розовое золото на гранях','Кристалл вновь в прохладном свете'],
    ['Графитовое зерно в тени','Свет скользит по шлифованному ребру','Ребро снова темнеет']
  ];
  for(let i=0;i<MATERIALS.length;i++)for(let j=0;j<3;j++){
    const name='Движение / '+MATERIAL_TITLES[i]+' / '+['Начало','Акцент','Возврат'][j];
    let f=page.children.find(n=>n.type==='FRAME'&&n.name===name);
    if(!f){f=figma.createFrame();f.name=name;f.x=6600+j*864;f.y=200+i*800;}
    f.resize(824,723);f.clipsContent=true;f.fills=[figma.util.solidPaint(AIRPLAY_KIT.color.surface)];
    const upsert=(type,name,make)=>{
      const prior=f.children.find(n=>n.type===type&&n.name===name);if(prior)return prior;
      const n=make();n.name=name;f.appendChild(n);return n;
    };
    const panel=upsert('RECTANGLE','Кадр материала',()=>figma.createRectangle());
    panel.resize(824,552);panel.x=0;panel.y=0;
    const hash=phaseHashes[MATERIALS[i]+'-'+j];
    panel.fills=[{type:'IMAGE',imageHash:hash||art[i],scaleMode:'FILL'}];
    if(!hash&&j===1){
      const shimmer=upsert('RECTANGLE','Фаза блика',()=>figma.createRectangle());
      shimmer.resize(824,552);shimmer.x=0;shimmer.y=0;
      const stop=(position,a)=>({position,color:{r:.72,g:.98,b:.94,a}});
      shimmer.fills=[{type:'GRADIENT_LINEAR',gradientTransform:[[.9,-.35,.18],[.35,.9,-.12]],gradientStops:[stop(0,0),stop(.40,0),stop(.52,.16),stop(.62,0),stop(1,0)]}];
    }else {
      const earlier=f.children.find(n=>n.name==='Фаза блика'&&n.type==='RECTANGLE');
      if(earlier)earlier.visible=false;
    }
    function textLayer(name,text,size,y,color,style){
      const n=upsert('TEXT',name,()=>figma.createText());n.fontName=fonts[style];
      n.characters=text;n.fontSize=size;n.fills=[figma.util.solidPaint(color)];n.x=28;n.y=y;
    }
    textLayer('Фаза',MATERIAL_TITLES[i]+'  ·  '+[0,LOOPS[i]/2,LOOPS[i]][j]+' с',32,574,AIRPLAY_KIT.color.mint,'Medium');
    textLayer('Описание',notes[i][j],AIRPLAY_KIT.type.caption,640,AIRPLAY_KIT.color.paper,'Regular');
    count++;
  }
  return count;
}
function verify(page){
  const frames=page.children.filter(matchesDeviceFrame);
  const catalogKeys=Object.keys(SCREEN_CATALOG);
  let links=0,roots=0,transitions=0;
  function validateActions(actions,parent,familyIds){
    const destinations=new Set();
    for(const a of actions||[]){
      if(a.type==='NODE'){if(!familyIds.has(a.destinationId))throw Error('Переход за пределы формата: '+parent);transitions++;destinations.add(a.destinationId);}
      if(a.type==='CONDITIONAL')for(const b of a.conditionalBlocks){
        for(const id of validateActions(b.actions,parent,familyIds))destinations.add(id);
      }
    }
    return destinations;
  }
  for(const device of ['TV','Land','Port']){
    const family=frames.filter(n=>n.name.startsWith(device+' / '));
    const keys=new Set(family.map(n=>n.name.split(' / ')[1]));
    const missing=catalogKeys.filter(k=>!keys.has(k));
    if(family.length!==catalogKeys.length||missing.length)throw Error('Неверный состав '+device+': '+family.length+'; отсутствуют '+missing.join(', '));
    const dict=new Map(family.map(n=>[n.name.split(' / ')[1],n.id]));
    const familyIds=new Set(dict.values());
    for(const f of family){
      const controls=activeNodes(f,n=>n.name.startsWith('→ '));
      for(const node of controls){
        const click=node.reactions.find(r=>r.trigger&&r.trigger.type==='ON_CLICK');
        if(!click||!click.actions.length)throw Error('Пустой переход: '+f.name+' / '+node.name);
        const dest=node.name.slice(2).split(' | ')[0];
        const routes=validateActions(click.actions,node.name,familyIds);
        if(!dict.has(dest)||!routes.size)throw Error('Цель действия недоступна: '+f.name+' / '+node.name);
        const key=f.name.split(' / ')[1], label=node.name.split(' | ').slice(1).join(' | ');
        const settings=['settings','pinOff','bgOff','permGranted'].includes(key);
        const deliberateOverride=label==='Сохранить'&&(settings||['rename','renamed'].includes(key));
        if(!deliberateOverride&&!routes.has(dict.get(dest)))throw Error('Подмена цели: '+f.name+' / '+node.name);
        links++;
      }
      const hasBack=f.reactions.some(r=>r.trigger&&r.trigger.type==='ON_KEY_DOWN'&&r.trigger.keyCodes.includes(27));
      if(!hasBack)throw Error('У экрана нет действия «Назад»: '+f.name);
      for(const r of f.reactions)if(generatedTrigger(r.trigger,true))validateActions(r.actions,f.name,familyIds);
      roots+=f.reactions.length;
      const key=f.name.split(' / ')[1];
      if(/^home(\d+|Name)$/.test(key)){
        const c=f.children[0];
        if(c.type!=='RECTANGLE'||c.width!==f.width||c.height!==f.height||c.x!==0||c.y!==0||c.cornerRadius!==0)throw Error('Фон не покрывает '+f.name);
      }
    }
  }
  if(!links||!transitions)throw Error('Не удалось подтвердить переходы прототипа');
  return {frames:frames.length,links,roots,transitions};
}
async function runImport(){
  const page=figma.currentPage;
  const existing=page.children.filter(n=>matchesDeviceFrame(n)||migrateKey(n));
  if(!existing.length&&page.children.length&&!page.children.some(n=>/^Paperplane · кнопка/.test(n.name)))throw Error('Откройте страницу с макетами AirPlay или пустую страницу.');
  const suspect=existing.filter((n,i)=>existing.some((other,j)=>i!==j&&n.name.split(' / ').slice(0,2).join('/')===other.name.split(' / ').slice(0,2).join('/')));
  if(suspect.length)throw Error('На странице есть одинаковые ключи экранов. Первый: '+suspect[0].name);
  const fonts=await selectFonts();
  const map={};
  for(const [name,bytes] of Object.entries(ASSETS))map[name]=figma.createImage(figma.base64Decode(bytes)).hash;
  const art=MATERIALS.map(k=>map[k]);
  const buttons=loadButtons(page,fonts),buttonIds=buttons.map(n=>n.id);
  const objects=new Map(page.children.map(n=>[n.id,n]));
  for(const c of await figma.variables.getLocalVariableCollectionsAsync())objects.set(c.id,c);
  const api=nativeBuilder(buttons,fonts,objects);
  const formats=['TV','Land','Port'];
  const migrated=await migrateLayouts(existing,art,map.fjord,buttonIds,api);
  for(let i=0;i<3;i++){
    const built=await buildScreens(i,[],art,map.fjord,buttonIds,api);
    for(const [id] of built.created){
      const f=api.get(id).node;
      f.setPluginData('ppMediaRevision',MEDIA_LAYOUT_VERSION);
      for(const c of f.children)c.setPluginData('ppManaged','yes');
    }
  }
  updateImages(page,art,map);
  await addKitMasters(page);
  const storyCount=stories(page,fonts,art,map);
  for(let i=0;i<3;i++){
    figma.notify('Связываю экраны · '+formats[i],{timeout:1200});
    await wireScreens(i,[],api);
  }
  const result=verify(page);
  const flows=formats.flatMap(t=>['map','kit'].map(key=>{
    const frame=page.children.find(n=>n.name.startsWith(t+' / '+key+' / '));
    return {nodeId:frame.id,name:(key==='kit'?'UI kit':'AirPlay')+' · '+t};
  }));
  page.flowStartingPoints=[...page.flowStartingPoints.filter(p=>!flows.some(f=>f.nodeId===p.nodeId)),...flows];
  const first=page.children.find(n=>n.name.startsWith('TV / home1 / '));page.selection=[first];figma.viewport.scrollAndZoomIntoView([first]);
  console.log('Paperplane import',result,{storyCount,migrated,font:fonts.Regular.family});
  figma.closePlugin('Готово · '+result.frames+' экранов, '+result.links+' интерактивных слоёв и '+storyCount+' кадров движения.');
}
runImport().catch(error=>{console.error(error);figma.closePlugin('Импорт остановлен: '+String(error.message||error));});
