/* The editable Figma layouts and the browser prototype share the same screen descriptions. */
const deviceLabels = ['TV', 'Land', 'Port'];
const materials = ['satin','mercury','tide','graphite','bismuth','tungsten'];
const titles = MATERIAL_TITLES;
const images = materials.map(m => '../ambient/art/' + m + '.jpg');
const scene = document.querySelector('#screen');
const mode = document.querySelector('#format');
const menu = document.querySelector('#scenario');
const main = document.querySelector('main');
const params = new URLSearchParams(location.search);
const previewComparison = params.get('compare') === '1';
const directionMenu = document.querySelector('#direction');
if ([...directionMenu.options].some(option => option.value === params.get('direction'))) {
  directionMenu.value = params.get('direction');
}
document.documentElement.dataset.direction = directionMenu.value;
document.documentElement.toggleAttribute('data-comparison', previewComparison);
const cssTokens=document.documentElement.style;
for(const [role,color] of Object.entries(AIRPLAY_KIT.color))cssTokens.setProperty('--'+role,color);
for(const [material,stops] of Object.entries(AIRPLAY_KIT.metal))cssTokens.setProperty('--'+material,'linear-gradient(155deg,'+stops.join(',')+')');
cssTokens.setProperty('--family','"'+AIRPLAY_KIT.type.family+'"');
cssTokens.setProperty('--label-size',AIRPLAY_KIT.type.label+'px');
cssTokens.setProperty('--pill',AIRPLAY_KIT.radius.pill+'px');
cssTokens.setProperty('--focus-time',AIRPLAY_KIT.motion.focus+'ms');
cssTokens.setProperty('--focus-laps',String(AIRPLAY_KIT.motion.focusPasses));
cssTokens.setProperty('--focus-end',AIRPLAY_KIT.motion.focus*AIRPLAY_KIT.motion.focusPasses+'ms');
cssTokens.setProperty('--settle',AIRPLAY_KIT.motion.settle+'ms');
const frames = new Map();
const trackFrames=[new Map(),new Map(),new Map()];
const pausedTrackFrames=[new Map(),new Map(),new Map()];
const musicKeys=['music','musicclean','musicPauseClean','paused','next','previous','musicseek','nodacp','noart','noartPause','noartPauseClean','nodacpClean','noartClean','musicDeclined'];
let trackIndex=0;
let svgInstance=0;
let musicPaused=false;
const figma = {util:{solidPaint: color => ({type:'SOLID',color})},currentPage:{children:[]}};
function plan(kind, props, children = []) {
  return {kind,props:{...props},children,node:{name:props.name,id:props.name},
    set(next){Object.assign(this.props,next);return this},
    image(path){this.props.asset=path;return this}};
}
const builder = {
  text:p=>plan('text',p),rectangle:p=>plan('rect',p),ellipse:p=>plan('ellipse',p),
  autoLayout:(p,c)=>plan('stack',p,c),svg:(svg,p)=>plan('svg',{...p,svg}),
  instance:(style,p)=>plan('button',{...p,style}),done:async()=>{},
  frame(p,c){const v=plan('frame',p,c);if(deviceLabels.includes(p.name.split(' / ')[0]))frames.set(p.name.split(' / ').slice(0,2).join('/'),v);return v}
};
const defaults={room:'Гостиная',material:1,pin:true,background:true,movement:'Как в системе',permission:false};
let prefs={...defaults};try{if(!previewComparison)Object.assign(prefs,JSON.parse(localStorage.getItem('airplay-preview.v1')||'{}'))}catch{}
let draft={...prefs},roomValue=prefs.room;
let permissionOrigin='permission',helpOrigin='home';
let state='home'+prefs.material, format=0, timer=0, source='video';
const positions={film:PLAYER_TIMES.film.initial,series:PLAYER_TIMES.series.initial};
const cleanHud={
  videoclean:'video',seriesClean:'series',unknownVideoClean:'unknownVideo',liveClean:'live',liveUnknownClean:'liveUnknown',
  mirrorV:'mirrorVC',mirrorH:'mirrorHC',musicclean:'music',noartClean:'noart',nodacpClean:'nodacp',
  ...Object.fromEntries(Object.entries(PAUSED_CLEAN).map(([panel,clean])=>[clean,panel]))
};
let panelTimer;
function schedulePanelHide(){
  clearTimeout(panelTimer);
  const clean=PLAYING_CLEAN[state];
  if(clean&&!previewComparison&&!(musicKeys.includes(state)&&musicPaused)){
    panelTimer=setTimeout(()=>show(clean),PANEL_HIDE_MS);
  }
}
const seekSteps={vback:-10,vforward:10,seriesBack:-10,seriesForward:10};
let returnFocus='',seekReturn='video';
function timeFamily(key){
  if(key.startsWith('series'))return 'series';
  return ['video','videoclean','videopause','videoPauseClean','vback','vforward'].includes(key)?'film':null;
}
const folds=['settings','pinOff','bgOff','permGranted'];
const edits=['rename','empty','long','renamed'];
const motions=['Как в системе','Включено','Уменьшено'];
const motionIds=['motion','motionOn','reduced'];
function persist(){try{if(!previewComparison)localStorage.setItem('airplay-preview.v1',JSON.stringify(prefs))}catch{}}
function device(){return mode.value==='auto'?(innerHeight>innerWidth?2:matchMedia('(pointer:coarse)').matches?1:0):Number(mode.value)}
function screenFor(key){const id=deviceLabels[format]+'/'+key;return (musicPaused?pausedTrackFrames:trackFrames)[trackIndex].get(id)||frames.get(id)}
function rgba(c){return typeof c==='string'?c:'rgba('+[c.r,c.g,c.b].map(v=>Math.round(v*255)).join(',')+','+(c.a??1)+')'}
function bg(p){
  const f=p.fills?.[0];if(!f)return '';
  if(f.type==='GRADIENT_LINEAR'){
    const [x,y]=f.gradientTransform?.[0]||[0,1];
    const angle=Math.atan2(x/(p.width||1),-y/(p.height||1))*180/Math.PI;
    return 'linear-gradient('+angle+'deg,'+f.gradientStops.map(s=>rgba(s.color)+' '+s.position*100+'%').join(',')+')';
  }
  return rgba(typeof f.color==='string'?f.color:{...f.color,a:f.opacity??f.color.a??1})
}
function desc(str){return str.replaceAll('«Гостиная»',()=>'«'+prefs.room+'»')}
function reduced(){return prefs.movement===motions[2]||(prefs.movement===motions[0]&&matchMedia('(prefers-reduced-motion: reduce)').matches)}
function applyLayout(el,p,inStack){
  el.className='layer';el.style.position=inStack?'relative':'absolute';
  if(!inStack){el.style.left=(p.x||0)+'px';el.style.top=(p.y||0)+'px'}
  if(p.width!=null)el.style.width=p.width+'px';if(p.height!=null)el.style.height=p.height+'px';
  if(p.cornerRadius)el.style.borderRadius=p.cornerRadius+'px';
  if(p.opacity!=null)el.style.opacity=String(p.opacity);
  const blur=p.effects?.find(effect=>effect.type==='LAYER_BLUR'&&effect.visible!==false);
  if(blur)el.style.filter='blur('+blur.radius+'px)';
  if(p.clipsContent)el.style.overflow='hidden';
  if(p.strokes?.length)el.style.boxShadow='inset 0 0 0 '+(p.strokeWeight||1)+'px '+rgba(p.strokes[0].color);
}
function displayText(text,parent,name){
  if(state==='hidden'&&text==='Музыка продолжает играть'&&musicPaused)return 'Музыка на паузе';
  if(folds.includes(state)&&text==='Выбрать')return parent.includes('Движение')?draft.movement:titles[draft.material];
  if((folds.includes(state)||state.startsWith('home'))&&['Гостиная','Кухня'].includes(text))return prefs.room;
  const family=timeFamily(state);
  if(family&&name==='Время у бегунка')return clockTime(positions[family]);
  if(family&&name==='Оставшееся время')return '−'+clockTime(PLAYER_TIMES[family].duration-positions[family]);
  return desc(text);
}
function draw(v,inStack=false,parent=''){
  const p=v.props,name=p.name||'', action=name.startsWith('→ ')?name.slice(2).split(' | '):null;
  const el=document.createElement(v.kind==='button'?'button':'div');applyLayout(el,p,inStack);
  markDesignLayer(el,v);
  if(name==='Обложка')el.dataset.cover='true';
  if(v.kind==='button'){el.textContent=p.props.Label;el.classList.add('action-key');if(p.style)el.classList.add('primary')}
  else if(v.kind==='text'){
    el.classList.add('label');Object.assign(el.style,{fontSize:p.fontSize+'px',color:bg(p),fontWeight:p.fontName?.style==='Regular'?'400':'500',textAlign:(p.textAlignHorizontal||'LEFT').toLowerCase()});
    el.textContent=displayText(p.characters,parent,name);
    if(name==='Ошибка имени'){el.id='room-error';el.setAttribute('role','alert')}
    if(el.textContent!==p.characters&&(parent==='Карточка приёмника'||parent.endsWith(' | Имя в AirPlay')||['Название приёмника','Подключение через AirPlay'].includes(name)))el.dataset.fitRoom='true';
  }
  else if(v.kind==='svg'){
    const prefix='s'+(++svgInstance)+'-';
    el.innerHTML=p.svg.replace(/id="([^"]+)"/g,(_,id)=>'id="'+prefix+id+'"').replace(/url\(#([^)]*)\)/g,(_,id)=>'url(#'+prefix+id+')');
    if(name==='Индикатор')el.classList.add('indicator')
  }
  else if(v.kind==='stack'){Object.assign(el.style,{display:'flex',flexDirection:p.layoutMode==='HORIZONTAL'?'row':'column',alignItems:p.counterAxisAlignItems==='CENTER'?'center':'flex-start',gap:p.itemSpacing+'px'})}
  else{el.style.background=bg(p);if(v.kind==='ellipse')el.style.borderRadius='50%'}
  if(p.asset){
    const blurred=name==='Рассеянный цвет обложки';
    const asset=blurred?'../assets/blur-'+p.asset.split('/').pop().split('.')[0]+'.jpg':p.asset;
    Object.assign(el.style,{backgroundImage:'url("'+asset+'")',backgroundSize:'cover',backgroundPosition:'center'});
    if(blurred)el.style.filter='none';
  }
  if(p.asset&&state.startsWith('gallery')&&parent.startsWith('→ '+state+' | ')){
    const live=document.createElement('iframe');live.tabIndex=-1;live.title='Движение выбранного фона';
    live.src='../ambient/index.html?clean=1&surface='+materials[Number(state.slice(-1))]+(reduced()||previewComparison?'&phase=0':'');
    el.append(live);
  }
  const family=timeFamily(state);
  if(family&&['Позиция','Бегунок','Время у бегунка'].includes(name)){
    const bar=screenFor(state).children.find(c=>c.props.name==='Длительность')?.props;
    if(bar){
      const amount=bar.width*positions[family]/PLAYER_TIMES[family].duration;
      if(name==='Позиция')el.style.width=amount+'px';
      else el.style.left=Math.max(bar.x,Math.min(bar.x+bar.width-p.width,bar.x+amount-p.width/2))+'px';
    }
  }
  if(name.startsWith('Переключатель')&&folds.includes(state)){
    const on=parent.includes('Запрашивать код')?draft.pin:draft.background;
    el.style.background=on?'var(--selected)':'var(--satin)';
    for(const k of v.children){const knob=draw(k);if(k.props.name==='Бегунок'){knob.style.left=(on?p.width-k.props.width-6:6)+'px';knob.style.background=on?'var(--darkText)':'var(--silver)'}el.append(knob)}
  }
  else for(const c of v.children)el.append(draw(c,v.kind==='stack',name));
  if(edits.includes(state)&&action?.[0]==='renamed'){
    el.replaceChildren();const input=document.createElement('input');input.className='room';input.value=roomValue;input.placeholder='Например, Гостиная';input.setAttribute('aria-label','Имя в AirPlay');
    if(state==='empty'||state==='long'){input.setAttribute('aria-invalid','true');input.setAttribute('aria-describedby','room-error')}
    input.style.cssText+=';padding:24px 30px;font:500 40px/1.2 inherit;font-family:inherit;font-size:40px;height:100%';input.oninput=()=>{roomValue=input.value};input.onkeydown=e=>{if(e.key==='Enter'){e.stopPropagation();route('homeName','Сохранить')}};el.append(input);
  }else if(action){el.classList.add('pressable');el.tabIndex=0;el.setAttribute('role','button');el.setAttribute('aria-label',action[1]);el.dataset.dest=action[0];el.onclick=()=>route(action[0],action[1])}
  if(action&&folds.includes(state)&&['Запрашивать код','Принимать в фоне'].includes(action[1])){
    el.setAttribute('role','switch');el.setAttribute('aria-checked',String(action[1]==='Запрашивать код'?draft.pin:draft.background));
  }
  if(action&&((state.startsWith('gallery')&&action[0].startsWith('gallery'))||(motionIds.includes(state)&&motionIds.includes(action[0]))))el.setAttribute('aria-pressed',String(state===action[0]));
  if(action?.[1]==='Перемотать по шкале'){
    const duration=PLAYER_TIMES[family].duration;
    el.setAttribute('role','slider');el.setAttribute('aria-valuemin','0');el.setAttribute('aria-valuemax',String(duration));el.setAttribute('aria-valuenow',String(positions[family]));
    el.setAttribute('aria-valuetext',clockTime(positions[family])+' из '+clockTime(duration));
    const commit=e=>{const b=el.getBoundingClientRect();positions[family]=Math.round(Math.max(0,Math.min(1,(e.clientX-b.left)/b.width))*duration);returnFocus=action[1];show(state)};
    el.onclick=e=>{if(e.detail)commit(e)};
    el.style.touchAction='none';el.onpointerdown=e=>el.setPointerCapture(e.pointerId);
    el.onpointerup=commit;
  }
  if(action&&(v.kind==='button'||v.kind==='frame'))el.dataset.sheen='';
  return el;
}
function fit(){if(!screenFor(state))return;const {width:w,height:h}=screenFor(state).props;const s=Math.min(main.clientWidth/w,main.clientHeight/h);scene.style.cssText+=';width:'+w+'px;height:'+h+'px;transform:translate(-50%,-50%) scale('+s+');transform-origin:center';}
function sizeRoomLabels(){
  for(const el of scene.querySelectorAll('[data-fit-room]')){
    const next=el.nextElementSibling;
    const available=(next&&next.offsetTop>el.offsetTop?next.offsetTop:el.parentElement.clientHeight)-el.offsetTop-6;
    let lo=16,hi=parseInt(el.style.fontSize,10);
    while(lo<hi){const mid=Math.ceil((lo+hi)/2);el.style.fontSize=mid+'px';if(el.offsetHeight<=available)lo=mid;else hi=mid-1}
    el.style.fontSize=lo+'px';
  }
}
function focusTargets(){
  return [...scene.querySelectorAll('.pressable')].filter(el=>!['Возобновить касанием','Приостановить касанием','Показать действия сеанса'].includes(el.ariaLabel));
}
function drawFocusRim(key, still=false){
  scene.querySelector('.focus-ring')?.remove();
  if(!key||!key.matches('[data-sheen],[role=slider]'))return;
  const stroke=4;
  const root=scene.getBoundingClientRect(),scale=root.width/scene.clientWidth,box=key.getBoundingClientRect();
  if(!scale||!box.width||!box.height)return;
  const width=box.width/scale,height=box.height/scale;
  const radius=Math.min(width/2,height/2,parseFloat(getComputedStyle(key).borderRadius)||0);
  const ns='http://www.w3.org/2000/svg',ring=document.createElementNS(ns,'svg');
  ring.setAttribute('class','focus-ring');ring.setAttribute('aria-hidden','true');
  Object.assign(ring.style,{width:(width+2*stroke)+'px',height:(height+2*stroke)+'px'});
  // SVG centers its stroke. Move the path out by half its width so the inner edge touches the button.
  const geometry='x="'+stroke/2+'" y="'+stroke/2+'" width="'+(width+stroke)+'" height="'+(height+stroke)+'" rx="'+(radius+stroke/2)+'"';
  const lightMotion=(still||reduced())?'':'<animate attributeName="azimuth" begin="indefinite" from="225" to="585" dur="'+AIRPLAY_KIT.motion.focus+'ms" repeatCount="'+AIRPLAY_KIT.motion.focusPasses+'" fill="freeze"/>';
  // A blurred height field supplies a rounded bevel. Only the studio light changes
  // direction; the silhouette, contact edge and environment reflection stay put.
  ring.innerHTML=`<defs>
    <linearGradient id="rim-env" x1="0" y1="0" x2="1" y2=".8">
      <stop stop-color="#374648"/><stop offset=".15" stop-color="#c3cfcf"/>
      <stop offset=".32" stop-color="#838f91"/><stop offset=".47" stop-color="#465456"/>
      <stop offset=".69" stop-color="#d1d8d5"/><stop offset=".84" stop-color="#79898d"/>
      <stop offset="1" stop-color="#cbd3cf"/>
    </linearGradient>
    <filter id="rim-light" x="-3%" y="-8%" width="106%" height="116%" color-interpolation-filters="sRGB">
      <feGaussianBlur in="SourceAlpha" stdDeviation="1.05" result="profile"/>
      <feSpecularLighting in="profile" surfaceScale="3.5" specularConstant="1.25" specularExponent="14" lighting-color="#f5ffff">
        <feDistantLight azimuth="225" elevation="41">${lightMotion}</feDistantLight>
      </feSpecularLighting>
      <feComposite in2="SourceAlpha" operator="in"/>
      <feComposite in2="SourceGraphic" operator="arithmetic" k2="1" k3="1"/>
    </filter></defs>
    <g class="liquid-ring"><rect ${geometry} stroke="#586466"/>
      <rect ${geometry} stroke-width="3.25" stroke="url(#rim-env)" filter="url(#rim-light)"/>
    </g><rect class="mint-ring" ${geometry}/>`;
  ring.classList.toggle('still',still);
  key.classList.add('ring-target');scene.append(ring);
  ring.querySelector('animate')?.beginElement();
  const entering=key.getAnimations().filter(a=>a.effect.getKeyframes().some(k=>k.transform&&k.transform!=='none'));
  function align(){
    if(!ring.isConnected)return;
    const rect=key.getBoundingClientRect(),parent=scene.getBoundingClientRect(),s=parent.width/scene.clientWidth;
    ring.style.left=( (rect.left-parent.left)/s-stroke)+'px';ring.style.top=((rect.top-parent.top)/s-stroke)+'px';
    if(entering.some(a=>a.playState==='running'))requestAnimationFrame(align);
  }
  align();
}
scene.addEventListener('focusin',e=>{
  if(format===0||e.target.matches(':focus-visible'))drawFocusRim(e.target.closest('[data-sheen],[role=slider]'));
});
scene.addEventListener('focusout',e=>{e.target.classList.remove('ring-target');scene.querySelector('.focus-ring')?.remove()});
document.fonts?.addEventListener('loadingdone',()=>{
  if(!screenFor(state))return;
  composeDirection(scene,state,format);sizeRoomLabels();
  if(previewComparison){drawFocusRim(scene.querySelector('.comparison-focus'),true);return}
  const key=document.activeElement;
  if(scene.contains(key)&&key.classList.contains('ring-target')){
    key.dispatchEvent(new FocusEvent('focusin',{bubbles:true}));
  }
});
matchMedia('(prefers-reduced-motion: reduce)').addEventListener('change',()=>{scene.dataset.quiet=String(reduced())});

