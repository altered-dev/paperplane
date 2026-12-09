'use strict';
(() => {
  const renderer=createMaterialRenderer(), root=document.documentElement;
  const params=new URLSearchParams(location.search), media=matchMedia('(prefers-reduced-motion:reduce)');
  root.classList.toggle('embedded',window.parent!==window&&params.get('clean')==='1');
  const el=id=>document.getElementById(id);
  const sheet=el('sheet');
  const valid=id=>materials.some(s=>s.id===id);
  const saved=()=>{try{return JSON.parse(localStorage.getItem('airplay.ambient')||'{}')||{};}catch{return {};}};
  const stored=saved();
  let state={surface:valid(params.get('surface'))?params.get('surface'):valid(stored.surface)?stored.surface:'mercury',
    mode:['system','on','off'].includes(stored.mode)?stored.mode:'system'};
  let draft={...state}, sheetType='', opener=null, hideTimer;
  const selectedMode=()=>sheet.open && sheetType==='settings' ? draft.mode : state.mode;

  function watchMotion(){
    const mode=selectedMode();
    renderer.setMotion(mode==='on' || (mode==='system' && !media.matches));
  }
  media.addEventListener('change',watchMotion);
  function selection() {
    for(const button of el('choices').children) button.setAttribute('aria-pressed',button.dataset.id===draft.surface);
    for(const button of el('motion').children) button.setAttribute('aria-pressed',button.dataset.mode===draft.mode);
  }
  function save(){
    try{localStorage.setItem('airplay.ambient',JSON.stringify(state));return true;}catch{return false;}
  }
  for(const item of materials){
    const button=document.createElement('button'); button.className='choice';button.dataset.id=item.id;
    const image=document.createElement('img'); image.alt='';image.src='art/'+item.id+'.jpg';
    const label=document.createElement('span');label.textContent=item.name;button.append(image,label);
    button.onclick=()=>{draft.surface=item.id;renderer.setMaterial(item.id);selection();};
    el('choices').append(button);
  }
  for(const button of el('motion').children) button.onclick=()=>{draft.mode=button.dataset.mode;selection();watchMotion();};

  function show(type){
    if(sheet.open) return;
    opener=document.activeElement;draft={...state};sheetType=type;
    const preferences=type==='settings';
    el('sheet-title').textContent=preferences?'Настройки оформления':'Как подключиться';
    el('close').setAttribute('aria-label',preferences?'Закрыть без сохранения':'Закрыть справку');
    el('preferences').hidden=!preferences;el('guide').hidden=preferences;
    selection();sheet.showModal();
    if(preferences) el('choices').querySelector('[aria-pressed=true]').focus();
    else el('done').focus();
  }
  function close(commit){
    if(!sheet.open) return;
    const changed=sheetType==='settings' && draft.surface!==state.surface;
    if(commit){
      state={...draft};
      el('notice').textContent=save()?'Настройки оформления сохранены.':'Оформление изменено до перезагрузки страницы.';
    }
    sheet.close(); sheetType='';
    if(!commit && changed) renderer.setMaterial(state.surface);
    watchMotion();opener?.focus();
  }
  sheet.addEventListener('cancel',event=>{event.preventDefault();close(false);});
  sheet.onclick=event=>{if(event.target!==sheet) return;const r=sheet.getBoundingClientRect();
    if(event.clientX<r.left || event.clientX>r.right || event.clientY<r.top || event.clientY>r.bottom) close(false);
  };
  el('settings').onclick=()=>show('settings'); el('help').onclick=()=>show('help');
  for(const id of ['close','cancel','done']) el(id).onclick=()=>close(false);
  el('save').onclick=()=>close(true);
  function reveal(){
    if(!root.classList.contains('bare'))return;
    root.classList.add('reveal');clearTimeout(hideTimer);
    hideTimer=setTimeout(()=>root.classList.remove('reveal'),1800);
  }
  function bare(value){
    root.classList.toggle('bare',value);
    el('receiver').inert=value;
    const label=value?'Показать управление':'Показать только фон';
    el('bare').setAttribute('aria-label',label);
    el('bare').title=label+' (F)';
    if(value && !params.has('phase'))reveal();
    renderer.repaint();
  }
  el('bare').onclick=()=>bare(!root.classList.contains('bare'));
  window.addEventListener('pointermove',reveal,{passive:true});
  window.addEventListener('pointerdown',reveal,{passive:true});
  function navigate(key){
    const buttons=[...(sheet.open?sheet:document).querySelectorAll('button')].filter(b=>b.offsetWidth && b.offsetHeight && !b.closest('[inert]'));
    const focus=document.activeElement;
    if(!buttons.includes(focus)){buttons[0]?.focus();return;}
    const center=n=>{const r=n.getBoundingClientRect();return {x:r.left+r.width/2,y:r.top+r.height/2};};
    const start=center(focus), hor=key==='ArrowLeft'||key==='ArrowRight', sign=key==='ArrowLeft'||key==='ArrowUp'?-1:1;
    const matches=buttons.filter(b=>b!==focus).map(b=>{
      const end=center(b), dx=end.x-start.x,dy=end.y-start.y;
      const ahead=(hor?dx:dy)*sign, side=Math.abs(hor?dy:dx);
      return {b,ahead,score:ahead+side*2.5};
    }).filter(candidate=>candidate.ahead>4).sort((a,b)=>a.score-b.score);
    matches[0]?.b.focus();
  }
  document.addEventListener('keydown',event=>{
    if(event.altKey||event.ctrlKey||event.metaKey) return;
    if(event.key.startsWith('Arrow')){event.preventDefault();navigate(event.key);return;}
    if(sheet.open) return;
    if(event.key==='Escape' && root.classList.contains('bare')){bare(false);el('help').focus();return;}
    if(event.key.toLowerCase()==='f'){event.preventDefault();bare(!root.classList.contains('bare'));return;}
    const index=materials.findIndex((_,i)=>event.key===String(i+1));
    if(index>=0){state.surface=materials[index].id;draft={...state};save();renderer.setMaterial(state.surface);el('notice').textContent=materials[index].name;}
  });
  bare(params.get('clean')==='1');watchMotion();renderer.setMaterial(state.surface);
})();
