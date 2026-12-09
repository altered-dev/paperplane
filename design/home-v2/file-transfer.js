'use strict';
const root=document.querySelector('#files'), chooser=document.querySelector('#chooser'), panel=document.querySelector('#tools-panel');
const get=id=>document.getElementById(id), params=new URLSearchParams(location.search);
const address='http://192.168.1.42:8080', fixture=[['Побережье.mp4',48.6,'frames/landscape.jpg'],['Путевые заметки.pdf',6.4],['Обложка.jpg',2.1,'music-art/blue.jpg'],['Маршрут.gpx',.12],['Текстура.png',7.8,'../assets/fjord.png'],['Аудиозапись.m4a',35.2],['Список вещей.txt',.0048],['Архив фотографий.zip',18.3],['Билеты.pdf',1.3],['Закат.jpg',4.2,'frames/landscape.jpg'],['Карта района.pdf',2.6],['Расписание.ics',.0104]];
const progress=[.62,1,1,.36,1,.22,1,0,.16,.32,.09,.05];
const scenes={rx:{wait:'Ожидание',pin:'Код подключения',active:'Загрузка',queue:'Подключение во время передачи',done:'Завершено',folder:'Системный файловый менеджер'},web:{empty:'Выбор файлов',pin:'Ввод кода',wrong:'Неправильный код',cancelled:'Отмена на устройстве',expired:'Время истекло',active:'Отправка',done:'Завершено',error:'Ошибка соединения'}};
let role=params.get('role')==='web'?'web':'rx',tv=params.get('device')!=='tablet',requestCode=localStorage.getItem('paperplane.files.ask')!=='off',files=[],signedIn=false,web='new',rx='wait',nextId=1,armed=null,prevNetwork=false;
let beforeTools=null,folderHandler=params.get('handler')!=='no',airplayFrame=null;
const gridScroll={rx:0,web:0};
let link=params.get('link')==='ethernet'?'ethernet':'wifi';
function networkName(){return link==='ethernet'?'Домашняя сеть':'Dom_5G'}
const dots=get('file-dots'),reduced=matchMedia('(prefers-reduced-motion:reduce)');
let paintHandle=0,paintTime=-Infinity;
function paintDots(time){
  paintHandle=0;if(dots.hidden||document.hidden||airplayFrame)return;
  if(time-paintTime>=110||reduced.matches){drawPaperplaneDots(dots,time*2,reduced.matches);paintTime=time}
  if(!reduced.matches)paintHandle=requestAnimationFrame(paintDots);
}
function syncDots(visible){
  dots.hidden=!visible;
  if(!visible){cancelAnimationFrame(paintHandle);paintHandle=0}
  else if(!paintHandle)paintHandle=requestAnimationFrame(paintDots);
}
for(const [target,event] of [[window,'resize'],[document,'visibilitychange'],[reduced,'change']])
  target.addEventListener(event,()=>{paintTime=-Infinity;syncDots(!dots.hidden)});