// The reflection outlives a replaced button, so navigation never has to wait for it.
function pressReflection(key){
  main.querySelector('.press-reflection')?.remove();
  const box=key.getBoundingClientRect(),bounds=main.getBoundingClientRect();
  const wrap=document.createElement('div'),band=document.createElement('div');
  wrap.className='press-reflection';wrap.setAttribute('aria-hidden','true');
  const scale=box.width/key.offsetWidth;
  Object.assign(wrap.style,{left:(box.left-bounds.left)+'px',top:(box.top-bounds.top)+'px',width:box.width+'px',height:box.height+'px',borderRadius:(parseFloat(getComputedStyle(key).borderRadius)||0)*scale+'px'});
  wrap.append(band);main.append(wrap);
  const quiet=reduced();
  const frames=quiet?[{opacity:.28},{opacity:0}]:[{transform:'translateX(-100%)',opacity:.5},{transform:'translateX(0%)',opacity:.95,offset:.48},{transform:'translateX(100%)',opacity:.25}];
  band.animate(frames,{duration:quiet?AIRPLAY_KIT.motion.reduced:AIRPLAY_KIT.motion.press,easing:'ease-in-out'}).onfinish=()=>wrap.remove();
}
scene.addEventListener('click',e=>{const key=e.target.closest('[data-sheen]');if(key&&!(e.detail&&tapSurface(key)))pressReflection(key)},true);

