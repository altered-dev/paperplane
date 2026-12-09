// Contract test of the bundled importer, including a resumed import over an existing page.
// The Figma editor additionally checks the native scene graph at the end of an actual run.
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readFile} from 'node:fs/promises';
import vm from 'node:vm';
let bundle=await readFile(new URL('code.js',import.meta.url),'utf8');
if(process.argv.includes('--sources')){
  const parts=await Promise.all(['kit.js','native.js','screens.part.js','wire.part.js','import.js'].map(n=>readFile(new URL(n,import.meta.url),'utf8')));
  const assetLine=bundle.split('\n',2)[1];
  assert.ok(assetLine.startsWith('const ASSETS='));
  bundle=assetLine+'\n'+parts.join('\n');
}
const collections=[],vars=[],known=new Map();
let seq=0,done,onFailure,ctx;
class Scene {
  constructor(type){this.type=type;this.name=type;this.id=String(++seq);this.children=[];this.reactions=[];this.layoutMode='NONE';this.x=0;this.y=0;this.width=100;this.height=100;this.fills=[];this.componentPropertyDefinitions={};known.set(this.id,this);}
  resize(w,h){assert.ok(w>0&&h>0);this.width=w;this.height=h;}
  appendChild(node){this.insertChild(this.children.length,node);}
  remove(){if(this.parent){const oi=this.parent.children.indexOf(this);if(oi!==-1)this.parent.children.splice(oi,1);this.parent=null;}}
  getPluginData(k){return this.pluginData&&this.pluginData[k]||'';}
  setPluginData(k,v){(this.pluginData||={})[k]=v;}
  insertChild(i,node){if(node.parent)node.parent.children.splice(node.parent.children.indexOf(node),1);this.children.splice(i,0,node);node.parent=this;}
  findAll(test){let found=[];for(const c of this.children){if(test(c))found.push(c);found=found.concat(c.findAll(test));}return found;}
  findOne(test){return this.findAll(test)[0]??null;}
  findAllWithCriteria({types}){return this.findAll(n=>types.includes(n.type));}
  clone(){
    const node=new Scene(this.type);
    for(const [prop,value] of Object.entries(this))if(!['id','type','children','parent'].includes(prop))node[prop]=structuredClone(value);
    for(const child of this.children)node.appendChild(child.clone());
    this.parent?.appendChild(node);return node;
  }
  get absoluteBoundingBox(){const p=this.parent&&this.parent.absoluteBoundingBox;return {x:this.x+(p?p.x:0),y:this.y+(p?p.y:0),width:this.width,height:this.height};}
  setBoundVariable(field,v){assert.ok(v&&v.id);(this.boundVariables||={})[field]=v.id;}
  addComponentProperty(label,type,value){this.componentPropertyDefinitions[label+'#id']={type,value};return label+'#id';}
  createInstance(){const n=create('INSTANCE');n.source=this;return n;}
  setProperties(props){assert.ok(this.source.componentPropertyDefinitions[Object.keys(props)[0]]);this.props=props;this.width=90+Object.values(props)[0].length*15;this.height=75;}
  async setReactionsAsync(r){assert.equal(new Set(r.map(x=>JSON.stringify(x.trigger))).size,r.length);this.reactions=r;}
}
const page=new Scene('PAGE');page.flowStartingPoints=[];page.selection=[];
const create=t=>{const n=new Scene(t);page.appendChild(n);return n;};
const figma={currentPage:page,createRectangle:()=>create('RECTANGLE'),createEllipse:()=>create('ELLIPSE'),createText:()=>create('TEXT'),createFrame:()=>create('FRAME'),createComponent:()=>create('COMPONENT'),
 createNodeFromSvg(svg){const node=create('VECTOR');node.vectorPaths=Array.from(svg.matchAll(/<path\b[^>]*?\sd="([^"]+)"/g),m=>({data:m[1]}));return node;},
 createComponentFromNode(n){assert.equal(n.type,'FRAME');n.type='COMPONENT';return n;},
 util:{solidPaint:c=>({type:'SOLID',color:c})}, createImage:bytes=>({hash:createHash('sha1').update(bytes).digest('hex')}),base64Decode:s=>Buffer.from(s,'base64'),
 loadFontAsync:async()=>{},listAvailableFontsAsync:async()=>['Regular','Medium'].flatMap(style=>['Manrope','Golos Text'].map(family=>({fontName:{family,style}}))),notify(){},viewport:{scrollAndZoomIntoView(){}},
 variables:{getLocalVariableCollectionsAsync:async()=>collections,getLocalVariablesAsync:async()=>vars,
  createVariableCollection(name){const c={id:'C'+collections.length,name,defaultModeId:'m',renameMode(){}};collections.push(c);return c;},
  createVariable(name,collection,resolvedType){const v={name,resolvedType,variableCollectionId:collection.id,id:'V'+vars.length,setValueForMode(m,d){this.value=d;}};vars.push(v);return v;}},
 closePlugin(m){if(m.startsWith('Готово'))done(m);else onFailure(Error(m));}
};
async function run(){
 const ended=new Promise((resolve,reject)=>{done=resolve;onFailure=reject;});
 ctx=vm.createContext({figma,console});new vm.Script(bundle).runInContext(ctx);
 return ended;
}
function validate(){
 const screens=page.children.filter(n=>/^(TV|Land|Port) \/ /.test(n.name));
 const catalog=Array.from(new vm.Script('Object.keys(SCREEN_CATALOG)').runInContext(ctx));
 const kit=new vm.Script('AIRPLAY_KIT').runInContext(ctx);
 const active=(root,pred)=>root.children.filter(n=>n.visible!==false&&n.getPluginData('ppPreviousLayout')!=='yes').flatMap(n=>[...(pred(n)?[n]:[]),...(n.type==='INSTANCE'?[]:active(n,pred))]);
 assert.equal(screens.length,catalog.length*3);
 const {rowGap,controlGap,sectionGap}=kit.layout.spacing;
 for(const frame of screens){
   const [device,key]=frame.name.split(' / ');
   for(const group of active(frame,n=>n.name==='Группа действий')){
     assert.equal(group.itemSpacing,controlGap,frame.name);
     assert.equal(group.counterAxisAlignItems,'CENTER',frame.name);
   }
   const withRows=['settings','pinOff','bgOff','permGranted','motion','motionOn','reduced','help','capabilities','kit'].includes(key);
   const rows=withRows?frame.children.filter(n=>n.getPluginData('ppManaged')==='yes'&&n.name.startsWith('→ ')&&n.type==='FRAME'&&n.height===(device==='TV'?88:96)&&n.width>=400):[];
   for(let i=1;i<rows.length;i++){
     assert.equal(rows[i].x,rows[0].x,frame.name);
     assert.equal(rows[i].y-rows[i-1].y-rows[i-1].height,rows[i].name.endsWith(' | Фон ожидания')?sectionGap:rowGap,frame.name);
   }
   if(key.startsWith('gallery')){
     const tiles=frame.children.filter(n=>n.name.startsWith('→ gallery'));
     assert.equal(tiles.length,6,frame.name);
     assert.equal(tiles[1].x-(tiles[0].x+tiles[0].width),controlGap,frame.name);
     const last=tiles[5],footer=frame.children.find(n=>n.name==='Группа действий');
     assert.equal(footer.y-(last.y+last.height),sectionGap,frame.name);
   }
 }
 for(const device of ['TV','Land','Port'])assert.deepEqual(screens.filter(n=>n.name.startsWith(device+' / ')).map(n=>n.name.split(' / ')[1]).sort(),[...catalog].sort());
 const materials=Array.from(new vm.Script('MATERIAL_TITLES').runInContext(ctx));
 assert.equal(page.children.filter(n=>n.name.startsWith('Движение / ')).length,materials.length*3);
 for(const f of screens.filter(f=>/ \/ gallery\d+ \/ /.test(f.name))){
   assert.deepEqual(active(f,n=>/^→ gallery\d+ \| /.test(n.name)).map(n=>n.name.split(' | ')[1]),materials);
 }
 for(const device of ['TV','Land','Port'])for(const [state,label] of [['map','AirPlay'],['kit','UI kit']]){
   const frame=screens.find(n=>n.name.startsWith(device+' / '+state+' / '));
   assert.equal(page.flowStartingPoints.filter(p=>p.nodeId===frame.id&&p.name===label+' · '+device).length,1);
 }
 assert.equal(new Set(page.flowStartingPoints.map(f=>f.nodeId)).size,page.flowStartingPoints.length);
 for(const key of ['receiver','toggle','material','play']){
   const revision=key==='receiver'?'paperplane-v3':'matte-v2';
   const masters=page.findAllWithCriteria({types:['COMPONENT']}).filter(n=>n.getPluginData('ppKitMaster')===key&&n.getPluginData('ppKitRevision')===revision);
   assert.equal(masters.length,1);
   const master=masters[0];assert.ok(master.children.length);
   assert.ok([master,...master.findAll(()=>true)].every(n=>!n.reactions.length));
   if(key!=='play')assert.ok(master.findOne(n=>n.type==='TEXT'&&n.componentPropertyReferences?.characters));
   if(key==='play')assert.ok(master.children.some(n=>n.name==='Матовая клавиша'&&n.visible!==false));
   if(key==='receiver'){
     const logo=active(screens.find(n=>n.name.startsWith('TV / home0 / ')),n=>n.name==='paperplane · знак')[0];
     const face=active(master,n=>n.name==='Шлифованный никель · гравировка')[0];
     assert.ok(logo.vectorPaths.length>0&&face.vectorPaths.length>logo.vectorPaths.length);
     for(const wing of logo.vectorPaths)assert.ok(face.vectorPaths.some(path=>path.data===wing.data),'engraved paperplane wing');
   }
 }
 assert.equal(screens.filter(n=>/ \/ home(\d+|Name) \/ /.test(n.name)&&n.children[0].fills[0].scaleMode==='CROP').length,(materials.length+1)*3);
 for(const f of screens.filter(n=>/ \/ home(\d+|Name) \/ /.test(n.name))){
   const [material,veil]=f.children;
   for(const layer of [material,veil]){assert.equal(layer.width,f.width);assert.equal(layer.height,f.height);assert.equal(layer.cornerRadius,0);assert.equal(layer.getPluginData('ppManaged'),'yes');}
   assert.ok(material.name.startsWith('Материал · '));assert.equal(veil.name,'Вуаль · читаемость интерфейса');assert.equal(veil.fills[0].type,'GRADIENT_LINEAR');
   assert.equal(active(f,n=>n.name==='Карточка приёмника').length,0,'floating card on '+f.name);
   assert.equal(active(f,n=>n.type==='TEXT'&&n.characters.toLowerCase()==='paperplane').length,1,'brand on '+f.name);
 }
 for(const f of screens.filter(n=>/ \/ (settings|pinOff|bgOff|permGranted|kit) \/ /.test(n.name))){
   assert.equal(active(f,n=>n.name==='Карточка приёмника').length,1,'receiver card in '+f.name);
 }
 for(const [index,title] of ['Матовая','Акцент'].entries()){
   const master=page.children.find(n=>n.type==='COMPONENT'&&n.name==='Paperplane · кнопка / '+title);
   const label=master.children.find(n=>n.type==='TEXT'&&n.componentPropertyReferences?.characters);
   assert.ok(Object.hasOwn(master.componentPropertyDefinitions,label.componentPropertyReferences.characters));
   assert.equal(master.cornerRadius,kit.radius.pill);assert.equal(master.fills[0].type,'GRADIENT_LINEAR');
   assert.equal(master.strokes.length,0);assert.equal(master.strokeWeight,0);
   assert.equal(label.fontName.family,kit.type.family);assert.equal(label.fontSize,kit.type.label);
   const gradient=master.fills[0].gradientStops;
   const toHex=({r,g,b})=>'#'+[r,g,b].map(v=>Math.round(v*255).toString(16).padStart(2,'0')).join('').toUpperCase();
   assert.deepEqual(Array.from(gradient,stop=>toHex(stop.color)),Array.from(kit.metal[index?'selected':'satin']));
 }
 for(const m of vars)assert.notEqual(m.value,undefined);
 const actions=rs=>rs.flatMap(a=>a.type==='CONDITIONAL'?a.conditionalBlocks.flatMap(b=>actions(b.actions)):[a]);
 for(const n of active(page,n=>n.reactions.length))for(const r of n.reactions.filter(r=>r.trigger.type!=='ON_HOVER'))for(const a of actions(r.actions)){
   if(a.type==='NODE')assert.ok(screens.includes(known.get(a.destinationId)));
   if(a.type==='SET_VARIABLE')assert.ok(vars.some(v=>v.id===a.variableId));
 }
 const tv=new Map(screens.filter(n=>n.name.startsWith('TV / ')).map(n=>[n.name.split(' / ')[1],n]));
 const links=screens.flatMap(f=>active(f,n=>n.name.startsWith('→ '))).length;
 const key=(k,code)=>tv.get(k).reactions.find(r=>r.trigger.type==='ON_KEY_DOWN'&&r.trigger.keyCodes.includes(code));
 const ids=(r)=>actions(r.actions).filter(a=>a.type==='NODE').map(a=>a.destinationId);
 const target=(k,code,to)=>assert.ok(key(k,code)&&ids(key(k,code)).includes(tv.get(to).id),k+' key '+code+' → '+to);
 for(const f of tv.values())assert.ok(key(f.name.split(' / ')[1],27));
 const ring=tv.get('home0').children.find(n=>n.name==='Фокус пульта · 0');
 assert.ok(ring&&ring.strokeAlign==='OUTSIDE'&&ring.strokeWeight===4&&ring.strokes[0].color===kit.color.mint&&ring.boundVariables.visible);
 assert.ok(active(tv.get('kit'),n=>n.name.startsWith('→ ')).length);target('kit',27,'map');
 const cards=active(tv.get('map'),n=>n.name.startsWith('→ '));
 assert.ok(cards.length>0);assert.ok(vars.some(v=>v.name==='focus'+(cards.length-1)));
 assert.equal(key('map',13).actions[0].conditionalBlocks.length,cards.length);
 for(const [k,hud,to] of [['videoclean','video','videopause'],['videoPauseClean','videopause','video'],['seriesClean','series','seriesPause'],['seriesPauseClean','seriesPause','series'],['unknownVideoClean','unknownVideo','unknownVideoPause'],['unknownVideoPauseClean','unknownVideoPause','unknownVideo'],['liveClean','live','live'],['liveUnknownClean','liveUnknown','liveUnknown']]){
   if(!tv.has(k)||!tv.has(to))continue;
   target(k,13,to);target(k,38,hud);target(k,40,hud);
   const click=active(tv.get(k),n=>n.name.startsWith('→ '+to+' | ')).find(n=>n.reactions.some(r=>r.trigger.type==='ON_CLICK'));
   assert.ok(click,k+' tap reveals HUD');
 }
 for(const [playing,paused,clean,pausedClean] of [['video','videopause','videoclean','videoPauseClean'],['series','seriesPause','seriesClean','seriesPauseClean'],['music','paused','musicclean','musicPauseClean'],['noart','noartPause','noartClean','noartPauseClean']]){
   const timed=tv.get(playing).reactions.find(r=>r.trigger.type==='AFTER_TIMEOUT');
   assert.equal(timed.trigger.timeout,5);assert.ok(ids(timed).includes(tv.get(clean).id));
   assert.ok(!tv.get(paused).reactions.some(r=>r.trigger.type==='AFTER_TIMEOUT'));
   target(playing,27,clean);target(paused,27,pausedClean);target(pausedClean,27,'home0');target(clean,27,'home0');
 }
 for(const f of screens)assert.equal(active(f,n=>n.type==='FRAME'&&/\| (Показать управление|Скрыть управление|Скрыть плеер)$/.test(n.name)).length,0,f.name);
 for(const k of ['music','video','series','live','mirrorVC','mirrorHC']){
   assert.equal(active(tv.get(k),n=>n.name==='→ home0 | Завершить трансляцию').length,1,k+' session action');
 }
 for(const label of ['Предыдущий трек','Следующий трек']){
   assert.equal(active(tv.get('music'),n=>n.name.endsWith(' | '+label)).length,1,label);
 }
 for(const music of screens.filter(n=>n.name.includes(' / music / '))){
   const [cover]=active(music,n=>n.type==='FRAME'&&n.name==='→ paused | Пауза'&&n.width>350);
   const trackKey=label=>active(music,n=>n.name.endsWith(' | '+label))[0];
   const previous=trackKey('Предыдущий трек'),next=trackKey('Следующий трек');
   assert.equal(cover.x-previous.x-previous.width,kit.layout.spacing.controlGap);
   assert.equal(next.x-cover.x-cover.width,kit.layout.spacing.controlGap);
   for(const key of [previous,next])assert.equal(key.y+key.height/2,cover.y+cover.height/2);
 }
 for(const [k,left,right] of [['videoclean','vback','vforward'],['seriesClean','seriesBack','seriesForward']]){
   if(tv.has(k)){target(k,37,left);target(k,39,right);}
 }
 for(const k of ['liveClean','liveUnknownClean','unknownVideoClean'])if(tv.has(k)){
   assert.ok(!key(k,37)&&!key(k,39),k+' must not expose seeking');
 }
 for(const [k,label,to] of [['music','Пауза','paused'],['paused','Продолжить','music']]){
    const cover=active(tv.get(k),n=>n.type==='FRAME'&&n.name==='→ '+to+' | '+label).find(n=>n.width>350);
    assert.ok(cover,'large central cover '+label);
    assert.ok(ids(key(k,13)).includes(tv.get(to).id));
    const first=key(k,13).actions[0].conditionalBlocks[0];
    assert.ok(actions(first.actions).some(a=>a.type==='NODE'&&a.destinationId===tv.get(to).id),'initial music focus covers '+label);
 }
 return {frames:screens.length,links,vars:vars.length,roots:page.children.length,total:page.findAll(()=>true).length};
}
console.log(await run());
const first=validate(),home=page.children.find(n=>n.name.startsWith('TV / home0 / ')),homeId=home.id;
// Simulate the first cloud upload: no pluginData, a rounded inset art plate, and no gradient veil.
const homePlate=home.children[0];homePlate.resize(1020,765);homePlate.cornerRadius=38;homePlate.x=868;homePlate.y=158;
home.children[1].remove();
for(const child of [home,...home.children]){child.setPluginData('ppMediaRevision','');child.setPluginData('ppManaged','');}
const authorBadge=create('FRAME');authorBadge.name='Авторская вставка';home.appendChild(authorBadge);
const authorLabel=create('TEXT');authorLabel.name='Примечание';authorLabel.characters='Гостиная';authorBadge.appendChild(authorLabel);
const master=page.children.find(n=>n.name==='Paperplane · кнопка / Акцент');
const label=master.children.find(n=>n.type==='TEXT');const definition=label.componentPropertyReferences.characters;
master.setPluginData('ppButtonStyle','');master.strokes=[figma.util.solidPaint('#DADBE3')];master.strokeWeight=1.5;
const oldKey=page.children.find(n=>n.getPluginData('ppKitMaster')==='play');
oldKey.setPluginData('ppKitRevision','');
const kitFrame=page.children.find(n=>n.name.startsWith('TV / kit / '));
kitFrame.setPluginData('ppMediaRevision','paperplane-material-kit-2026-11-v1');
const playSample=kitFrame.children.find(n=>n.name==='→ music | Продолжить');
for(const frame of [oldKey,playSample])frame.children.find(n=>n.name==='Матовая клавиша').name='Никелевая фаска и матовый центр';
const personalKitMaster=page.children.find(n=>n.getPluginData('ppKitMaster')==='receiver');
personalKitMaster.setPluginData('ppKitRevision','matte-v2');
personalKitMaster.name='Плашка команды';personalKitMaster.x=8724;
personalKitMaster.findOne(n=>n.type==='TEXT'&&n.characters==='Гостиная').characters='Студия';
const anchor=create('FRAME');anchor.name='Пользовательский кадр';const content=create('TEXT');content.characters='Сохранить';anchor.appendChild(content);
const owned=page.children.find(n=>n.name.startsWith('TV / music / ')),musicId=owned.id;
const oldPauseFrame=page.children.find(n=>n.name.startsWith('Land / paused / '));
const retired=create('FRAME');retired.name='→ hidden | Скрыть плеер';retired.setPluginData('ppManaged','yes');oldPauseFrame.appendChild(retired);
const custom=create('TEXT');custom.name='Заметка автора';custom.characters='Мой текст';owned.appendChild(custom);
const similar=create('TEXT');similar.name='AirPlay';similar.characters='Моя пометка к заголовку';owned.appendChild(similar);
const personalHover={trigger:{type:'ON_HOVER'},actions:[{type:'NODE',destinationId:anchor.id,transition:null,navigation:'NAVIGATE'}]};
await owned.setReactionsAsync([...owned.reactions,personalHover]);
owned.setPluginData('ppMediaRevision','');
// Remove only test-model rows to recreate the partially completed paperplane page.
const missing=page.children.filter(n=>n.name.startsWith('Port / ')).slice(8);
for(const n of missing){page.children.splice(page.children.indexOf(n),1);n.parent=null;}
for(const v of vars.filter(v=>/^help[MV]Text$/.test(v.name)))v.value='Текст предыдущего макета';
console.log(await run());
const resumed=validate();
assert.equal(retired.parent.getPluginData('ppPreviousLayout'),'yes');assert.equal(retired.parent.visible,false);
assert.equal(resumed.roots,first.roots+2);assert.equal(resumed.vars,first.vars);
assert.equal(resumed.links,first.links);assert.equal(resumed.frames,first.frames);
assert.equal(page.children.find(n=>n.name===home.name).id,homeId);
assert.equal(master.parent,page);assert.equal(label.parent,master);assert.equal(label.componentPropertyReferences.characters,definition);
assert.equal(personalKitMaster.x,8724);assert.equal(personalKitMaster.name,'Плашка команды');
assert.ok(personalKitMaster.findOne(n=>n.type==='TEXT'&&n.characters==='Студия'));
assert.equal(oldKey.getPluginData('ppKitRevision'),'matte-v2');
assert.ok(oldKey.children.some(n=>n.name==='Никелевая фаска и матовый центр'&&n.visible===false));
assert.ok(oldKey.children.some(n=>n.name==='Матовая клавиша'&&n.visible!==false));
for(const state of ['helpM','helpV']){
  const copy=page.children.find(n=>n.name.startsWith('TV / '+state+' / ')).findOne(n=>!!n.getPluginData('ppRoomTemplate'));
  assert.equal(vars.find(v=>v.name===state+'Text').value,copy.getPluginData('ppRoomTemplate'));
}
assert.equal(authorBadge.parent,home);assert.equal(authorLabel.parent,authorBadge);assert.ok(!authorLabel.boundVariables);
assert.ok(home.children.indexOf(authorBadge)>home.children.indexOf(home.children[1]));
const archivedHome=home.children.find(n=>n.getPluginData('ppPreviousLayout')==='yes');
assert.ok(archivedHome&&archivedHome.visible===false);assert.equal(homePlate.parent,archivedHome);
assert.equal(homePlate.x,868);assert.equal(homePlate.cornerRadius,38);
assert.equal(content.characters,'Сохранить');
assert.equal(owned.id,musicId);assert.equal(custom.parent,owned);assert.notEqual(custom.visible,false);
assert.equal(similar.parent,owned);assert.equal(similar.characters,'Моя пометка к заголовку');
assert.ok(owned.reactions.some(r=>r.trigger.type==='ON_HOVER'&&r.actions[0].destinationId===anchor.id));
const backup=owned.children.find(n=>n.getPluginData('ppPreviousLayout')==='yes');
assert.ok(backup&&!backup.visible&&backup.children.length);
console.log(await run());
assert.deepEqual(validate(),resumed);
console.log('Verified',resumed.frames,'catalog frames,',resumed.links,'active click targets, 18 motion plates, TV remote/cover/HUD routes,',missing.length,'restored portrait frames, untagged home migration, material master identity, idempotence and preserved foreign layers.');