function openAirPlay(){
  if(airplayFrame)return;
  airplayFrame=el('iframe','airplay-frame loading');airplayFrame.title='AirPlay';
  airplayFrame.addEventListener('load',()=>{publishFileProgress();switchEmbeddedTab('air')});
  airplayFrame.src='index.html?filesTab=1&link='+link+'#ready';document.body.append(airplayFrame);root.inert=true;
}
let tabRun=0;
async function switchEmbeddedTab(direction){
  const frame=airplayFrame,run=++tabRun;
  if(!frame)return;
  frame.classList.remove('loading');
  if(!reduced.matches){
    frame.classList.add('switching');
    frame.contentWindow.postMessage({type:'paperplane:tab-motion',direction},'*');
    await animateEmbeddedPane(direction,direction==='air'?'out':'in');
  }
  if(run!==tabRun||frame!==airplayFrame)return;
  frame.classList.remove('switching');
  if(direction==='files'){
    frame.remove();airplayFrame=null;root.inert=false;beforeTools=null;render();
    root.querySelector('[aria-selected=true]')?.focus({preventScroll:true});
  }
}
function publishFileProgress(){
  if(!airplayFrame?.contentWindow)return;
  const active=files.some(f=>!f.err&&f.p<1);
  const {completed,ratio}=summary(files);
  airplayFrame.contentWindow.postMessage({type:'paperplane:file-progress',active,completed,total:files.length,ratio},'*');
}
window.addEventListener('message',e=>{
  if(!airplayFrame||e.source!==airplayFrame.contentWindow||e.data?.type!=='paperplane:resume-files')return;
  link=e.data.link==='ethernet'?'ethernet':'wifi';
  receiver=localStorage.getItem('paperplane.home.name')||receiver;
  switchEmbeddedTab('files');
});
let receiver=localStorage.getItem('paperplane.home.name')||'Гостиная';
function size(n){let i=0;while(n>=1000&&i<4){i++;n/=1000}return String(Math.round(n*10)/10).replace('.',',')+' '+['Б','КБ','МБ','ГБ','ТБ'][i]}
const plural=new Intl.PluralRules('ru');
function transferCount(saved,total,receiving){
  const form=plural.select(saved);
  const verb=receiving?(form==='one'?'Загружен':'Загружено'):(form==='one'?'Отправлен':'Отправлено');
  const noun=form==='one'?'файл':form==='few'?'файла':'файлов';
  return verb+' '+saved+' '+noun+(saved===total?'':' из '+total);
}
function el(tag,cls,txt){const n=document.createElement(tag);if(cls)n.className=cls;if(txt!=null)n.textContent=txt;return n}
function button(label,fn,cls=''){const n=el('button',cls,label);n.type='button';n.onclick=fn;return n}
function icon(key,cls=''){return paperplaneSymbol(key,cls)}
function sample(done=false){return fixture.map(([name,mb,img],i)=>({id:nextId++,name,size:Math.round(mb*1e6),img,p:done?1:progress[i],err:!done&&i===7}))}
function qr(){const n=el('img','qr');n.src='file-assets/qr.svg';n.alt='QR-код: '+address;return n}
function row(...nodes){const n=el('div','actions');n.append(...nodes);return n}
function center(head,detail,actions=[],leading=null){const n=el('section','center');if(leading)n.append(leading);n.append(el('h1','',head));if(detail)n.append(el('p','',detail));if(actions.length)n.append(row(...actions));root.append(n);return n}
function network(){prevNetwork=true;render()}
function makeFiles(input){return Array.from(input,f=>({id:nextId++,name:f.name,size:f.size,p:0,err:false,simulate:true,img:f.type.startsWith('image/')?URL.createObjectURL(f):null}))}
function filesFor(side){return side==='web'?files.filter(f=>!f.otherClient):files}
function afterRemoval(){
 rx=files.length?'active':'wait';
 web=filesFor('web').length?'active':'empty';
}
function beginPairing(){
 if(requestCode){rx=files.length?'queue':'pin';web='pin'}
 else{signedIn=true;afterRemoval()}
 render();
}
function cancelPairing(){signedIn=false;rx=files.length?'active':'wait';web='cancelled';render()}
window.addEventListener('message',e=>{
 const pin=root.querySelector('.pairing-frame');
 if(!pin||e.source!==pin.contentWindow)return;
 if(e.data?.type==='paperplane:cancel-pairing')cancelPairing();
 if(e.data?.type==='paperplane:show-tools')showTools();
});
function finishOrStop(){files=files.filter(f=>f.p===1||(role==='web'&&f.otherClient));armed=null;afterRemoval();render()}
function addFromWeb(input){
 const added=makeFiles(input);if(!added.length)return;
 files.push(...added);web=rx='active';render();
}
function choose(){chooser.click()}chooser.onchange=()=>{addFromWeb(chooser.files);chooser.value=''};
function tabs(){const tabs=el('div','tabs');tabs.setAttribute('role','tablist');const air=button('AirPlay',openAirPlay),file=button('Передать файлы',()=>{});if(tv)air.onfocus=openAirPlay;const ai=el('img');ai.src='file-assets/airplay.svg';ai.alt='';air.prepend(ai);file.prepend(icon('upload_file'));for(const [b,on] of [[air,false],[file,true]]){b.setAttribute('role','tab');b.setAttribute('aria-selected',String(on));tabs.append(b)}root.append(tabs);return file}
function waitView(){
 const selected=tabs(),n=el('section','center wait-section'),copy=el('div','wait-copy');
 copy.append(el('h1','','Сканируйте QR-код'));
 const code=el('figure','qr-caption');code.append(qr(),el('figcaption','',address));
 const net=el('p','wait-network','Устройство подключено к сети '),btn=button(networkName(),network,'net');
 let glyph;
 if(link==='ethernet')glyph=icon('ethernet');
 else{glyph=el('img');glyph.src='file-assets/wifi.svg';glyph.alt=''}
 btn.prepend(glyph);btn.setAttribute('aria-label','Настройки сети · '+networkName());net.append(btn);
 copy.append(net);n.append(copy,code);root.append(n);
 const controls=row(pinSwitch());controls.classList.add('wait-controls');if(folderHandler)controls.append(folderButton());root.append(controls);return selected;
}
function folderButton(){return button('Открыть папку',()=>{rx='folder';render()})}
function pinSwitch(){
 const sw=button('Запрашивать код',()=>{
   requestCode=!requestCode;localStorage.setItem('paperplane.files.ask',requestCode?'on':'off');
   sw.setAttribute('aria-checked',String(requestCode));
 },'switch');
 const lock=el('img');lock.src='file-assets/lock.svg';lock.alt='';sw.prepend(lock);sw.append(el('i'));
 sw.setAttribute('role','switch');sw.setAttribute('aria-checked',String(requestCode));return sw;
}
function browserPin(){
 const n=center('Введите код с устройства','чтобы передать на него файлы'),form=el('form','pin-form'),cells=el('div','pin-cells');
 cells.setAttribute('role','group');cells.setAttribute('aria-label','Четырёхзначный код');
 const error=el('p','pin-error',web==='wrong'?'Неправильный код':'');error.id='pin-error';error.setAttribute('role','status');
 const submit=el('button','primary','Подключиться');
 const inputs=[];
 function update(){submit.disabled=inputs.some(i=>!i.value)}
 function enter(text,k){
   const digits=text.replace(/[^0-9]/g,'');if(digits.length>=4)k=0;
   for(const digit of digits){if(k===4)break;inputs[k++].value=digit}
   error.textContent='';web='pin';update();inputs[Math.min(k,3)].focus();inputs[Math.min(k,3)].select()
 }
 for(let i=0;i<4;i++){
   const input=el('input');input.type='text';input.inputMode='numeric';input.autocomplete=i===0?'one-time-code':'off';
   input.setAttribute('aria-label','Цифра '+(i+1)+' из 4');input.setAttribute('aria-describedby',error.id);
   input.onfocus=()=>input.select();
   input.oninput=()=>{const v=input.value;input.value='';enter(v,i)};
   input.onpaste=e=>{e.preventDefault();enter(e.clipboardData.getData('text'),i)};
   input.onkeydown=e=>{if(e.key==='Backspace'){e.preventDefault();const k=input.value?i:Math.max(0,i-1);inputs[k].value='';error.textContent='';update();inputs[k].focus()}};
   inputs.push(input);cells.append(input);
 }
 form.onsubmit=e=>{e.preventDefault();if(inputs.map(i=>i.value).join('')==='4176'){signedIn=true;afterRemoval()}else web='wrong';render()};
 update();form.append(cells,error,submit);n.append(form);return inputs[0];
}
function summary(items=filesFor(role)){
  const completed=items.filter(file=>!file.err&&file.p===1).length;
  const totalBytes=items.reduce((total,file)=>total+file.size,0);
  const copiedBytes=items.reduce((total,file)=>total+Math.floor(file.size*file.p),0);
  const all=completed===items.length;
  return {
    all,completed,
    label:transferCount(completed,items.length,role==='rx'),
    amount:all?size(totalBytes):size(copiedBytes)+' из '+size(totalBytes),
    ratio:totalBytes?copiedBytes/totalBytes:Number(all&&items.length>0)
  };
}
function bar(value){const b=el('div','bar'),fill=el('i');b.setAttribute('role','progressbar');b.setAttribute('aria-valuenow',String(Math.round(value*100)));b.setAttribute('aria-label','Общий прогресс');fill.style.width=value*100+'%';b.append(fill);return b}
function cancelItem(f,keyboard){
 const index=filesFor(role).indexOf(f);if(index<0)return;
 files.splice(files.indexOf(f),1);armed=null;afterRemoval();
 render({removedIndex:index,reveal:keyboard});
}
function syncGridFade(grid) {
  const range=Math.max(0,grid.scrollHeight-grid.clientHeight);
  const position=Math.min(range,Math.max(0,grid.scrollTop));
  const depth = Math.min(32,position);
  grid.style.setProperty('--fade-depth', depth + 'px');
  grid.style.setProperty('--remaining-fade', Math.min(32,Math.max(0,range-position-0.5))+'px');
}
const viewportObserver=new ResizeObserver(entries=>{for(const entry of entries)syncGridFade(entry.target)});
function progressOutline(fraction){
  const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');
  svg.setAttribute('class','file-progress');svg.setAttribute('aria-hidden','true');
  for(const type of ['track','done']){
    const r=document.createElementNS(ns,'rect');r.setAttribute('class',type);
    r.setAttribute('x','2');r.setAttribute('y','2');r.style.width='calc(100% - 4px)';r.style.height='calc(100% - 4px)';
    r.setAttribute('rx','14');r.setAttribute('pathLength','100');
    if(type==='done')r.setAttribute('stroke-dasharray',String(fraction*100)+' 100');
    svg.append(r);
  }
  return svg;
}
function fileCard(f){const card=el('article','file'),busy=!f.err&&f.p<1;card.dataset.item=f.id;const thumb=el(busy?'button':'div','thumb');if(f.img){const im=el('img');im.alt='';im.src=f.img;thumb.append(im)}else thumb.append(icon('description'));
 if(role==='rx'&&tv&&!busy){thumb.tabIndex=0;thumb.dataset.file=f.id;thumb.setAttribute('aria-label',f.name+', '+(f.err?'Ошибка':size(f.size)))}
 if(busy){thumb.dataset.file=f.id;thumb.setAttribute('aria-label','Отменить загрузку '+f.name);const cancel=el('span','cancel-file');cancel.append(icon('close'));thumb.append(progressOutline(f.p),cancel);if(armed===f.id)thumb.classList.add('armed');let touch=false;thumb.onpointerdown=e=>{touch=e.pointerType==='touch'||e.pointerType==='pen'};thumb.onclick=e=>{const keyboard=e.detail===0;if(role==='web'&&touch&&!keyboard&&armed!==f.id){armed=f.id;card.parentElement.querySelector('.armed')?.classList.remove('armed');thumb.classList.add('armed');return}cancelItem(f,keyboard)}}
 const label=el('div','filename');label.append(el('span','',f.name));card.append(thumb,label,el('div',f.err?'size error':'size',f.err?'Ошибка':size(f.size)));return card}