function playerKind(k){
  if(musicKeys.includes(k))return 'music';
  if(timeFamily(k)||k.startsWith('unknownVideo'))return 'video';
  return null;
}
const pausedVideo={
  video:'videopause',videopause:'video',videoclean:'videopause',videoPauseClean:'video',
  series:'seriesPause',seriesPause:'series',seriesClean:'seriesPause',seriesPauseClean:'series',
  unknownVideo:'unknownVideoPause',unknownVideoPause:'unknownVideo',
  unknownVideoClean:'unknownVideoPause',unknownVideoPauseClean:'unknownVideo'
};
function feedback(symbol,side=0){
  scene.querySelector('.player-feedback')?.remove();
  const el=document.createElement('div');
  el.className='player-feedback';
  el.style.left=(side<0?21:side>0?79:50)+'%';
  el.setAttribute('role','status');
  if(symbol==='pause'||symbol==='play'){
    el.setAttribute('aria-label',symbol==='pause'?'На паузе':'Воспроизведение');
    const shape=symbol==='pause'?'<rect x="7" y="5" width="4" height="18" rx="1.6"/><rect x="17" y="5" width="4" height="18" rx="1.6"/>':'<path d="M8 5.5Q8 3.9 9.5 4.8L23 13Q24.5 14 23 15L9.5 23.2Q8 24.1 8 22.5Z"/>';
    el.innerHTML='<svg width="68" height="68" viewBox="0 0 28 28" fill="currentColor" aria-hidden="true">'+shape+'</svg>';
  }else el.textContent=symbol;
  scene.append(el);
  const quiet=reduced();
  const poses=quiet?[{opacity:1},{opacity:0}]:[
    {opacity:0,scale:'1.32',offset:0},{opacity:1,scale:'1',offset:.35},
    {opacity:1,scale:'.98',offset:.52},{opacity:0,scale:'.94',offset:1}
  ];
  el.animate(poses,{duration:quiet?AIRPLAY_KIT.motion.reduced:AIRPLAY_KIT.motion.playback,easing:'ease-in-out',fill:'forwards'}).onfinish=()=>el.remove();
}
function togglePlayback(){
  if(state.startsWith('nodacp')||state.startsWith('live')||state.startsWith('mirror')){
    if(cleanHud[state])show(cleanHud[state]);else schedulePanelHide();
    return;
  }
  if(state==='musicDeclined'){show('musicDeclined');return}
  if(playerKind(state)==='music'){
    musicPaused=!musicPaused;
    const noArt=state.startsWith('noart');
    show(musicPaused?(noArt?'noartPause':'paused'):(noArt?'noart':'music'));
    feedback(musicPaused?'pause':'play');
    return;
  }
  const key=state in seekSteps?seekReturn:state;
  const dest=pausedVideo[key];
  if(dest){show(dest);feedback(/pause/i.test(dest)?'pause':'play')}
}
function skipMedia(direction,origin){
  const family=timeFamily(state);
  if(family){
    const before=positions[family];
    positions[family]=Math.min(PLAYER_TIMES[family].duration,Math.max(0,before+10*direction));
    show(state in seekSteps?seekReturn:state);
    const distance=Math.abs(positions[family]-(origin??before));
    feedback(distance?(direction<0?'−':'+')+distance+' с':direction<0?'Начало':'Конец',direction);
  }else if(playerKind(state)==='music'&&!state.startsWith('nodacp')){
    // DACP exposes a directional scan command, not an absolute time offset.
    feedback(direction<0?'Назад':'Вперёд',direction);
  }
}

