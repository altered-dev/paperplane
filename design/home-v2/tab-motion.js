'use strict';
// Cross-document transitions are reserved for the two receiver tabs. An archive
// link, sender page, PIN or preview preset should always open directly.
function receiverMode(url){
  if(!url)return null;
  const parsed=new URL(url);
  if((parsed.pathname.endsWith('/index.html')||parsed.pathname.endsWith('/'))&&(!parsed.hash||parsed.hash==='#ready'))return 'air';
  if(parsed.pathname.endsWith('/file-transfer.html')&&parsed.searchParams.get('role')==='rx'&&!parsed.searchParams.has('state'))return 'files';
  return null;
}
function configureTabNavigation(event,from,to){
  if(!event.viewTransition)return;
  const oldMode=receiverMode(from),newMode=receiverMode(to);
  if(!oldMode||!newMode||oldMode===newMode||matchMedia('(prefers-reduced-motion:reduce)').matches){
    event.viewTransition.skipTransition();
    return;
  }
  document.documentElement.dataset.tabDirection=newMode;
}
addEventListener('pageswap',e=>configureTabNavigation(e,location.href,e.activation?.entry?.url));
addEventListener('pagereveal',e=>configureTabNavigation(e,window.navigation?.activation?.from?.url,location.href));

function animateEmbeddedPane(direction,phase){
  const html=document.documentElement;
  html.dataset.tabDirection=direction;
  html.dataset.panePhase=phase;
  const targets=document.querySelectorAll('#files > :not(.tabs),#view > :not(.home-transfer-tabs),#controls');
  const done=Array.from(targets).flatMap(n=>n.getAnimations()).filter(a=>a.animationName==='pane-'+phase);
  return Promise.allSettled(done.map(a=>a.finished)).then(()=>{
    if(html.dataset.panePhase===phase)delete html.dataset.panePhase;
  });
}
