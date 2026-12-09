'use strict';
const musicIcons={"arrow_back":"m313-440 196 196q12 12 11.5 28T508-188q-12 11-28 11.5T452-188L188-452q-6-6-8.5-13t-2.5-15q0-8 2.5-15t8.5-13l264-264q11-11 27.5-11t28.5 11q12 12 12 28.5T508-715L313-520h447q17 0 28.5 11.5T800-480q0 17-11.5 28.5T760-440H313Z","arrow_forward":"M647-440H200q-17 0-28.5-11.5T160-480q0-17 11.5-28.5T200-520h447L451-716q-12-12-11.5-28t12.5-28q12-11 28-11.5t28 11.5l264 264q6 6 8.5 13t2.5 15q0 8-2.5 15t-8.5 13L508-188q-11 11-27.5 11T452-188q-12-12-12-28.5t12-28.5l195-195Z","play_arrow":"M320-273v-414q0-17 12-28.5t28-11.5q5 0 10.5 1.5T381-721l326 207q9 6 13.5 15t4.5 19q0 10-4.5 19T707-446L381-239q-5 3-10.5 4.5T360-233q-16 0-28-11.5T320-273Z","music_note":"M400-120q-66 0-113-47t-47-113q0-66 47-113t113-47q23 0 42.5 5.5T480-418v-382q0-17 11.5-28.5T520-840h160q17 0 28.5 11.5T720-800v80q0 17-11.5 28.5T680-680H560v400q0 66-47 113t-113 47Z","stop":"M240-320v-320q0-33 23.5-56.5T320-720h320q33 0 56.5 23.5T720-640v320q0 33-23.5 56.5T640-240H320q-33 0-56.5-23.5T240-320Z"};
const demoTracks=[
  {title:'Blue Eyes',artist:'Frost Children',art:'blue',duration:234},
  {title:'Is There Really No Happiness? - Joey Valence Remix',artist:'Porter Robinson, Joey Valence',art:'smile',duration:234}
];
let music, musicTrack=0, musicHud=true, musicScrub=false, musicHide, musicAnchor=0;
let musicPaint, musicDeadline=0, restoreMusicTimer=false;
const activeMusicKey='paperplane.demo.activeMusic.v2';
// An explicitly selected design fixture belongs to this preview window.
let localPreview=false,previewSnapshot=null;
function saveActiveMusic(){
  const snapshot={...music,position:musicPosition(),track:musicTrack,sender,updated:Date.now()};
  if(localPreview){previewSnapshot=snapshot;return}
  try{localStorage.setItem(activeMusicKey,JSON.stringify(snapshot))}catch{}
}
function forgetActiveMusic(){
  music=null;
  if(localPreview){previewSnapshot=null;return}
  try{localStorage.removeItem(activeMusicKey)}catch{}
}
function readActiveMusic(){
  let saved=previewSnapshot&&{...previewSnapshot};
  if(!localPreview){try{saved=JSON.parse(localStorage.getItem(activeMusicKey))}catch{return null}}
  if(!saved||!Number.isFinite(saved.position)||!Number.isFinite(saved.updated)||
     !Number.isFinite(saved.duration)||typeof saved.playing!=='boolean'||typeof saved.remote!=='boolean'||
     typeof saved.title!=='string'||typeof saved.artist!=='string'||
     ![null,'blue','smile'].includes(saved.art)||!['absolute','relative','none'].includes(saved.seek))return null;
  const elapsed=saved.playing?Math.max(0,Date.now()-saved.updated)/1000:0;
  saved.position=Math.min(saved.duration||Infinity,saved.position+elapsed);
  return saved;
}
function restoreActiveMusic(saved){
  musicTrack=saved.track===1?1:0;
  music={title:saved.title,artist:saved.artist,art:saved.art,duration:saved.duration,remote:saved.remote,
    sourceApp:typeof saved.sourceApp==='string'?saved.sourceApp:'',
    playing:saved.playing,seek:saved.seek,position:saved.position,positionKnown:saved.positionKnown!==false,pausable:saved.pausable!==false,switchable:saved.switchable!==false,custom:!!saved.custom,fromSender:!!saved.fromSender};
  if(typeof saved.sender==='string')sender=saved.sender;
  musicAnchor=performance.now();musicHud=true;musicScrub=false;
}
function musicIcon(key){return '<svg aria-hidden="true" viewBox="0 -960 960 960"><path d="'+musicIcons[key]+'"/></svg>'}
function initMusic(track=0,changes={}){musicTrack=track;music={...demoTracks[track],position:track===0?96:0,playing:true,remote:true,pausable:true,switchable:true,positionKnown:true,seek:'absolute',...changes};musicAnchor=performance.now();musicHud=true;musicScrub=false;saveActiveMusic()}
function musicPosition(){return Math.max(0,Math.min(music.duration||Infinity,music.position+(music.playing?(performance.now()-musicAnchor)/1000:0)))}
function bookmarkMusic(){music.position=musicPosition();musicAnchor=performance.now()}
function clockMusic(t){t=Math.max(0,Math.floor(t));const m=Math.floor(t/60);return (m>=60?Math.floor(m/60)+':'+String(m%60).padStart(2,'0'):m)+':'+String(t%60).padStart(2,'0')}
function beginMusic(){go('music-loading');timer=setTimeout(()=>{initMusic();go('music-player')},800)}
function disconnectMusic(){clearTimeout(musicHide);go(net?'ready':'network')}
function musicCan(command){return !!music?.remote&&(command==='seek'?music.seek!=='none':!!music[command])}
function hasMusicControl(){return ['pausable','switchable','seek'].some(musicCan)}
function musicPrimary(root){return root.querySelector(musicCan('pausable')?'.music-art':musicCan('switchable')?'.music-prev':musicCan('seek')&&music.positionKnown&&music.duration>0?'.music-rail':'.music-stop')}
function switchMusic(direction){
  if(!musicCan('switchable'))return;
  if(music.fromSender){
    dispatchEvent(new CustomEvent('airplay-music-command',{detail:{command:direction<0?'previous':'next'}}));
  }else{
    musicTrack=1-musicTrack;
    const track=demoTracks[musicTrack];
    for(const key of ['title','artist','art','duration']){
      if(!music.custom||music[key])music[key]=track[key];
    }
    music.position=0;music.playing=true;musicAnchor=performance.now();
  }
  musicHud=true;saveActiveMusic();go('music-player');
  transportFeedback(view.firstChild,direction<0?'skip_previous':'skip_next');
}
function toggleMusic(){if(!musicCan('pausable'))return;bookmarkMusic();music.playing=!music.playing;musicHud=true;saveActiveMusic();go('music-player');transportFeedback(view.firstChild,music.playing?'play_arrow':'pause')}
function setMusicHud(visible){
  musicHud=visible;clearTimeout(musicHide);const root=view.querySelector('.music-player');if(!root)return;
  root.classList.toggle('hud-closed',!visible);
  root.querySelectorAll('.music-track').forEach(b=>b.hidden=!musicCan('switchable'));
  if(!pickerFocus()){
    if(!visible)setTimeout(()=>{if(!musicHud&&root.isConnected&&!pickerFocus())musicPrimary(root).focus()},motion.matches?0:180);
    else if(!root.contains(document.activeElement)||document.activeElement===root)musicPrimary(root).focus();
  }
  if(visible&&!musicScrub&&(music.playing||!hasMusicControl())){
    if(!restoreMusicTimer||!musicDeadline)musicDeadline=performance.now()+5000;
    musicHide=setTimeout(()=>setMusicHud(false),Math.max(0,musicDeadline-performance.now()));
  }
}
function showMusic(){
  if(!music)initMusic();clearTimeout(musicHide);
  view.innerHTML='<section class="music-player" tabindex="-1" aria-label="Музыкальный плеер"><div class="music-backdrop"></div><div class="music-stack"><h1></h1><p class="music-artist"></p><div class="music-art-row"><button class="music-track music-prev" aria-label="Предыдущий трек"></button><button class="music-art"></button><button class="music-track music-next" aria-label="Следующий трек"></button></div><p class="music-source-hint"></p></div><div class="music-footer"><div class="music-bar"><div class="music-timeline"><output></output><input class="music-rail" type="range" min="0" step="1"><output></output></div></div></div><button class="mirror-stop music-stop" aria-label="Отключиться"></button></section>';
  const root=view.firstChild,q=s=>root.querySelector(s),art=q('.music-art'),bg=q('.music-backdrop');
  q('h1').textContent=music.title;q('h1').hidden=!music.title.trim();q('.music-artist').textContent=music.artist;q('.music-artist').hidden=!music.artist.trim();
  bg.hidden=!music.art;if(music.art){bg.style.backgroundImage='url("music-art/'+music.art+'-blur.jpg")';art.style.backgroundImage='url("music-art/'+music.art+'.jpg")'}
  art.classList.toggle('paused',musicCan('pausable')&&!music.playing);
  art.innerHTML=musicCan('pausable')&&!music.playing?musicIcon('play_arrow'):music.art?'':musicIcon('music_note');
  art.disabled=!musicCan('pausable');art.setAttribute('aria-label',art.disabled?'Обложка трека':music.playing?'Обложка трека, поставить на паузу':'Обложка трека, продолжить');
  for(const [sel,key] of [['.music-prev','arrow_back'],['.music-next','arrow_forward']]){q(sel).innerHTML=musicIcon(key);q(sel).onclick=()=>switchMusic(sel==='.music-prev'?-1:1)}
  q('.music-stop').innerHTML=musicIcon('stop');q('.music-stop').onclick=disconnectMusic;
  q('.music-source-hint').textContent='Управляйте музыкой на '+(senderName()||'устройстве-отправителе');q('.music-source-hint').hidden=hasMusicControl();root.append(playerSource('music',music.sourceApp));
  const rail=q('.music-rail'),outputs=root.querySelectorAll('output');const timed=music.duration>0,positioned=music.positionKnown;
  const quietRail=document.createElement('div');quietRail.className='music-quiet-rail';quietRail.setAttribute('aria-hidden','true');
  quietRail.append(document.createElement('span'));quietRail.hidden=!timed||!positioned;q('.music-timeline').append(quietRail);
  q('.music-timeline').hidden=!timed&&!positioned;rail.hidden=!timed||!positioned;
  outputs[0].hidden=!positioned;outputs[1].hidden=!timed;
  rail.max=music.duration||1;rail.disabled=rail.hidden||!musicCan('seek');rail.setAttribute('aria-label',music.seek==='relative'?'Перемотать трек назад или вперёд':'Позиция трека');
  function times(v){
    const progress=(timed?Math.max(0,Math.min(100,v/music.duration*100)):0)+'%';
    outputs[0].value=clockMusic(v);outputs[1].value=positioned?'−'+clockMusic(music.duration-v):'Длительность '+clockMusic(music.duration);
    rail.setAttribute('aria-valuetext',clockMusic(v));rail.style.setProperty('--rail-progress',progress);
    quietRail.style.setProperty('--progress',progress);
  }
  function draw(){if(!musicScrub){const v=musicPosition();rail.value=v;times(v)}}
  function seek(v,preview=true){
    const target=Math.max(0,Math.min(music.duration||Infinity,v)),delta=Math.round(target-musicPosition());
    music.position=target;musicAnchor=performance.now();musicScrub=false;saveActiveMusic();draw();setMusicHud(true);
    if(delta&&preview)transportFeedback(root,delta<0?'fast_rewind':'fast_forward',delta);
  }
  const canSeek=()=>musicCan('seek');
  const step=playerSeekBurst(root,musicPosition,()=>music.duration||Infinity,()=>setMusicHud(true),v=>seek(v,false),
    music.seek==='relative'?10:Infinity);
  root.skip=delta=>{if(canSeek())step(delta)};
  let downX;
  rail.onpointerdown=e=>{clearTimeout(musicHide);musicScrub=true;if(music.seek==='relative'){e.preventDefault();downX=e.clientX;rail.setPointerCapture(e.pointerId)}};
  rail.oninput=()=>times(+rail.value);rail.onchange=()=>{if(music.seek!=='relative')seek(+rail.value)};
  rail.onpointerup=e=>{
    if(!musicScrub)return;
    if(music.seek!=='relative')return seek(+rail.value);
    const rect=rail.getBoundingClientRect(),delta=e.clientX-downX;
    const direction=Math.abs(delta)>6?delta:e.clientX-rect.left-rect.width*musicPosition()/music.duration;
    root.skip(Math.sign(direction)*10);
  };
  rail.onpointercancel=()=>{musicScrub=false;draw();setMusicHud(true)};
  rail.onkeydown=e=>{if(['ArrowLeft','ArrowRight'].includes(e.key)){e.preventDefault();e.stopPropagation();root.skip(e.key==='ArrowRight'?10:-10)}};
  const taps=playerTaps(root,canSeek,()=>musicCan('pausable')?toggleMusic():setMusicHud(true),root.skip);
  root.onclick=e=>{const n=e.target.closest('button,input');if(!n||n===art)taps(e)};
  if(hasMusicControl())playerRemote({play:musicCan('pausable')?()=>{if(!music.playing)toggleMusic()}:null,pause:musicCan('pausable')?()=>{if(music.playing)toggleMusic()}:null,
    seekforward:canSeek()?()=>root.skip(10):null,seekbackward:canSeek()?()=>root.skip(-10):null,
    nexttrack:musicCan('switchable')?()=>switchMusic(1):null,previoustrack:musicCan('switchable')?()=>switchMusic(-1):null});
  musicPaint=()=>{rail.max=music.duration||1;draw()};draw();cycle=setInterval(draw,250);setMusicHud(musicHud);
}
function musicKey(e){
  if(state==='connected'&&e.key.toLowerCase()==='a'){beginMusic();return true}
  if(state!=='music-player')return false;
  if(e.key==='Escape'||e.key==='Backspace'){if(musicHud){e.preventDefault();setMusicHud(false)}return true}
  const cmd=transportKey(e);
  if(cmd){e.preventDefault();if(cmd==='forward'||cmd==='back')view.firstChild.skip(cmd==='forward'?10:-10);
    else if(cmd==='next'||cmd==='previous'){if(!e.repeat)switchMusic(cmd==='next'?1:-1)}
    else if(!e.repeat&&(cmd==='toggle'||(cmd==='play')!==music.playing))toggleMusic();return true}
  if(e.key==='ArrowLeft'||e.key==='ArrowRight'){
    e.preventDefault();const d=e.key==='ArrowRight'?1:-1,active=document.activeElement;
    if(!musicHud){setMusicHud(true);return true}
    if(active.matches('.music-art')){if(!e.repeat)switchMusic(d);return true}
    const row=[...view.querySelectorAll('.music-prev,.music-art,.music-next,.music-stop')].filter(n=>!n.hidden&&!n.disabled);
    if(row.length)row[(row.indexOf(active)+d+row.length)%row.length].focus();
    return true;
  }
  if(e.key==='ArrowUp'||e.key==='ArrowDown'){
    e.preventDefault();if(!musicHud){setMusicHud(true);return true}
    const buttons=['.music-art','.music-rail','.music-stop'].map(s=>view.querySelector(s)).filter(n=>!n.disabled&&!n.closest('[hidden]'));
    const idx=buttons.indexOf(document.activeElement);buttons[(idx+(e.key==='ArrowDown'?1:-1)+buttons.length)%buttons.length]?.focus();setMusicHud(true);return true
  }
  if((e.key==='Enter'||e.key===' ')&&document.activeElement===view.firstChild){e.preventDefault();if(musicCan('pausable'))toggleMusic();else setMusicHud(true);return true}
  return false;
}
// Sender updates are simulated independently, including capability changes and late artwork.
addEventListener('airplay-music',e=>{
  const change=e.detail||{};
  if(change.loading){if('sender' in change)sender=change.sender;go('music-loading');return}
  if(state!=='music-player'||!music){
    if('sender' in change)sender=change.sender;
    initMusic(0,{title:'',artist:'',art:null,position:0,duration:0,positionKnown:false,remote:false,pausable:false,switchable:false,seek:'none',fromSender:true});
    go('music-player');
  }
  updateMusic(change,true);
});
function updateMusic(change,persist){
  if(state!=='music-player'||!music)return;
  const before={...music},focused=document.activeElement;
  const senderChanged='sender' in change&&(change.sender||'').trim()!==senderName();
  if(senderChanged)sender=change.sender||'';
  if(senderChanged||change.newItem){Object.assign(music,{title:'',artist:'',art:null,position:0,duration:0,positionKnown:false,playing:true});musicAnchor=performance.now()}
  if(senderChanged)Object.assign(music,{remote:false,pausable:false,switchable:false,seek:'none',sourceApp:''});
  const focusClass=['music-rail','music-stop','music-art','music-prev','music-next'].find(c=>focused?.classList.contains(c));
  bookmarkMusic();
  for(const k of ['title','artist','sourceApp'])if(k in change)music[k]=typeof change[k]==='string'?change[k].trim():'';
  if('art' in change)music.art=['blue','smile'].includes(change.art)?change.art:null;
  if(!('remote' in change)&&(change.pausable||change.switchable||['relative','absolute'].includes(change.seek)))music.remote=true;
  for(const k of ['playing','remote','pausable','switchable'])if(typeof change[k]==='boolean')music[k]=change[k];
  if(typeof change.positionKnown==='boolean')music.positionKnown=change.positionKnown;
  else if('position' in change)music.positionKnown=Number.isFinite(change.position)&&change.position>=0;
  for(const k of ['duration','position'])if(k in change)music[k]=Number.isFinite(change[k])?Math.max(0,change[k]):0;
  if(['absolute','relative','none'].includes(change.seek))music.seek=change.seek;
  const capabilityChanged=['remote','pausable','switchable','seek'].some(k=>before[k]!==music[k]),playChanged=before.playing!==music.playing;
  const redraw=senderChanged||['title','artist','art','positionKnown','sourceApp'].some(k=>before[k]!==music[k])||capabilityChanged||playChanged||(before.duration>0)!==(music.duration>0);
  if(persist)saveActiveMusic();
  if(!redraw){musicPaint?.();return}
  if(capabilityChanged||playChanged)musicHud=true;
  musicScrub=false;restoreMusicTimer=!capabilityChanged&&!playChanged;
  try{go(state)}finally{restoreMusicTimer=false}
  if(musicHud&&!capabilityChanged&&focusClass){const target=view.querySelector('.'+focusClass);if(target&&!target.disabled&&!target.closest('[hidden]'))target.focus()}
}