function grid(){const g=el('div','grid');g.dataset.role=role;for(const f of filesFor(role))g.append(fileCard(f));return g}
function nearestFile(grid,index){
 if(!grid||index==null)return null;
 const cards=grid.children;
 for(let distance=0;distance<cards.length;distance++){
   for(const offset of distance?[distance,-distance]:[0]){
     const thumb=cards[Math.min(index,cards.length-1)+offset]?.querySelector('[data-file]');
     if(thumb)return thumb;
   }
 }
 return null;
}
function revealFile(thumb){
 const grid=thumb?.closest('.grid');if(!grid)return;
 const view=grid.getBoundingClientRect(),style=getComputedStyle(grid);
 const top=view.top+parseFloat(style.scrollPaddingTop),bottom=view.bottom-parseFloat(style.scrollPaddingBottom);
 const card=thumb.closest('.file').getBoundingClientRect();
 const item=card.height<=bottom-top?card:thumb.getBoundingClientRect();
 if(item.top<top)grid.scrollTop+=Math.floor(item.top-top);
 else if(item.bottom>bottom)grid.scrollTop+=Math.ceil(item.bottom-bottom);
 syncGridFade(grid);
}
function clearBatch(){files=role==='web'?files.filter(f=>f.otherClient):[];armed=null;afterRemoval();render()}
function dashboard(){const s=summary(),section=el('section',role==='rx'?'receiver':'browser-grid');section.append(grid());
 const cancel=button(s.all?'Готово':'Отменить всё',s.all?clearBatch:finishOrStop);cancel.dataset.batchAction='';
 if(role==='rx'){const side=el('aside','side');const status=el('div','summary');status.append(el('h2','',s.label),el('p','',s.amount),bar(s.ratio));const foot=el('footer'),slot=el('div','qr-slot');slot.append(qr());if(rx==='queue'){const pair=el('section','queue-pin');pair.append(el('p','','Введите код'),el('strong','','4176'),el('p','','в браузере, чтобы передать файлы'),button('Отменить',cancelPairing));foot.append(pair)}else foot.append(slot,el('p','',address));foot.append(pinSwitch());if(folderHandler)foot.append(folderButton());foot.append(cancel);side.append(status,foot);section.append(side)}
 else{const foot=el('footer','send-footer'),counts=el('div','counts'),cmd=el('div','commands');counts.append(el('strong','',s.label),el('span','',s.amount));const at=button('',choose,'iconbutton');at.setAttribute('aria-label','Прикрепить файлы');at.append(icon('attach_file'));cmd.append(at,cancel);foot.append(counts,bar(s.ratio),cmd);section.append(foot)}root.append(section)}
