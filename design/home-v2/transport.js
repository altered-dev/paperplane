'use strict';
let clearPlayerRemote=()=>{};
let cancelPlayerTaps=()=>{};
function playerRemote(actions){
  clearPlayerRemote();
  const media=navigator.mediaSession;
  if(!media)return;
  const installed=[];
  for(const [action,run] of Object.entries(actions)){
    if(!run)continue;
    try{media.setActionHandler(action,run);installed.push(action)}catch{}
  }
  clearPlayerRemote=()=>{for(const action of installed)media.setActionHandler(action,null);clearPlayerRemote=()=>{}};
}
// A second and each subsequent click at the same edge seeks one more step.
function playerTaps(element,canSeek,toggle,seek){
  let timer,lastSide=0,lastTime=-Infinity;
  function interrupt(e){
    const control=e.target.closest?.('button,input,select');
    if(e.type==='keydown'||!element.contains(e.target)||(control&&control!==element&&!control.matches('.music-art')))reset();
  }
  function reset(){
    clearTimeout(timer);lastSide=0;lastTime=-Infinity;
    document.removeEventListener('pointerdown',interrupt,true);document.removeEventListener('keydown',interrupt,true);
    if(cancelPlayerTaps===reset)cancelPlayerTaps=()=>{};
  }
  return function(e){
    const bounds=element.getBoundingClientRect(),x=(e.clientX-bounds.left)/bounds.width;
    const side=x<1/3?-1:x>2/3?1:0,now=performance.now();
    if(!e.detail||!side||!canSeek()){reset();toggle();return}
    if(side===lastSide&&now-lastTime<340){clearTimeout(timer);seek(side*10)}
    else{
      reset();cancelPlayerTaps=reset;document.addEventListener('pointerdown',interrupt,true);document.addEventListener('keydown',interrupt,true);
      timer=setTimeout(()=>{if(element.isConnected&&!document.hidden&&!pickerFocus())toggle();reset()},340)
    }
    lastTime=now;lastSide=side;
  };
}
function transportFeedback(root,key,seconds){
  if(!root?.isConnected)return;
  const old=root.querySelector('.transport-feedback');
  old?.remove();
  const badge=document.createElement('div');badge.className='transport-feedback';badge.dataset.icon=key;
  badge.setAttribute('aria-hidden','true');badge.innerHTML=videoIcon(key);
  if(Number.isFinite(seconds)){
    badge.dataset.seconds=seconds;const label=document.createElement('span');
    label.textContent=(seconds<0?'−':'+')+Math.abs(seconds)+' с';badge.append(label);
  }
  root.append(badge);setTimeout(()=>badge.remove(),700);
}
function playerSeekBurst(root,position,duration,reveal,commit,maxDisplacement=Infinity){
  const limit=value=>Math.max(0,Math.min(duration(),value));
  const displacement=()=>Math.max(-maxDisplacement,Math.min(maxDisplacement,total));
  let timer,origin,total=0;
  return function(step){
    if(timer===undefined)origin=position();
    total+=step;
    reveal();
    const delta=Math.round(limit(origin+displacement())-origin);
    if(delta)transportFeedback(root,delta<0?'fast_rewind':'fast_forward',delta);
    else root.querySelector('.transport-feedback')?.remove();
    clearTimeout(timer);
    timer=setTimeout(()=>{
      if(root.isConnected&&total)commit(limit(position()+displacement()));
      timer=undefined;total=0;
    },340);
  };
}
function transportKey(e){
  return ({MediaFastForward:'forward',MediaSkipForward:'forward',FastFwd:'forward',MediaRewind:'back',MediaSkipBackward:'back',Rewind:'back',MediaPlayPause:'toggle',
    MediaPlay:'play',MediaPause:'pause',MediaTrackNext:'next',MediaTrackPrevious:'previous'})[e.key]
    ||({227:'back',228:'forward',176:'next',177:'previous',179:'toggle'})[e.keyCode];
}
