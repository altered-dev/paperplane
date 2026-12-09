'use strict';
const videoScenes=[["loading","Загрузка до первого кадра"],["clean","Плеер"],["play","С названием и перемоткой"],["pause","С названием и перемоткой · пауза"],["buffer","Буферизация"],["seek","Перемотка +10 с"],["back","Перемотка −10 с"],["ended","Просмотр завершён"],["series","С названием и переключением"],["next","После переключения"],["untitled","Без названия · с переключением"],["live","Без команд и времени · эфир"],["custom","Свои свойства трансляции"],["unknown","Длительность неизвестна"],["http","Источник отклонил запрос"],["network","Нет связи с источником"],["timeout","Источник не ответил"],["address","Неподдерживаемый адрес"],["playlist","Некорректный плейлист"],["format","Неподдерживаемый формат"],["protected","Защищённое видео"],["error","Ошибка воспроизведения"]];
const videoErrors={"http":"Источник отклонил запрос видео (HTTP 400)","network":"Не удалось подключиться к источнику видео","timeout":"Источник видео не ответил вовремя","address":"Неподдерживаемый адрес видео","playlist":"Источник передал некорректный плейлист видео","format":"Формат плейлиста не поддерживается","protected":"Источник запретил воспроизведение защищённого видео на этом устройстве","error":"Не удалось воспроизвести видео"};
const videoGlyphs={"skip_next":"M660-280v-400q0-17 11.5-28.5T700-720q17 0 28.5 11.5T740-680v400q0 17-11.5 28.5T700-240q-17 0-28.5-11.5T660-280Zm-440-35v-330q0-18 12-29t28-11q5 0 11 1t11 5l248 166q9 6 13.5 14.5T548-480q0 10-4.5 18.5T530-447L282-281q-5 4-11 5t-11 1q-16 0-28-11t-12-29Zm80-165Zm0 90 136-90-136-90v180Z","skip_previous":"M220-280v-400q0-17 11.5-28.5T260-720q17 0 28.5 11.5T300-680v400q0 17-11.5 28.5T260-240q-17 0-28.5-11.5T220-280Zm458-1L430-447q-9-6-13.5-14.5T412-480q0-10 4.5-18.5T430-513l248-166q5-4 11-5t11-1q16 0 28 11t12 29v330q0 18-12 29t-28 11q-5 0-11-1t-11-5Zm-18-199Zm0 90v-180l-136 90 136 90Z","pause":"M600-200q-33 0-56.5-23.5T520-280v-400q0-33 23.5-56.5T600-760h80q33 0 56.5 23.5T760-680v400q0 33-23.5 56.5T680-200h-80Zm-320 0q-33 0-56.5-23.5T200-280v-400q0-33 23.5-56.5T280-760h80q33 0 56.5 23.5T440-680v400q0 33-23.5 56.5T360-200h-80Zm320-80h80v-400h-80v400Zm-320 0h80v-400h-80v400Zm0-400v400-400Zm320 0v400-400Z","fast_forward":"M100-315v-330q0-18 12-29t28-11q5 0 11 1t11 5l248 166q9 6 13.5 14.5T428-480q0 10-4.5 18.5T410-447L162-281q-5 4-11 5t-11 1q-16 0-28-11t-12-29Zm400 0v-330q0-18 12-29t28-11q5 0 11 1t11 5l248 166q9 6 13.5 14.5T828-480q0 10-4.5 18.5T810-447L562-281q-5 4-11 5t-11 1q-16 0-28-11t-12-29ZM180-480Zm400 0Zm-400 90 136-90-136-90v180Zm400 0 136-90-136-90v180Z","fast_rewind":"M798-281 550-447q-9-6-13.5-14.5T532-480q0-10 4.5-18.5T550-513l248-166q5-4 11-5t11-1q16 0 28 11t12 29v330q0 18-12 29t-28 11q-5 0-11-1t-11-5Zm-400 0L150-447q-9-6-13.5-14.5T132-480q0-10 4.5-18.5T150-513l248-166q5-4 11-5t11-1q16 0 28 11t12 29v330q0 18-12 29t-28 11q-5 0-11-1t-11-5Zm-18-199Zm400 0Zm-400 90v-180l-136 90 136 90Zm400 0v-180l-136 90 136 90Z"};
function videoIcon(key){
  if(key==='play_arrow'||key==='stop')return musicIcon(key);
  return '<svg aria-hidden="true" viewBox="0 -960 960 960"><path d="'+videoGlyphs[key]+'"/></svg>';
}
const videoEpisodeTitles=['Северный берег · Тихая вода','Северный берег · За перевалом'];
const videoVariants=new Map();
for(const base of ['series','untitled','next','live','unknown']){
  const label=videoScenes.find(([key])=>key===base)[1];
  for(const mode of base==='live'?['Hidden']:['Hidden','Paused']){
    const id=base+mode;videoVariants.set(id,{base,mode});videoScenes.push([id,label+' · '+(mode==='Hidden'?'панель скрыта':'пауза')]);
  }
}
let videoSession=null,videoScene='loading',videoCleanup=null;
function videoFixture(id='loading',properties={}){
  const variant=videoVariants.get(id),base=variant?.base||id;
  videoSession={title:'Северный берег',switchable:false,pausable:true,positionKnown:true,episode:0,live:false,seekable:true,durationKnown:true,position:18,paused:false};
  if(base==='series'||base==='untitled')Object.assign(videoSession,{switchable:true,title:base==='series'?videoEpisodeTitles[0]:'',position:32});
  if(base==='next')Object.assign(videoSession,{switchable:true,title:videoEpisodeTitles[1],episode:1,position:0});
  if(base==='live')Object.assign(videoSession,{title:'',live:true,positionKnown:false,pausable:false,seekable:false,durationKnown:false});
  if(base==='unknown')Object.assign(videoSession,{title:'',seekable:false,durationKnown:false});
  videoSession.paused=id==='pause'||variant?.mode==='Paused';if(id==='seek')videoSession.position+=10;if(id==='back')videoSession.position-=10;
  Object.assign(videoSession,properties);
  openVideoScene(id);
}
function openVideoScene(id){videoScene=id==='loading'&&!net?'network':id;go('video-player')}
function videoExit(){go(net?'ready':'network')}
addEventListener('airplay-video',e=>{
  const info=e.detail||{},replacement='sender' in info&&(info.sender||'').trim()!==senderName();
  if('sender' in info)sender=(info.sender||'').trim();
  const fresh=state!=='video-player'||!videoSession||replacement||info.newItem;
  const session=fresh?{title:'',switchable:false,pausable:false,seekable:false,live:false,
    positionKnown:false,durationKnown:false,position:0,episode:0,paused:false,fromSender:true}:videoSession;
  const before={...session},player=view.querySelector('.video-player');
  if(!fresh&&player?.playbackPosition&&!('position' in info))session.position=player.playbackPosition();
  if('title' in info)session.title=typeof info.title==='string'?info.title.trim():'';
  for(const key of ['switchable','pausable','seekable','live','paused'])if(typeof info[key]==='boolean')session[key]=info[key];
  if('duration' in info){session.durationKnown=Number.isFinite(info.duration)&&info.duration>0;session.duration=session.durationKnown?info.duration:null}
  if('position' in info){session.positionKnown=Number.isFinite(info.position)&&info.position>=0;session.position=session.positionKnown?info.position:0}
  videoSession=session;
  const changed=['title','switchable','pausable','seekable','live','paused','duration','durationKnown','positionKnown'].some(k=>before[k]!==session[k]);
  if(!fresh&&!info.loading&&player?.applyPosition&&!changed){
    if('position' in info&&session.positionKnown)player.applyPosition(session.position);return;
  }
  session.hudVisible=fresh?undefined:player?.hudVisible?.();
  openVideoScene(info.loading?'loading':'custom');
});
function videoKey(e){
  if(state==='connected'&&e.code==='KeyV'){videoFixture();return true}
  if(state!=='video-player')return false;
  if(!videoCleanup&&['Escape','Backspace'].includes(e.key)){e.preventDefault();videoExit();return true}
  return !!videoCleanup;
}
function showVideo(){
  const session=videoSession;
  if(!session){videoFixture();return}
  if(videoErrors[videoScene]){
    message('Что-то пошло не так',videoErrors[videoScene],[['Повторить',()=>openVideoScene('loading')],['Отключиться',videoExit]]);
    return;
  }
  if(videoScene==='ended'){
    message('Просмотр завершён','',[['Смотреть снова',()=>{session.position=0;session.paused=false;openVideoScene('loading')}],['Готово',videoExit]]);
    timer=setTimeout(videoExit,5000);
    return;
  }
  view.innerHTML='<section class="video-player"><button class="mirror-surface video-surface" aria-label="Показать управление"><video muted playsinline preload="auto"></video></button><div class="mirror-hud video-hud" hidden><h1></h1><div class="video-rail-row"><output></output><input type="range" min="0" step="1" aria-label="Перемотать по шкале"><output></output></div><div class="video-actions"></div><button class="mirror-stop" aria-label="Отключиться"></button></div><div class="video-wait" hidden><div class="spin" role="status" aria-label="Видео загружается"></div></div></section>';
  const root=view.firstChild,q=s=>root.querySelector(s),surface=q('.video-surface'),media=q('video'),hud=q('.video-hud'),actions=q('.video-actions'),railRow=q('.video-rail-row'),rail=q('input'),times=railRow.querySelectorAll('output'),stop=q('.mirror-stop');
  const initial=videoScene,canSeek=session.seekable,hasTimeline=session.durationKnown&&session.positionKnown;
  let ready=false,visible=initial!=='clean'&&initial!=='loading'&&videoVariants.get(initial)?.mode!=='Hidden',buffering=false,scrubbing=false,hideTimer,fixtureTimer;
  if(initial==='custom'&&typeof session.hudVisible==='boolean')visible=session.hudVisible;
  root.hudVisible=()=>visible;
  let temporaryStopFocus=false;
  const listeners=new AbortController();
  const alive=()=>root.isConnected&&!listeners.signal.aborted;
  function control(label,key,fn){
    const b=document.createElement('button');b.type='button';b.setAttribute('aria-label',label);b.innerHTML=musicIcon(key);b.onclick=fn;actions.append(b);return b;
  }
  function episode(direction){
    if(session.fromSender){
      dispatchEvent(new CustomEvent('airplay-video-command',{detail:{command:direction<0?'previous':'next'}}));
      transportFeedback(root,direction>0?'skip_next':'skip_previous');return;
    }
    session.position=0;session.paused=false;session.episode=(session.episode+direction+2)%2;
    if(session.title)session.title=videoEpisodeTitles[session.episode];
    openVideoScene('loading');
    transportFeedback(view.querySelector('.video-player'),direction>0?'skip_next':'skip_previous');
  }
  if(session.switchable)control('Предыдущая серия','arrow_back',()=>episode(-1));
  if(session.switchable)control('Следующая серия','arrow_forward',()=>episode(1));
  stop.innerHTML=videoIcon('stop');stop.onclick=videoExit;hud.append(playerSource('video',session.sourceApp));
  q('h1').textContent=session.title;q('h1').hidden=!session.title;
  const mode=document.createElement('span');mode.className='video-mode';mode.hidden=hasTimeline||!(session.live||session.positionKnown||session.durationKnown);hud.append(mode);
  media.loop=session.live;media.src='frames/coast.mp4';
  const sampleLength=()=>Number.isFinite(media.duration)&&media.duration>0?media.duration:72;
  const totalLength=()=>session.durationKnown&&session.duration>0?session.duration:sampleLength();
  function clock(){return media.currentTime/sampleLength()*totalLength()}
  root.playbackPosition=clock;
  root.applyPosition=value=>{media.currentTime=Math.min(totalLength(),Math.max(0,value))/totalLength()*sampleLength()};
  function drawTime(value=clock()){
    const end=totalLength();
    rail.max=end;if(!scrubbing)rail.value=value;
    rail.style.setProperty('--rail-progress',Math.max(0,Math.min(100,value/end*100))+'%');
    times[0].textContent=clockMusic(value);times[1].textContent='−'+clockMusic(Math.max(0,end-value));
    rail.setAttribute('aria-valuetext',clockMusic(value));mode.textContent=session.positionKnown?clockMusic(value):session.durationKnown?'Длительность '+clockMusic(end):session.live?'Прямой эфир':'';
  }
  function refresh(){
    clearTimeout(hideTimer);hud.hidden=!ready;hud.classList.toggle('hud-closed',!visible);railRow.hidden=!hasTimeline;rail.disabled=!canSeek;actions.hidden=!session.switchable;
    q('.video-wait').hidden=ready&&!buffering;surface.hidden=!ready;
    surface.tabIndex=0;
    surface.setAttribute('aria-label',!session.pausable||buffering?'Показать действия сеанса':session.paused?'Продолжить':'Пауза');
    for(const b of actions.children)b.disabled=buffering;
    if(ready&&visible&&!session.paused&&!buffering&&!scrubbing)hideTimer=setTimeout(()=>setHud(false),5000);
    drawTime();
  }
  function focusPrimary(){if(!pickerFocus()){const target=!session.pausable||buffering?stop:surface;target.focus();temporaryStopFocus=buffering&&session.pausable}}
  function setHud(value){
    visible=value;refresh();
    if(!pickerFocus()){if(value)focusPrimary();else setTimeout(()=>{if(!visible&&alive()&&!pickerFocus())surface.focus()},motion.matches?0:180)}
  }
  function play(){media.play().catch(()=>{if(alive()&&!session.paused&&!media.error){session.paused=true;setHud(true)}})}
  function togglePlayback(){
    if(!ready||buffering||!session.pausable)return;
    session.paused=!session.paused;if(session.paused)media.pause();else play();setHud(true);
    transportFeedback(root,session.paused?'pause':'play_arrow');
  }
  const step=playerSeekBurst(root,clock,totalLength,()=>{visible=true;refresh()},root.applyPosition);
  function skip(delta){if(ready&&canSeek)step(delta)}
  function setBuffer(value){
    const focused=document.activeElement,restore=!value&&temporaryStopFocus&&focused===stop;
    buffering=value;refresh();
    if(visible&&((value&&(focused===surface||focused?.disabled))||restore))focusPrimary();
    if(!value)temporaryStopFocus=false;
  }
  root.addEventListener('focusin',e=>{if(e.target!==stop)temporaryStopFocus=false});
  function firstFrame(){
    if(ready||!alive())return;ready=true;visible=initial==='loading'?false:visible;
    playerRemote({play:!session.pausable?null:()=>{if(session.paused)togglePlayback()},pause:!session.pausable?null:()=>{if(!session.paused)togglePlayback()},
      seekforward:canSeek?()=>skip(10):null,seekbackward:canSeek?()=>skip(-10):null,
      nexttrack:session.switchable?()=>{if(!buffering)episode(1)}:null,previoustrack:session.switchable?()=>{if(!buffering)episode(-1)}:null});
    if(['buffer','seek','back'].includes(initial)){
      visible=true;setBuffer(true);if(initial!=='buffer'){const back=initial==='back';transportFeedback(root,back?'fast_rewind':'fast_forward',back?-10:10)}
      fixtureTimer=setTimeout(()=>{if(alive()){setBuffer(false);if(!session.paused)play()}},1400);
    }else if(!session.paused)play();
    setHud(visible);
  }
  media.onloadedmetadata=()=>{root.applyPosition(session.position)};
  media.onloadeddata=()=>{fixtureTimer=setTimeout(firstFrame,initial==='loading'?800:0)};
  media.ontimeupdate=()=>{if(ready&&session.positionKnown)session.position=clock();if(!scrubbing)drawTime()};
  media.onended=()=>{if(alive()&&!session.live)openVideoScene('ended')};
  media.onwaiting=()=>{if(ready&&!media.paused)setBuffer(true)};
  media.onplaying=()=>{if(ready&&buffering)setBuffer(false)};
  media.onerror=()=>{if(alive())openVideoScene('error')};
  rail.onpointerdown=()=>{scrubbing=true;clearTimeout(hideTimer)};
  rail.oninput=()=>{drawTime(+rail.value)};
  rail.onchange=()=>{const t=+rail.value,moved=Math.round(t-clock());scrubbing=false;root.applyPosition(t);refresh();if(moved)transportFeedback(root,moved>0?'fast_forward':'fast_rewind',moved)};
  rail.onpointerup=rail.onpointercancel=()=>{scrubbing=false;clearTimeout(hideTimer);if(visible&&!session.paused)hideTimer=setTimeout(()=>setHud(false),5000)};
  function surfaceTap(){if(!ready)return;if(!session.pausable||buffering)setHud(true);else togglePlayback()}
  surface.onclick=playerTaps(surface,()=>canSeek,surfaceTap,skip);
  root.onkeydown=e=>{
    const cmd=transportKey(e);
    if(cmd){
      e.preventDefault();e.stopPropagation();if(!ready)return;
      if(cmd==='forward'||cmd==='back')skip(cmd==='forward'?10:-10);
      else if(cmd==='next'||cmd==='previous'){if(session.switchable&&!buffering&&!e.repeat)episode(cmd==='next'?1:-1)}
      else if(!e.repeat&&(cmd==='toggle'||(cmd==='play')===session.paused))togglePlayback();
      return;
    }
    if(!e.key.startsWith('Arrow'))return;e.preventDefault();e.stopPropagation();
    if(!ready)return;
    const active=document.activeElement;
    if(canSeek&&active===rail&&['ArrowLeft','ArrowRight'].includes(e.key)){skip(e.key==='ArrowLeft'?-10:10);return}
    if(!visible){setHud(true);return}
    if(e.key==='ArrowUp'&&canSeek&&hasTimeline){rail.focus();refresh();return}
    if(e.key==='ArrowUp'){focusPrimary();refresh();return}
    if(e.key==='ArrowDown'){if(active===rail)stop.focus();else if(canSeek&&hasTimeline)rail.focus();else stop.focus();refresh();return}
    const row=[...actions.querySelectorAll('button:not(:disabled)'),stop],i=row.indexOf(active);
    row[(i+(e.key==='ArrowLeft'?-1:1)+row.length)%row.length].focus();refresh();
  };
  addEventListener('keydown',e=>{if(pickerFocus()||e.target.closest('.preview-nav')||!['Escape','Backspace'].includes(e.key))return;e.preventDefault();if(ready&&visible)setHud(false);else videoExit()},{signal:listeners.signal});
  root.currentScene=()=>{
    if(!ready)return 'loading';
    if(buffering)return root.querySelector('.transport-feedback')?(root.querySelector('.transport-feedback').dataset.icon==='fast_rewind'?'back':'seek'):'buffer';
    if(initial==='custom')return 'custom';
    const base=session.live?'live':!session.durationKnown?'unknown':session.switchable?(session.title?(session.episode?'next':'series'):'untitled'):'play';
    if(!visible)return base==='play'?'clean':base+'Hidden';
    return session.paused?(base==='play'?'pause':base+'Paused'):base;
  };
  videoCleanup=()=>{listeners.abort();for(const t of [hideTimer,fixtureTimer])clearTimeout(t);media.onerror=media.onended=media.onplaying=media.onwaiting=media.onloadeddata=media.onloadedmetadata=media.ontimeupdate=null;media.pause();media.removeAttribute('src');media.load()};
  refresh();
}