function render({removedIndex=null,reveal=false,newBatch=false}={}){
 if(airplayFrame){publishFileProgress();return}
 const previous=root.contains(document.activeElement)?document.activeElement:(root.contains(beforeTools)?beforeTools:null);
 const oldFocus=previous?.closest('[data-file]')?.dataset.file,oldAction=previous?.textContent;
 const oldGrid=root.querySelector('.grid');
 if(oldGrid)gridScroll[oldGrid.dataset.role]=oldGrid.scrollTop;
 if(newBatch||!files.length)gridScroll.rx=0;
 if(newBatch||!filesFor('web').length)gridScroll.web=0;
 viewportObserver.disconnect();root.replaceChildren();
 const receiverWait=role==='rx'&&rx==='wait';const ambient=!(role==='rx'&&['folder','pin'].includes(rx));root.classList.toggle('ambient',ambient);syncDots(ambient);document.body.classList.toggle('tv',role==='rx'&&tv);let focus=null;
 if(prevNetwork){
   const done=button('Готово',()=>{prevNetwork=false;render();root.querySelector('.net')?.focus()},'primary');
   center('Сеть и Интернет',(link==='wifi'?'Wi-Fi':'Ethernet')+' · '+networkName(),[done]);done.focus();return;
 }
 if(receiverWait)focus=waitView();else if(role==='rx'&&rx==='pin'){
   const frame=el('iframe','pairing-frame');frame.title='Код подключения';frame.src='index.html?filePin=1#pin';root.append(frame);
 }else if(role==='rx'&&rx==='folder'){
   const back=button('Назад',()=>{rx=files.length?'active':'wait';render();[...root.querySelectorAll('button')].find(b=>b.textContent==='Открыть папку')?.focus()});
   center('Системный файловый менеджер','Загрузки / Paperplane',[back]);back.focus();return;
 }else if(role==='web'&&web==='empty'){const drag=matchMedia('(any-pointer:fine)').matches&&'ondrop' in root;center(drag?'Перетащите или выберите файлы':'Выберите файлы','чтобы отправить их на «'+receiver+'»',[button('Выбрать файлы',choose,'primary')],icon('upload','hero-icon'))}
 else if(role==='web'&&['pin','wrong'].includes(web))focus=browserPin();
 else if(role==='web'&&web==='error')center('Что-то пошло не так','Проверьте соединение с сетью и брандмауэр',[button('Обновить',beginPairing,'primary')]);
 else if(role==='web'&&['expired','cancelled'].includes(web))center(web==='cancelled'?'Что-то пошло не так':'Подключение завершено',web==='cancelled'?'На устройстве отменили подключение':'Время для ввода кода истекло.',[button('Подключиться снова',beginPairing,'primary')]);
 else {if(role==='rx')tabs();dashboard()}
 const g=root.querySelector('.grid');
 if(g){
   g.scrollTop=gridScroll[role];
   if(role==='rx'&&tv&&summary().all)focus=root.querySelector('.side footer button');
   syncGridFade(g);
   viewportObserver.observe(g);
   g.addEventListener('scroll',()=>syncGridFade(g),{passive:true});
 }
 const restored=newBatch?null:root.querySelector('[data-file="'+oldFocus+'"]')||
   (oldFocus&&nearestFile(g,removedIndex))||
   (oldAction&&[...root.querySelectorAll('button')].find(b=>b.textContent===oldAction));
 if(panel.hidden&&(role==='rx'&&tv||focus||previous)){
   const target=(role==='web'?focus:null)||restored||focus||root.querySelector('[data-file],footer button');
   target?.focus({preventScroll:true});
   if(reveal)revealFile(target);
 }
}
// Only files selected by the visitor advance. The fixed Penpot examples stay at their illustrated positions.
setInterval(()=>{
 const active=files.filter(f=>f.simulate&&!f.err&&f.p<1);
 if(!active.length||document.hidden)return;
 for(const f of active)f.p=Math.min(1,f.p+0.04);
 if(airplayFrame){publishFileProgress();return}
 const g=root.querySelector('.grid');
 if(!g||!['active','queue'].includes(role==='rx'?rx:web))return;
 // Keep the scrolling surface and pressed controls mounted while the transfer advances.
 let finishedFocusIndex=null;
 for(const f of active){
   const card=g.querySelector('[data-item="'+f.id+'"]');if(!card)continue;
   if(f.p===1){
     if(card.contains(document.activeElement))finishedFocusIndex=filesFor(role).indexOf(f);
     if(armed===f.id)armed=null;
     card.replaceWith(fileCard(f));
   }else card.querySelector('.file-progress .done')?.setAttribute('stroke-dasharray',(f.p*100)+' 100');
 }
 const s=summary(),status=root.querySelector('.summary,.send-footer');
 status.querySelector('h2,strong').textContent=s.label;
 status.querySelector('p,.counts span').textContent=s.amount;
 const progress=status.querySelector('.bar');
 progress.setAttribute('aria-valuenow',String(Math.round(s.ratio*100)));progress.firstChild.style.width=s.ratio*100+'%';
 const action=root.querySelector('[data-batch-action]');
 if(s.all){action.textContent='Готово';action.onclick=clearBatch}
 if(finishedFocusIndex!==null)(nearestFile(g,finishedFocusIndex)||action).focus({preventScroll:true});
},350);
root.addEventListener('pointerdown',e=>{
 if(armed!==null&&!e.target.closest('.armed')){armed=null;root.querySelector('.armed')?.classList.remove('armed')}
});
function presets(side,k){
 k=({confirm:'pin',pending:'pin',denied:'cancelled'})[k]||k;
 role=side;prevNetwork=false;armed=null;files=[];rx='wait';web='new';signedIn=false;
 if(['active','queue','done','folder'].includes(k)){files=sample(k==='done');rx=k==='folder'?'folder':'active';web='active';signedIn=true}
 if(['pin','wrong','queue'].includes(k)){rx=k==='queue'?'queue':'pin';web=k==='wrong'?'wrong':'pin';signedIn=false}
 if(['error','cancelled','expired','empty'].includes(k)){web=k;signedIn=k==='empty'}
 if(role==='web'&&web==='new'){beginPairing();return}
 render({newBatch:true})
}
function choices(){get('scene').replaceChildren(...Object.entries(scenes[get('role').value]).map(([v,t])=>new Option(t,v)));get('format').parentElement.hidden=get('role').value==='web';get('handler-setting').hidden=get('role').value==='web'}
root.addEventListener('focusin',e=>{beforeTools=e.target});
function showTools(){panel.hidden=!panel.hidden;get('tools-open').setAttribute('aria-expanded',String(!panel.hidden));if(!panel.hidden){get('role').value=role;get('format').value=tv?'tv':'tablet';get('handler').value=folderHandler?'yes':'no';choices();get('scene').value=role==='rx'?rx:web;get('scene').focus()}else if(root.contains(beforeTools))beforeTools.focus()}
get('tools-open').onclick=showTools;get('role').onchange=choices;panel.onsubmit=e=>{e.preventDefault();panel.hidden=true;tv=get('format').value==='tv';folderHandler=get('handler').value==='yes';presets(get('role').value,get('scene').value)};
get('other').onclick=()=>{panel.hidden=true;role=role==='web'?'rx':'web';if(role==='web'&&!signedIn&&web==='new')beginPairing();else render()};get('incoming').onclick=()=>{panel.hidden=true;signedIn=false;beginPairing()};
root.ondragover=e=>{if(role==='web'&&(web==='empty'||web==='active')&&e.dataTransfer.types.includes('Files')){e.preventDefault();root.classList.add('drop')}};
root.ondragleave=()=>root.classList.remove('drop');root.ondrop=e=>{e.preventDefault();root.classList.remove('drop');if(role==='web'&&['empty','active'].includes(web))addFromWeb(e.dataTransfer.files)};
document.addEventListener('keydown',e=>{if(e.code==='KeyT'){e.preventDefault();showTools();return}if(!panel.hidden||role!=='rx'||!e.key.startsWith('Arrow'))return;const current=document.activeElement,origin=current.getBoundingClientRect(),cx=origin.x+origin.width/2,cy=origin.y+origin.height/2;const vertical=['ArrowDown','ArrowUp'].includes(e.key),sign=['ArrowRight','ArrowDown'].includes(e.key)?1:-1;
 const near=[...root.querySelectorAll('button,.thumb[tabindex]')].filter(n=>n!==current).map(n=>{const r=n.getBoundingClientRect(),dx=r.x+r.width/2-cx,dy=r.y+r.height/2-cy,dist=(vertical?dy:dx)*sign,offset=Math.abs(vertical?dx:dy);return {n,dist,score:dist+3*offset}}).filter(c=>c.dist>2).sort((a,b)=>a.score-b.score)[0];if(near){e.preventDefault();const tabs=near.n.closest('[role="tablist"]');
  const target=tabs&&!tabs.contains(current)?tabs.querySelector('[aria-selected="true"]'):near.n;
  target.focus({preventScroll:target.matches('.thumb')});revealFile(target)}});
presets(role,params.get('state')||(role==='rx'?'wait':'new'));