const tapWindow=300;
let tapRun=null,tapTimer=0,touchStart=null;
function clearTap(){clearTimeout(tapTimer);tapRun=null}
function tapSurface(target){
  if(!format||(!playerKind(state)&&!state.startsWith('live')&&!state.startsWith('mirror')))return false;
  const action=target.closest('.pressable');
  return !action||['Приостановить касанием','Возобновить касанием','Показать действия сеанса'].includes(action.ariaLabel)||
    !!(musicKeys.includes(state)&&action.querySelector('[data-cover]'));
}
function surfaceTap(x,y,started,ended,cover){
  const b=scene.getBoundingClientRect(),fraction=(x-b.left)/b.width;
  const seekable=timeFamily(state)||(playerKind(state)==='music'&&!state.startsWith('nodacp')&&state!=='musicDeclined');
  const side=seekable?(fraction<1/3?-1:fraction>2/3?1:0):0;
  if(!side){clearTap();if(cover)pressReflection(cover);togglePlayback();return}
  const last=tapRun;
  const repeats=last&&last.side===side&&started-last.time<=tapWindow&&Math.hypot(last.x-x,last.y-y)<48;
  clearTap();
  if(!repeats&&last?.count===1)togglePlayback();
  const count=repeats?last.count+1:1;
  const origin=repeats?last.origin:positions[timeFamily(state)];
  if(count>=2)skipMedia(side,origin);
  tapRun={side,time:ended,x,y,count,origin};
  tapTimer=setTimeout(()=>{clearTap();if(count===1){if(cover?.isConnected)pressReflection(cover);togglePlayback()}},tapWindow);
}
scene.addEventListener('pointerdown',e=>{
  if(e.isPrimary&&e.button===0)schedulePanelHide();
  if(!e.isPrimary||e.button!==0||!tapSurface(e.target)){clearTap();touchStart=null;return}
  clearTimeout(tapTimer);
  touchStart={id:e.pointerId,x:e.clientX,y:e.clientY,time:e.timeStamp,state};
},true);
scene.addEventListener('pointermove',e=>{
  if(touchStart?.id===e.pointerId&&Math.hypot(e.clientX-touchStart.x,e.clientY-touchStart.y)>16){touchStart=null;clearTap()}
},true);
scene.addEventListener('pointercancel',()=>{touchStart=null;clearTap()});
scene.addEventListener('pointerup',e=>{
  const start=touchStart;touchStart=null;
  if(start?.id!==e.pointerId||start.state!==state||!tapSurface(e.target))return;
  const key=e.target.closest('[data-sheen]');
  surfaceTap(e.clientX,e.clientY,start.time,e.timeStamp,key?.querySelector('[data-cover]')?key:null);
},true);
scene.addEventListener('click',e=>{
  if(e.detail&&tapSurface(e.target)){e.preventDefault();e.stopImmediatePropagation()}
},true);
document.addEventListener('visibilitychange',()=>{if(document.hidden){touchStart=null;clearTap()}});

