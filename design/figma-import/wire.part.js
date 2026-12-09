async function wireScreens(D, ONLY, $fig) {
// Run in the paperplane file after all three format families exist. D selects one family.
// ONLY optionally restricts the current pass. WITH_VARS=false is an explicit capability fallback.
const enabled = typeof WITH_VARS === 'undefined' || WITH_VARS;
const format = ['TV','Land','Port'][D];
if (!format) throw Error('Unknown device index: ' + D);
const page = figma.currentPage;
const family = page.children.filter(n => matchesDeviceFrame(n) && n.name.startsWith(format+' / '));
const index = new Map(family.map(n => [n.name.split(' / ')[1], n]));
const scope = ONLY.length ? ONLY : Array.from(index.keys());
for (const k of scope) if (!index.has(k)) throw Error('Missing source '+format+'/'+k);
const options = MATERIAL_TITLES;
const modes = ['Как в системе','Включено','Уменьшено'];
const motionKeys = ['motion','motionOn','reduced'];
const formKeys = ['settings','pinOff','bgOff','permGranted'];
const prefix='AirPlay / Прототип';
const defaults={background:'Ртуть',movement:'Как в системе',room:'Гостиная',pinEnabled:true,backgroundEnabled:true,
  pinDraft:true,backgroundDraft:true,helpFromSettings:false,permissionFromSettings:false,focus:0,deviceHelp:connectHint('Гостиная')};
function roomDescriptions(room){
  const descriptions={};
  for(const key of ['helpS','helpM','helpV','lost']){
    const frame=index.get(key);
    const copy=activeNodes(frame,n=>n.type==='TEXT'&&(n.getPluginData('ppRoomTemplate')||n.characters).includes('«Гостиная»'))[0];
    if(copy){
      const template=copy.getPluginData('ppRoomTemplate')||copy.characters;copy.setPluginData('ppRoomTemplate',template);
      descriptions[key+'Text']=template.replace('«Гостиная»','«'+room+'»');
    }
  }
  return descriptions;
}
Object.assign(defaults,roomDescriptions('Гостиная'));
const focusCapacity=Math.max(1,...family.map(frame=>activeNodes(frame,n=>!!destInfo(n)).length));
for(let i=0;i<focusCapacity;i++) defaults['focus'+i]=i===0;
const vars={};
if(enabled){
  const collections=await figma.variables.getLocalVariableCollectionsAsync();
  const prior=collections.find(c=>c.name===prefix);
  const coll=prior?$fig.getVarCollection(prior.id):$fig.varCollection({name:prefix,modes:['Значение']});
  const existed=prior?(await figma.variables.getLocalVariablesAsync()).filter(v=>v.variableCollectionId===prior.id):[];
  const handles={};
  for(const [key,v] of Object.entries(defaults)){
    const old=existed.find(item=>item.name===key);
    if(old){
      vars[key]=old;
      // These text variables are derived from authored copy, including after reimport.
      if(key==='deviceHelp'||/^(help[SMV]|lost)Text$/.test(key))old.setValueForMode(prior.defaultModeId,v);
    }
    else{
      const spec={name:key,values:{'Значение':v},scopes:[]};
      handles[key]=typeof v==='boolean'?coll.boolVar(spec):typeof v==='number'?coll.numVar(spec):coll.stringVar(spec);
    }
  }
  if(Object.keys(handles).length){await $fig.done();for(const [key,h] of Object.entries(handles))vars[key]=h.variable;}
  for(const key of Object.keys(defaults))if(!vars[key])throw Error('Missing prototype variable '+key);
}
function typed(v){const t=typeof v==='number'?'FLOAT':typeof v==='boolean'?'BOOLEAN':'STRING';return {type:t,resolvedType:t,value:v};}
function alias(key){return {type:'VARIABLE_ALIAS',resolvedType:vars[key].resolvedType,value:{type:'VARIABLE_ALIAS',id:vars[key].id}};}
function set(key,data){return {type:'SET_VARIABLE',variableId:vars[key].id,variableValue:data};}
function eq(key,v){return {type:'EXPRESSION',resolvedType:'BOOLEAN',value:{expressionFunction:'EQUALS',expressionArguments:[alias(key),typed(v)]}};}
function conditional(blocks){return {type:'CONDITIONAL',conditionalBlocks:blocks};}
function go(k,t=.16,type='DISSOLVE'){
  const dest=index.get(k);
  if(!dest)throw Error('Incomplete format '+format+': destination '+k+' is missing');
  return {type:'NODE',navigation:'NAVIGATE',destinationId:dest.id,transition:t?{type,duration:t,easing:{type:'EASE_OUT'}}:null};
}
function classic(k,from){
  if(k==='settings')return go(k,.22,'SMART_ANIMATE');
  if(k==='pin')return go(k,.18);
  if(k==='video'&&['load','buffer'].includes(from))return go(k,.12);
  if(['music','musicclean'].includes(k))return go(k,.24);
  if(/^home/.test(k)||k==='kit')return go(k,.20);
  return go(k,.15);
}
function focusSet(i,old){
  if(!enabled||D!==0)return [];
  if(i===old)return [];
  const a=[set('focus',typed(i))];
  if(typeof old==='number')a.push(set('focus'+old,typed(false)));
  else for(let j=0;j<focusCapacity;j++)if(j!==i)a.push(set('focus'+j,typed(false)));
  a.push(set('focus'+i,typed(true)));return a;
}
function routeActions(from,dest,label){
  if(!enabled)return [classic(dest,from)];
  const a=[];
  const sourceIsForm=formKeys.includes(from), destIsForm=formKeys.includes(dest);
  const gallery=/^gallery(\d+)$/.exec(from);
  if(dest==='sys')a.push(set('permissionFromSettings',typed(sourceIsForm)));
  if(dest==='help'&&(sourceIsForm||/^home/.test(from)))a.push(set('helpFromSettings',typed(sourceIsForm)));
  if(dest==='settings'&&!sourceIsForm&&!gallery&&!['rename','renamed','empty','long',...motionKeys].includes(from)){
    a.push(set('pinDraft',alias('pinEnabled')),set('backgroundDraft',alias('backgroundEnabled')));
  }
  if(sourceIsForm&&label==='Запрашивать код')a.push(set('pinDraft',{type:'EXPRESSION',resolvedType:'BOOLEAN',value:{expressionFunction:'NOT',expressionArguments:[alias('pinDraft')]}}));
  if(sourceIsForm&&label==='Принимать в фоне')a.push(set('backgroundDraft',{type:'EXPRESSION',resolvedType:'BOOLEAN',value:{expressionFunction:'NOT',expressionArguments:[alias('backgroundDraft')]}}));
  if(sourceIsForm&&label==='Сохранить'){a.push(set('pinEnabled',alias('pinDraft')),set('backgroundEnabled',alias('backgroundDraft')));dest='home0';}
  if((from==='rename'||from==='renamed')&&label==='Сохранить'){
    if(from==='renamed'){
      a.push(set('room',typed('Кухня')),set('deviceHelp',typed(connectHint('Кухня'))));
      for(const [name,value] of Object.entries(roomDescriptions('Кухня')))a.push(set(name,typed(value)));
    }
    dest='home0';
  }
  if(label==='Сохранить'&&gallery)a.push(set('background',typed(options[Number(gallery[1])])));
  if(label==='Сохранить'&&motionKeys.includes(from))a.push(set('movement',typed(modes[motionKeys.indexOf(from)])));
  if(D===0)a.push(...focusSet(0));
  const reducedGo=k=>[{condition:eq('movement','Уменьшено'),actions:[go(k,AIRPLAY_KIT.motion.reduced/1000)]},{actions:[classic(k,from)]}];
  if(from==='sys'&&['Назад','Разрешить'].includes(label)){
    const grant=label==='Разрешить';
    a.push(conditional([{condition:eq('permissionFromSettings',true),actions:[go(grant?'permGranted':'settings',.12)]},{actions:[go(grant?'starting':'permission',.12)]}]));
  }else if(dest==='home0'&&!(from==='map'&&label==='Сатин')&&!(gallery&&label==='Сохранить')){
    const choices=options.slice(1).map((bg,i)=>({condition:eq('background',bg),actions:[go('home'+(i+1),.12)]}));
    if(from==='help'&&label==='Назад')choices.unshift({condition:eq('helpFromSettings',true),actions:[go('settings',.12)]});
    a.push(conditional([...choices,{actions:[go('home0',.12)]}]));
  }else if(sourceIsForm&&label==='Фон ожидания'){
    a.push(conditional([...options.slice(1).map((bg,i)=>({condition:eq('background',bg),actions:[go('gallery'+(i+1),.15)]})),{actions:[go('gallery0',.15)]}]));
  }else if(sourceIsForm&&label==='Движение'){
    a.push(conditional([{condition:eq('movement',modes[2]),actions:[go('reduced',.08)]},{condition:eq('movement',modes[1]),actions:[go('motionOn',.15)]},{actions:[go('motion',.15)]}]));
  }else if(sourceIsForm&&destIsForm&&label==='Запрашивать код'){
    a.push(conditional([{condition:eq('pinDraft',false),actions:[go('pinOff',.08)]},{actions:[go('settings',.08)]}]));
  }else if(sourceIsForm&&destIsForm&&label==='Принимать в фоне'){
    a.push(conditional([{condition:eq('backgroundDraft',false),actions:[go('bgOff',.08)]},{actions:[go('settings',.08)]}]));
  }else a.push(conditional(reducedGo(dest)));
  return a;
}
function destInfo(n){const p=n.name.indexOf(' | ');if(!n.name.startsWith('→ ')||p<3)return null;return {key:n.name.slice(2,p),label:n.name.slice(p+3)};}
function btns(frame){return activeNodes(frame,n=>!!destInfo(n));}
function key(code,actions){return {trigger:{type:'ON_KEY_DOWN',device:'KEYBOARD',keyCodes:[code]},actions};}
function directChildrenOrder(frame,arr,k){
  const priority=['Пауза','Продолжить','Показать управление','Имя в AirPlay','Как подключиться','Отменить'];
  let primary;
  for(const l of priority){primary=arr.find(n=>destInfo(n).label===l);if(primary)break;}
  return primary?[primary,...arr.filter(n=>n.id!==primary.id)]:arr;
}
function nearest(nodes,i,dir){
  const a=nodes[i].absoluteBoundingBox;if(!a)return i;
  const [dx,dy]=dir,ax=a.x+a.width/2,ay=a.y+a.height/2;
  let best=i,score=Infinity;
  nodes.forEach((n,j)=>{if(i===j)return;const b=n.absoluteBoundingBox;if(!b)return;
    const vx=b.x+b.width/2-ax,vy=b.y+b.height/2-ay,p=vx*dx+vy*dy,q=Math.abs(vx*dy-vy*dx);
    if(p<=7||q>p*2.1)return;const rank=p+q*3.5;if(rank<score){score=rank;best=j;}
  });return best;
}
function backTarget(k){
  if(MEDIA_BACK_CLEAN[k])return MEDIA_BACK_CLEAN[k];
  if(['hidden','streamTimeout','load','buffer','lost','videoerror'].includes(k)||Object.values(MEDIA_BACK_CLEAN).includes(k))return 'home0';
  if(/^home/.test(k))return 'map';
  if(k==='kit')return 'map';
  if(k==='map')return 'home0';
  if(/^gallery\d+$/.test(k)||['rename','empty','long','renamed',...motionKeys].includes(k))return 'settings';
  if(['helpS','helpM','helpV','capabilities'].includes(k))return 'help';
  if(['helpVolume','helpBackground','helpPlayback','helpPhotos'].includes(k))return 'capabilities';
  if(k==='sys')return 'permission';
  if(k==='permission'||k==='starting')return 'off';
  return 'home0';
}
function attachText(frame,k){
  if(!enabled)return 0;let n=0;
  for(const t of activeNodes(frame,n=>n.type==='TEXT')){
    let field;
    if((/^home/.test(k)||formKeys.includes(k)||k==='rename')&&['Гостиная','Кухня'].includes(t.characters))field='room';
    else if(/^home/.test(k)&&t.characters.startsWith('Выберите «'))field='deviceHelp';
    else if(['helpS','helpM','helpV','lost'].includes(k)&&t.characters.includes('«Гостиная»'))field=k+'Text';
    else if(formKeys.includes(k)&&t.characters==='Выбрать'){
      const parent=destInfo(t.parent);if(parent)field=parent.label==='Движение'?'movement':parent.label==='Фон ожидания'?'background':null;
    }
    if(field){t.setBoundVariable('characters',vars[field]);n++;}
  }return n;
}
const outcomes=[];
for(const state of scope){
  const f=index.get(state);
  const clicks=directChildrenOrder(f,btns(f),state);
  const active=clicks.filter(n=>n.type!=='RECTANGLE'||!['Приостановить касанием','Возобновить касанием','Показать действия сеанса','Перемотать по шкале'].includes(destInfo(n).label));
  const textBinds=attachText(f,state);
  const all=[];let num=0;
  for(const n of clicks){const b=destInfo(n);
    const actions=routeActions(state,b.key,b.label);
    all.push([n,[{trigger:{type:'ON_CLICK'},actions}]]);num++;
  }
  const root=[key(27,routeActions(state,backTarget(state),'Назад')),key(77,routeActions(state,'map','Карта'))];
  if(state==='starting'||state==='load'||state==='buffer')root.push({trigger:{type:'AFTER_TIMEOUT',timeout:state==='starting'?1.1:1.7},actions:routeActions(state,state==='starting'?'home0':'video','Готово')});
  if(PLAYING_CLEAN[state])root.push({trigger:{type:'AFTER_TIMEOUT',timeout:PANEL_HIDE_MS/1000},actions:routeActions(state,PLAYING_CLEAN[state],'Продолжается воспроизведение')});
  // P = incoming sender, Enter on PIN is the tester's explicit external event.
  if(/^home/.test(state))root.push(key(80,enabled?[conditional([{condition:eq('pinEnabled',true),actions:[go('pin',.18)]},{actions:[go('load',.12)]}])]:[go('pin',.18)]));
  if(state==='pin')root.push(key(80,routeActions(state,'load','Отправитель ввёл код')));
  if(['rename','renamed','empty','long'].includes(state)){
    for(const [code,to] of [[8,'empty'],[76,'long'],[75,'renamed']])root.push(key(code,routeActions(state,to,'Пример ввода')));
  }
  if(state==='video')root.push(key(67,routeActions(state,'confirm','Изменить настройки в сеансе')));
  const cleanSpec=({
    videoclean:['video','videopause','vback','vforward'],
    videoPauseClean:['videopause','video','vback','vforward'],
    seriesClean:['series','seriesPause','seriesBack','seriesForward'],
    seriesPauseClean:['seriesPause','series','seriesBack','seriesForward'],
    liveClean:['live'],liveUnknownClean:['liveUnknown'],
    unknownVideoClean:['unknownVideo','unknownVideoPause'],
    unknownVideoPauseClean:['unknownVideoPause','unknownVideo'],
    musicclean:['music','paused','musicseek','musicseek'],noartClean:['noart','noartPause','musicseek','musicseek'],
    musicPauseClean:['paused','music'],noartPauseClean:['noartPause','noart'],
    nodacpClean:['nodacp'],mirrorV:['mirrorVC'],mirrorH:['mirrorHC']
  })[state];
  const reserved=new Set();
  function keyboard(code,dest,label){root.push(key(code,routeActions(state,dest,label)));reserved.add(code);}
  if(cleanSpec&&D===0){
    keyboard(13,cleanSpec[1]||cleanSpec[0],cleanSpec[1]?'Воспроизведение':'Показать управление');
    keyboard(38,cleanSpec[0],'Показать управление');keyboard(40,cleanSpec[0],'Показать управление');
    if(cleanSpec[2])keyboard(37,cleanSpec[2],'Назад');if(cleanSpec[3])keyboard(39,cleanSpec[3],'Вперёд');
  }
  if(D===0&&active.length){
    if(enabled){
      const clickable=active.map(n=>{const b=destInfo(n);return routeActions(state,b.key,b.label);});
      if(!reserved.has(13))root.push(key(13,[conditional(active.map((n,i)=>({...(i<active.length-1?{condition:eq('focus',i)}:{}),actions:clickable[i]})))]));
      for(const [code,vec] of [[37,[-1,0]],[39,[1,0]],[38,[0,-1]],[40,[0,1]]]){
        if(reserved.has(code))continue;
        const blocks=[];
        active.forEach((n,i)=>{const j=nearest(active,i,vec);if(i!==j)blocks.push({condition:eq('focus',i),actions:focusSet(j,i)});});
        if(blocks.length)root.push(key(code,[conditional(blocks)]));
      }
      const outer=f.absoluteBoundingBox;
      const newRings=[];
      for(let i=0;i<active.length;i++){
        const target=active[i],b=target.absoluteBoundingBox;
        if(!b||!outer||b.width>=f.width*.94)continue;
        const ringName='Фокус пульта · '+i;
        const existing=f.children.find(n=>n.name===ringName&&n.type==='RECTANGLE'&&n.getPluginData('ppManaged')==='yes');
        const radius=typeof target.cornerRadius==='number'?target.cornerRadius:(target.type==='INSTANCE'?AIRPLAY_KIT.radius.pill:AIRPLAY_KIT.radius.key);
        const style={name:ringName,x:b.x-outer.x,y:b.y-outer.y,width:b.width,height:b.height,
          cornerRadius:Math.min(radius,b.height/2,b.width/2),fills:[],strokes:[figma.util.solidPaint(AIRPLAY_KIT.color.mint)],strokeWeight:4,strokeAlign:'OUTSIDE'};
        if(existing){
          existing.resize(style.width,style.height);existing.x=style.x;existing.y=style.y;existing.cornerRadius=style.cornerRadius;
          existing.fills=style.fills;existing.strokes=style.strokes;existing.strokeWeight=style.strokeWeight;existing.strokeAlign=style.strokeAlign;
          existing.setBoundVariable('visible',vars['focus'+i]);continue;
        }
        const r=$fig.rectangle(style);
        $fig.get(f.id).append(r);newRings.push([r,i]);
      }
      if(newRings.length){await $fig.done();for(const [r,i] of newRings){
        r.node.setPluginData('ppManaged','yes');r.node.setBoundVariable('visible',vars['focus'+i]);
      }}
    }else if(!reserved.has(13)){const b=destInfo(active[0]);root.push(key(13,[go(b.key,.16)]));}
  }
  all.push([f,root]);
  for(const [node,reactions] of all){
    const extra=node.reactions.filter(r=>!generatedTrigger(r.trigger,node===f));
    await node.setReactionsAsync([...extra,...reactions]);
  }
  outcomes.push({key:state,clicks:num,rootTriggers:root.length,textBinds});
}
return {format,variables:enabled,states:outcomes};
}