function show(k){
  if(!screenFor(k))return;
  const old=state;
  clearTap();touchStart=null;
  clearTimeout(timer);state=k;scene.replaceChildren();scene.className=format===0?'remote':'';
  syncPlayerHistory();
  const home=k.startsWith('home'), surface=home?(k==='homeName'?prefs.material:Number(k.slice(4))):prefs.material;
  scene.dataset.quiet=String(reduced());
  const root=screenFor(k);
  if(home){
    const plate=document.createElement('iframe');plate.src='../ambient/index.html?surface='+materials[surface]+'&clean=1'+(reduced()||previewComparison?'&phase=0':'');plate.title='Анимированный материал';plate.tabIndex=-1;plate.style.cssText='position:absolute;inset:0';
    const scrim=document.createElement('div');scrim.style.cssText='position:absolute;inset:0;pointer-events:none;background:'+(format===2?'linear-gradient(0deg,rgba(4,10,12,.96),rgba(4,10,12,.9) 43%,rgba(4,10,12,.12) 83%)':'linear-gradient(90deg,rgba(4,10,12,.97),rgba(4,10,12,.89) 32%,rgba(4,10,12,.12) 74%)');
    scrim.className='home-scrim';scene.append(plate,scrim);
  }
  for(const child of root.children){if(home&&(child.props.asset||/затемнение|защита|scrim/i.test(child.props.name)))continue;scene.append(draw(child))}
  composeDirection(scene,k,format);
  menu.value=k;document.querySelector('#incoming').textContent=k==='pin'?'Подтвердить ввод кода':'Подключить iPhone';fit();sizeRoomLabels();
  if(!previewComparison&&old!==k&&scene.animate&&!(playerKind(old)&&playerKind(old)===playerKind(k))){
    const quiet=reduced(),enteringSettings=folds.includes(k)&&!folds.includes(old);
    const duration=quiet?80:enteringSettings?220:k==='pin'?180:k==='musicclean'||k==='music'?240:old==='buffer'||old==='load'?120:k.startsWith('home')?200:150;
    for(const el of scene.children){
      if(el.tagName==='IFRAME')continue;
      const distance=enteringSettings&&!quiet?(format===2?'translateY(16px)':'translateX(16px)'):'none';
      const opacity=el.style.opacity?Number(el.style.opacity):1;
      el.animate([{opacity:opacity*.08,transform:distance},{opacity,transform:'none'}],{duration,easing:'cubic-bezier(.2,.72,.22,1)'});
    }
  }
  const compareParams = new URLSearchParams({format:String(format), scene:k, view:'all'});
  document.querySelector('#compare-link').href='compare.html?'+compareParams;
  if(format===0){
    const actions=focusTargets();
    const selected=k.startsWith('gallery')?titles[Number(k.slice(7))]:motions[motionIds.indexOf(k)];
    const primary=actions.find(a=>a.ariaLabel===returnFocus)||actions.find(a=>selected&&a.ariaLabel===selected)||actions.find(a=>['Пауза','Продолжить','Как подключиться','Имя в AirPlay'].includes(a.ariaLabel))||actions[0];
    returnFocus='';
    if(previewComparison&&primary){primary.classList.add('comparison-focus');drawFocusRim(primary,true)}
    else if(!previewComparison&&edits.includes(k))scene.querySelector('.room').focus({preventScroll:true});
    else if(!previewComparison&&primary)primary.focus({preventScroll:true});
    else if(!previewComparison&&cleanHud[k]){scene.tabIndex=-1;scene.focus({preventScroll:true})}
  }
  schedulePanelHide();
  if(previewComparison)return;
  if(['starting','load','buffer'].includes(k))timer=setTimeout(()=>show(k==='starting'?'home'+prefs.material:'video'),1650);
  if(k in seekSteps||k==='musicseek')timer=setTimeout(()=>show(k==='musicseek'?'music':seekReturn),1000);
}
function route(dest,label){
  const old=state;
  if(dest==='sys')permissionOrigin=old;
  if(dest==='help'&&(folds.includes(old)||old.startsWith('home')))helpOrigin=folds.includes(old)?'settings':'home';
  if(old==='help'&&dest==='home0'&&helpOrigin==='settings')dest='settings';
  if(old==='sys'&&label==='Назад')dest=permissionOrigin;
  if(musicKeys.includes(old)){
    if(dest==='next'||dest==='previous'){
      trackIndex=(trackIndex+(dest==='next'?1:trackFrames.length-1))%trackFrames.length;
      musicPaused=false;
    }
    if(['Пауза','Продолжить','Приостановить касанием','Возобновить касанием'].includes(label))return togglePlayback();
  }
  if(playerKind(old)==='video'&&['Пауза','Продолжить','Приостановить касанием','Возобновить касанием'].includes(label))return togglePlayback();
  if(dest==='settings'&&!folds.includes(old)&&!edits.includes(old)&&!old.startsWith('gallery')&&!motionIds.includes(old)&&!['sys','help'].includes(old)){draft={...prefs}}
  if(label==='Запрашивать код'){draft.pin=!draft.pin;returnFocus=label}
  if(label==='Принимать в фоне'){draft.background=!draft.background;returnFocus=label}
  if(label==='Фон ожидания')dest='gallery'+draft.material;
  if(label==='Движение')dest=motionIds[motions.indexOf(draft.movement)];
  if(dest==='rename')roomValue=draft.room;
  if(old==='sys'&&label==='Разрешить'){prefs.permission=true;draft.permission=true;persist();dest=permissionOrigin==='permission'?'starting':'permGranted'}
  if(edits.includes(old)&&label==='Сохранить'){
    const name=roomValue.trim();if(!name)return show('empty');if(new TextEncoder().encode(name).length>60)return show('long');
    draft.room=name;prefs.room=name;persist();return show('home'+prefs.material);
  }
  if(old.startsWith('gallery')&&label==='Сохранить'){prefs.material=Number(old.slice(-1));draft.material=prefs.material;persist()}
  if(motionIds.includes(old)&&label==='Сохранить'){prefs.movement=motions[motionIds.indexOf(old)];draft.movement=prefs.movement;persist()}
  if(folds.includes(old)&&label==='Сохранить'){prefs={...draft};persist();dest='home'+prefs.material}
  if(folds.includes(old)&&label==='Отмена'){draft={...prefs};dest='home'+prefs.material}
  if(dest==='home0'&&!(old.startsWith('gallery')&&label==='Сохранить'))dest='home'+prefs.material;
  if(dest in seekSteps){
    const family=timeFamily(dest),paused=/pause/i.test(old);
    if(!(old in seekSteps))seekReturn=paused?(family==='series'?'seriesPause':'videopause'):(family==='series'?'series':'video');
    positions[family]=Math.max(0,Math.min(PLAYER_TIMES[family].duration,positions[family]+seekSteps[dest]));
  }
  if(dest==='music'||dest==='musicclean')source='music';if(dest==='video'||dest==='videoclean')source='video';
  if(dest==='home'+prefs.material&&folds.includes(old))returnFocus='Настройки';
  if(dest.startsWith('home')&&musicKeys.includes(old))musicPaused=false;
  show(dest);
}
function inPlayer(k){return Boolean(MEDIA_BACK_CLEAN[k]||cleanHud[k]||['load','buffer','videoerror','streamTimeout','lost','hidden'].includes(k))}
// One same-document entry lets browser/Android Back dismiss the overlay before leaving the receiver.
let removingGuard=false;
function syncPlayerHistory(){
  if(previewComparison)return;
  try{
    if(inPlayer(state)&&!history.state?.paperplanePlayer&&!removingGuard)history.pushState({paperplanePlayer:true},'');
    else if(!inPlayer(state)&&history.state?.paperplanePlayer&&!removingGuard){removingGuard=true;history.back()}
  }catch{/* Some local-file viewers do not support the History API. Keyboard Back is still available. */}
}
window.addEventListener('popstate',()=>{
  if(removingGuard){removingGuard=false;syncPlayerHistory();return}
  if(inPlayer(state))back();
});
function back(){
  if(inPlayer(state)){
    const visible=state in seekSteps?seekReturn:state;
    const clean=MEDIA_BACK_CLEAN[visible];
    if(clean)return show(clean);
    musicPaused=false;trackIndex=0;seekReturn='video';
    return show('home'+prefs.material);
  }
  if(folds.includes(state)){returnFocus='Настройки';draft={...prefs};return show('home'+prefs.material)}
  if(state==='map')return show('home'+prefs.material);
  if(state==='sys')return show(permissionOrigin);
  if(state==='permission'||state==='starting')return show('off');
  if(state==='help'&&helpOrigin==='settings'){returnFocus='Как подключиться';return show('settings')}
  if(edits.includes(state)||motionIds.includes(state)||state.startsWith('gallery'))return show('settings');
  if(['helpVolume','helpBackground','helpPlayback','helpPhotos'].includes(state))return show('capabilities');
  if(state==='capabilities'||state.startsWith('help')&&state!=='help')return show('help');
  show(state.startsWith('home')?'map':'home'+prefs.material);
}
function incoming(){if(state==='pin')return show(source==='music'?'music':'load');show(prefs.pin?'pin':(source==='music'?'music':'load'))}
function moveFocus(key){const a=focusTargets(),from=document.activeElement;if(!a.includes(from))return a[0]?.focus();const box=n=>{let b=n.getBoundingClientRect();return [b.x+b.width/2,b.y+b.height/2]};const [x,y]=box(from),dx=key==='ArrowRight'?1:key==='ArrowLeft'?-1:0,dy=key==='ArrowDown'?1:key==='ArrowUp'?-1:0;
  const ordered=a.map(n=>{const [xx,yy]=box(n),tx=xx-x,ty=yy-y,p=dx*tx+dy*ty,q=Math.abs(dx*ty-dy*tx);return {n,s:p>1&&q<p*2?p+q*4:Infinity}}).sort((a,b)=>a.s-b.s);if(ordered[0]?.s<Infinity)ordered[0].n.focus({preventScroll:true})}
document.addEventListener('keydown',e=>{
 if(inPlayer(state)&&['Escape','BrowserBack','GoBack','Backspace'].includes(e.key)&&!e.target.matches('input')){e.preventDefault();if(!e.repeat)back();return}
 if(e.target.matches('input.room')&&['Escape','ArrowDown'].includes(e.key)){
   e.preventDefault();if(e.key==='Escape')back();else focusTargets()[0]?.focus();return;
 }
 if(e.target.matches('input,select')||e.target.closest('header')&&e.key!=='Escape')return;
 if(e.key==='Escape'||e.key==='Backspace'){e.preventDefault();if(!e.repeat)back();return}
 if(e.key.toLowerCase()==='m')return show('map');if(e.key.toLowerCase()==='p')return incoming();
 if(e.key==='MediaPlayPause'||(format===0&&['Enter',' '].includes(e.key)&&cleanHud[state])){e.preventDefault();if(!e.repeat)togglePlayback();return}
 if(['MediaRewind','MediaFastForward'].includes(e.key)){e.preventDefault();skipMedia(e.key==='MediaRewind'?-1:1);return}
 if(e.key.startsWith('Arrow')){
   e.preventDefault();const lateral=e.key==='ArrowLeft'||e.key==='ArrowRight',family=timeFamily(state);
   if(lateral&&family&&(cleanHud[state]||state in seekSteps||document.activeElement?.getAttribute('role')==='slider')){
     const delta=e.key==='ArrowLeft'?-10:10;
     if(document.activeElement?.getAttribute('role')==='slider'){positions[family]=Math.min(PLAYER_TIMES[family].duration,Math.max(0,positions[family]+delta));returnFocus='Перемотать по шкале';return show(state)}
     return route(family==='series'?(delta<0?'seriesBack':'seriesForward'):(delta<0?'vback':'vforward'),'');
   }
   if(lateral&&['musicclean','noartClean'].includes(state))return skipMedia(e.key==='ArrowLeft'?-1:1);
   if(!lateral&&cleanHud[state])return show(cleanHud[state]);
   schedulePanelHide();
   moveFocus(e.key);
 }
 if(['Enter',' '].includes(e.key)&&!e.repeat){e.preventDefault();if(document.activeElement?.classList.contains('pressable'))document.activeElement.click();else scene.querySelector('.pressable')?.click()}
});
mode.onchange=()=>{format=device();show(state)};
directionMenu.onchange=()=>{
  document.documentElement.dataset.direction=directionMenu.value;
  show(state);
};
function enterScenario(key){
  trackIndex=key==='next'?1:key==='previous'?2:0;
  musicPaused=musicKeys.includes(key)&&(key==='paused'||/pause/i.test(key));
  const family=timeFamily(key);if(family){positions[family]=PLAYER_TIMES[family].initial+(seekSteps[key]||0);seekReturn=family==='series'?'series':'video'}
  if(edits.includes(key))roomValue=({empty:'',long:'Гостиная на солнечной стороне дома',renamed:'Кухня'})[key]??prefs.room;
  if(folds.includes(key))draft={...prefs,pin:key==='pinOff'?false:prefs.pin,background:key==='bgOff'?false:prefs.background,permission:key==='permGranted'||prefs.permission};
  if(key==='sys')permissionOrigin='permission';
  if(key==='help')helpOrigin='home';
  if(previewComparison){
    prefs.room=key==='homeName'?'Кухня':defaults.room;
    roomValue=({empty:'',long:'Гостиная на солнечной стороне дома',renamed:'Кухня'})[key]??prefs.room;
    draft={...prefs,pin:key!=='pinOff',background:key!=='bgOff',permission:key==='permGranted'};
  }
  show(key);
}
menu.onchange=()=>enterScenario(menu.value);
document.querySelector('#kit').onclick=()=>enterScenario('kit');
document.querySelector('#incoming').onclick=incoming;
document.querySelector('#full').onclick=()=>document.fullscreenElement?document.exitFullscreen():document.documentElement.requestFullscreen?.();
new ResizeObserver(()=>{if(!frames.size)return;const next=device();if(format!==next){format=next;show(state)}else fit()}).observe(main);
(async()=>{for(let d=0;d<3;d++){
   await buildScreens(d,[],images,'../assets/fjord.png',[0,1],builder);
   for(const paused of [false,true])for(const [variant,cache] of (paused?pausedTrackFrames:trackFrames).entries()){
     const scoped={...builder,frame(p,children){const node=plan('frame',p,children);if(p.name.startsWith(deviceLabels[d]+' / '))cache.set(p.name.split(' / ').slice(0,2).join('/'),node);return node}};
     await buildScreens(d,musicKeys,images,'../assets/fjord.png',[0,1],scoped,false,variant,paused);
   }
 }
 for(const [key,v] of frames)if(key.startsWith('TV/')){const opt=document.createElement('option');opt.value=key.split('/')[1];opt.textContent=v.props.name.split(' / ')[2];menu.append(opt)}
 if(['0','1','2'].includes(params.get('format')))mode.value=params.get('format');format=device();enterScenario(screenFor(params.get('scene'))?params.get('scene'):state);document.body.dataset.ready=String(frames.size);
})().catch(e=>{console.error(e);scene.textContent=e.message});
