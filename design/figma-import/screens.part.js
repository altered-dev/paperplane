const MATERIAL_TITLES = ['Сатин','Ртуть','Прилив','Графит','Висмут','Вольфрам'];
const connectHint = room => 'Выберите «'+room+'» в AirPlay\nна iPhone, iPad или Mac.';
const SCREEN_CATALOG = {
  home0:'Ожидание · Сатин', home1:'Ожидание · Ртуть', home2:'Ожидание · Прилив', home3:'Ожидание · Графит',home4:'Ожидание · Висмут',home5:'Ожидание · Вольфрам',
  settings:'Настройки', music:'Музыка · управление', video:'Фильм · панель', map:'Карта сценариев',
  gallery0:'Фоны · Сатин',gallery1:'Фоны · Ртуть',gallery2:'Фоны · Прилив',gallery3:'Фоны · Графит',gallery4:'Фоны · Висмут',gallery5:'Фоны · Вольфрам',
  off:'Приёмник выключен',permission:'Фоновый показ',sys:'Разрешение Android',starting:'Включение',booterror:'Ошибка запуска',pin:'Код AirPlay',help:'Как подключиться',helpS:'Повтор экрана · справка',helpM:'Музыка · справка',helpV:'Видео · справка',
  rename:'Изменение имени',empty:'Пустое имя',long:'Слишком длинное имя',renamed:'Новое имя',homeName:'Ожидание · Кухня',pinOff:'Код выключен',bgOff:'Фоновый приём выключен',permGranted:'Разрешение получено',motion:'Движение · как в системе',motionOn:'Движение включено',reduced:'Движение уменьшено',confirm:'Подтверждение перезапуска',
  musicclean:'Музыка · без панели',paused:'Музыка · пауза',next:'Следующий трек',previous:'Предыдущий трек',musicseek:'Музыка · перемотка',nodacp:'Управление на iPhone',noart:'Без метаданных',hidden:'Плеер скрыт',
  videoclean:'Фильм · просмотр',videopause:'Фильм · пауза',vback:'Фильм · назад на 10 секунд',vforward:'Фильм · вперёд на 10 секунд',live:'Эфир · идёт передача',load:'Загрузка видео',buffer:'Буферизация',videoerror:'Ошибка видео',
  mirrorV:'Повтор · вертикальный источник',mirrorH:'Повтор · горизонтальный источник',mirrorVC:'Повтор · вертикальная панель',mirrorHC:'Повтор · горизонтальная панель',lost:'Связь прервана',
  series:'Сериал · панель',seriesClean:'Сериал · просмотр',seriesPause:'Сериал · пауза',seriesBack:'Сериал · назад на 10 секунд',seriesForward:'Сериал · вперёд на 10 секунд',
  liveClean:'Эфир · просмотр',liveUnknown:'Эфир · без программы',liveUnknownClean:'Эфир · без программы и панели',
  unknownVideo:'Видео · без длительности',unknownVideoClean:'Видео · без длительности и панели',unknownVideoPause:'Видео · без длительности на паузе',
  capabilities:'Справка · возможности AirPlay',helpVolume:'Справка · громкость',helpBackground:'Справка · фоновый приём',helpPlayback:'Справка · управление с iPhone',helpPhotos:'Справка · фотографии',
  musicDeclined:'Музыка · команда отклонена',streamTimeout:'Видео · источник не ответил',
  noartClean:'Музыка · без метаданных и панели',noartPause:'Музыка · пауза без метаданных',nodacpClean:'Музыка · управление на iPhone без панели',
  videoPauseClean:'Фильм · пауза без панели',seriesPauseClean:'Сериал · пауза без панели',
  unknownVideoPauseClean:'Видео · пауза без длительности и панели',
  musicPauseClean:'Музыка · пауза без панели',noartPauseClean:'Музыка · пауза без метаданных и панели',
  kit:'UI kit · Компоненты'
};
const PLAYER_TIMES={film:{duration:5580,initial:1104},series:{duration:1133,initial:406}};
function clockTime(seconds) {
  const hours=Math.floor(seconds/3600), minutes=Math.floor(seconds/60)%60;
  const minutePart=hours?hours+':'+String(minutes).padStart(2,'0'):String(minutes);
  return minutePart+':'+String(seconds%60).padStart(2,'0');
}
const PANEL_HIDE_MS=5000;
const PLAYING_CLEAN={
  video:'videoclean',series:'seriesClean',unknownVideo:'unknownVideoClean',
  music:'musicclean',next:'musicclean',previous:'musicclean',noart:'noartClean',nodacp:'nodacpClean',
  live:'liveClean',liveUnknown:'liveUnknownClean',mirrorVC:'mirrorV',mirrorHC:'mirrorH'
};
const PAUSED_CLEAN={videopause:'videoPauseClean',seriesPause:'seriesPauseClean',unknownVideoPause:'unknownVideoPauseClean',paused:'musicPauseClean',noartPause:'noartPauseClean'};
const MEDIA_BACK_CLEAN={...PLAYING_CLEAN,...PAUSED_CLEAN,vback:'videoclean',vforward:'videoclean',seriesBack:'seriesClean',seriesForward:'seriesClean',musicseek:'musicclean',musicDeclined:'musicclean'};
async function buildScreens(D, ONLY, ART, FJORD, BTN, $fig, force=false, trackVariant, musicPausedOverride) {
const catalog=SCREEN_CATALOG;
const keys = Object.keys(catalog), portrait=D===2, tv=D===0, W=portrait?1200:1920, H=portrait?1920:(tv?1080:1200), M=AIRPLAY_KIT.layout.side[D];
const format=['TV','Land','Port'][D], names=MATERIAL_TITLES;
const {color,type,metal,radius}=AIRPLAY_KIT;
const {ink,paper,mute,mint,surface:panel,line,warning}=color;
const {rowGap,controlGap,sectionGap}=AIRPLAY_KIT.layout.spacing;
const rowH=tv?88:96, rowStep=rowH+rowGap;
const paint=c=>[figma.util.solidPaint(c)];
function tx(s,x,y,w,size=32,color=paper,style='Regular',name=s){
  return $fig.text({name,characters:s,x,y,width:w,fontName:{family:type.family,style},fontSize:size,textAutoResize:'HEIGHT',lineHeight:{unit:'PERCENT',value:120},fills:paint(color)});
}
function box(n,x,y,w,h,c,r=0){return $fig.rectangle({name:n,x,y,width:w,height:h,cornerRadius:r,fills:paint(c)});}
function frame(n,x,y,w,h,children,c=ink,r=0){return $fig.frame({name:n,x,y,width:w,height:h,cornerRadius:r,clipsContent:true,fills:paint(c)},children);}
function image(n,hash,x,y,w,h,r=0){return $fig.rectangle({name:n,x,y,width:w,height:h,cornerRadius:r}).image(hash,'FILL');}
function link(id,label){return '→ '+id+' | '+label;}
function btn(label,id,x=0,y=0,hot=false){
  if(label==='Настройки')return playerKey('settings',id,x,y,label,hot,tv?80:96);
  const key=$fig.instance(BTN[hot?1:0],{name:link(id,label),x,y,props:{Label:label}});
  return tv?key:key.set({minHeight:96});
}
function hit(id,n,x,y,w,h){return $fig.rectangle({name:link(id,n),x,y,width:w,height:h,fills:[{type:'SOLID',color:{r:0,g:0,b:0},opacity:.001}]});}
const stack=(n,x,y,nodes,gap=17)=>$fig.autoLayout({name:n,x,y,layoutMode:'VERTICAL',itemSpacing:gap,fills:[]},nodes);
function actions(x,y,children,vertical=false){
  return $fig.autoLayout({name:'Группа действий',x,y,layoutMode:vertical?'VERTICAL':'HORIZONTAL',counterAxisAlignItems:'CENTER',itemSpacing:controlGap,fills:[]},children);
}
function saveCancel(x,y,save,cancel){
  return actions(x,y,[btn('Сохранить',save,0,0,true),btn('Отмена',cancel)]);
}
function stops(colors){return colors.map((c,i)=>'<stop offset="'+i/(colors.length-1)+'" stop-color="'+c+'"/>').join('');}
function foldedPlane(wing,fold,tip){
  return '<path d="M3 29 61 6 24 36Z" fill="'+wing+'"/><path d="M24 36 61 6 21 54Z" fill="'+fold+'"/><path d="M28 38 61 6 48 51Z" fill="'+tip+'"/>';
}
function brandMark(x,y,size=54){
  const svg='<svg xmlns="http://www.w3.org/2000/svg" width="'+size+'" height="'+size+'" viewBox="0 0 64 64"><defs><linearGradient id="wing" x2=".8" y2="1">'+stops([paper,color.silver,color.nickel])+'</linearGradient></defs>'+foldedPlane('url(#wing)',color.nickel,mint)+'</svg>';
  return $fig.svg(svg,{name:'paperplane · знак',x,y});
}
function brand(s='paperplane'){return [brandMark(M,56),tx(s,M+64,64,590,s==='paperplane'?34:type.label,paper,'Medium')];}
const title=(s,t)=>[...brand(),tx(s,M,portrait?196:144,W-M*2,type.title,paper,'Medium'),...(t?[tx(t,M,portrait?307:250,W-2*M,31,mute)]:[])];
function receiverPlate(name,x,y,w,h,kind='ready'){
  const ready=kind==='ready', pad=36;
  const flight='<g transform="translate('+(w-247)+' 14)"><path d="M0 96C42 96 86 44 115 57S97 97 87 72 134 61 175 32" fill="none" stroke="#464750" stroke-opacity=".52" stroke-width="2" stroke-dasharray="6 7" stroke-linecap="round"/><g transform="translate(165 1) scale(.72)">'+foldedPlane('#666770','#484950','#93949C')+'</g></g>';
  const svg='<svg xmlns="http://www.w3.org/2000/svg" width="'+w+'" height="'+h+'" viewBox="0 0 '+w+' '+h+'"><defs><linearGradient id="sheet" x1="0" y1="0" x2=".9" y2=".75"><stop stop-color="'+color.silver+'"/><stop offset=".45" stop-color="'+color.nickel+'"/><stop offset=".7" stop-color="#DEDBD9"/><stop offset="1" stop-color="'+color.nickel+'"/></linearGradient></defs><rect width="'+w+'" height="'+h+'" rx="'+radius.card+'" fill="url(#sheet)"/>'+flight+'<path d="M36 35h48" stroke="'+color.darkText+'" opacity=".48" stroke-width="2"/></svg>';
  const badgeY=ready?72:64, nameY=ready?128:109, nameSize=ready?type.display:type.title;
  const kids=[$fig.svg(svg,{name:'Шлифованный никель · гравировка',x:0,y:0}),
    $fig.ellipse({name:'Индикатор доступности',x:pad,y:badgeY+10,width:15,height:15,fills:paint(ink)}),
    $fig.ellipse({name:'Мятная линза',x:pad+4,y:badgeY+14,width:7,height:7,fills:paint(mint)}),
    tx(ready?'Готово к подключению':'Имя в AirPlay',pad+30,badgeY,w-pad*2-30,type.caption,color.darkText,'Medium'),
    tx(name,pad,nameY,w-pad*2,nameSize,color.darkText,'Medium')];
  if(ready)kids.push(tx(connectHint(name),pad,265,w-pad*2,32,color.darkText));
  return frame('Карточка приёмника',x,y,w,h,kids,color.nickel,radius.card);
}
function row(s,val,dest,x,y,w,focus=false){
  const pad=32,mid=rowH/2, toggle=['Запрашивать код','Принимать в фоне'].includes(s), on=val==='Включено';
  const kids=[tx(s,pad,mid-18,w*.55,29,paper,'Medium')];
  if(toggle){kids.push(frame('Переключатель · '+val,w-pad-80,mid-24,80,48,[$fig.ellipse({name:'Бегунок',x:on?38:6,y:6,width:36,height:36,fills:paint(on?ink:mute)})],on?mint:color.raised,24));}
  else if(['Подробнее','Инструкция','Справка'].includes(val))kids.push($fig.svg('<svg width="36" height="36" viewBox="0 0 36 36" xmlns="http://www.w3.org/2000/svg"><path d="m14 9 9 9-9 9" fill="none" stroke="#B8C5C5" stroke-width="2.7" stroke-linecap="round" stroke-linejoin="round"/></svg>',{name:'Открыть раздел',x:w-pad-36,y:mid-18}));
  else kids.push(tx(val,w*.61,mid-16,w*.39-pad,26,focus?mint:mute));
  return frame(link(dest,s),x,y,w,rowH,kids,focus?color.raised:panel,radius.row).set({strokes:paint(focus?mint:line),strokeWeight:focus?2:1});
}
function idle(k,state){
  const nm=state==='homeName'?'Кухня':'Гостиная',yy=Math.round(H * (portrait ? .55 : .39) / 8) * 8;
  const aw=portrait?880:1020,ax=portrait?(W-aw)/2:W-aw-32,ay=portrait?132:Math.round((H-aw*.75)/2);
  const art=image('Материал · '+names[k],ART[k],ax,ay,aw,aw*.75,38);
  const measure=W-2*M,actionY=H-(portrait?216:144),align={textAlignHorizontal:'CENTER'};
  return [art,...brand(),tx('Готово к подключению',M,yy-56,measure,type.caption,mint,'Medium').set(align),
    tx(nm,M,yy,measure,portrait?120:112,paper,'Medium','Название приёмника').set(align),
    tx(connectHint(nm),M,yy+(portrait?176:160),measure,36,paper,'Regular','Подключение через AirPlay').set(align),
    actions(M,actionY-(tv?40:48),[btn('Как подключиться','help',0,0,true),btn('Настройки','settings')])
      .set({primaryAxisSizingMode:'FIXED',primaryAxisAlignItems:'CENTER',width:measure})];
}
const info={
  off:['AirPlay на большом экране','Включите AirPlay, чтобы слушать музыку, смотреть видео или повторять экран iPhone.','Включить AirPlay','permission','Настройки','settings'],
  permission:['Принимать в фоне?','Разрешите paperplane показывать код и трансляцию поверх других приложений. Это можно включить и позже.','Настройки Android','sys','Позже','starting'],
  sys:['Показ поверх приложений','Разрешите paperplane открывать трансляцию, пока вы в другом приложении.','Разрешить','permGranted','Назад','permission'],
  starting:['Включаем AirPlay…',null,'Отменить','off'],
  booterror:['Не удалось включить AirPlay','Проверьте подключение к Wi-Fi и попробуйте снова.','Попробовать снова','starting','Настройки','settings'],
  helpS:['Повтор экрана','На iPhone откройте Пункт управления. Нажмите «Повтор экрана» и выберите «Гостиная».','К справке','help'],
  helpM:['Музыка с iPhone','Включите музыку на iPhone. В плеере нажмите AirPlay и выберите «Гостиная».','К справке','help'],
  helpV:['Видео с iPhone','Откройте видео на iPhone. В плеере нажмите AirPlay и выберите «Гостиная».','К справке','help'],
  confirm:['Завершить трансляцию?','Новые настройки вступят в силу после отключения.','Продолжить просмотр','videoclean','Завершить и сохранить','home0'],
  hidden:['Музыка продолжает играть',null,'Открыть плеер','music'],
  videoerror:['Видео не открылось','Откройте видео на iPhone и снова отправьте его через AirPlay.','К приёмнику','home0'],
  lost:['Связь прервалась','Убедитесь, что оба устройства в одной сети Wi-Fi. Затем снова выберите «Гостиная» в AirPlay.','К приёмнику','home0']
};
function form(k){
  const gap=AIRPLAY_KIT.layout.gutter[D],ww=portrait?W-2*M:Math.round((W-2*M+gap)*7/12-gap),y=portrait?664:264;
  const appearanceY=y+2*rowStep+rowH+sectionGap, listBottom=appearanceY+2*rowStep+rowH;
  const kids=[...title('Настройки'),
    row('Имя в AirPlay','Гостиная','rename',M,y,ww),
    row('Запрашивать код',k==='pinOff'?'Выключено':'Включено',k==='pinOff'?'settings':'pinOff',M,y+rowStep,ww),
    row('Принимать в фоне',k==='bgOff'?'Выключено':'Включено',k==='bgOff'?'settings':'bgOff',M,y+2*rowStep,ww),
    row('Фон ожидания','Выбрать','gallery0',M,appearanceY,ww),
    row('Движение','Выбрать','motion',M,appearanceY+rowStep,ww),
    row('Как подключиться','Справка','help',M,appearanceY+2*rowStep,ww)];
  const plateX=portrait?M:M+ww+gap,plateWidth=portrait?ww:W-M-plateX;
  kids.push(receiverPlate('Гостиная',plateX,portrait?328:y,plateWidth,portrait?290:336,'name'));
  const permissionY=portrait?listBottom+controlGap:y+336+controlGap;
  if(k!=='bgOff')kids.push(btn(k==='permGranted'?'Показ разрешён':'Показ поверх приложений','sys',plateX,permissionY));
  const footer=(portrait&&k!=='bgOff'?permissionY+96:listBottom)+sectionGap;
  kids.push(saveCancel(M,footer,'home0','home0'));return kids;
}
function editor(k){
  const v={rename:'Гостиная',empty:'',long:'Гостиная на солнечной стороне дома',renamed:'Кухня'}[k],ww=portrait?1056:1180,y=portrait?475:330;
  const issue=k==='empty'?'Введите имя устройства.':k==='long'?'Имя слишком длинное. Попробуйте короче, например «Кухня».':null;
  return [...title('Имя в AirPlay','Это имя появится в списке устройств AirPlay.'),
    frame(link('renamed','Ввести «Кухня»'),M,y,ww,106,[tx(v||'Например, Гостиная',30,24,ww-60,40,v?paper:mute)],panel,23).set({strokes:paint(issue?warning:mint),strokeWeight:3}),
    ...(issue?[tx(issue,M,y+118,ww,30,warning,'Regular','Ошибка имени')]:[]),
    saveCancel(M,y+192,issue?k:'homeName','settings'),
    frame('Клавиатура · состояние ввода',M,y+192+(tv?76:96)+sectionGap,ww,264,['Й Ц У К Е Н Г Ш Щ З Х Ъ','Ф Ы В А П Р О Л Д Ж Э','Я Ч С М И Т Ь Б Ю'].map((s,i)=>tx(s,32,32+i*72,ww-64,40,mute,'Medium').set({textAlignHorizontal:'CENTER'})),panel,30)];
}
function materialCard(i,selected,x,y,w,h){
  const compact=h<200,foot=compact?58:85,pad=compact?13:24;
  const kids=[image(names[i],ART[i],0,0,w,h-foot),tx(names[i],pad,h-foot+(compact?11:16),w-pad-(selected?43:10),compact?25:34,paper,'Medium')];
  if(selected)kids.push(tx('✓',w-(compact?36:62),h-foot+(compact?12:16),36,compact?23:32,mint));
  return frame(link('gallery'+i,names[i]),x,y,w,h,kids,panel,compact?radius.row:radius.card).set({strokes:paint(selected?mint:line),strokeWeight:selected?3:1});
}
function gal(k){
  const sel=Number(k.slice(-1)),items=title('Фон ожидания');
  const columns=portrait?2:3, gap=controlGap, ww=(W-2*M-(columns-1)*gap)/columns;
  const top=portrait?400:272,height=portrait?272:224;
  for(let i=0;i<names.length;i++){
    const x=M+i%columns*(ww+gap),y=top+Math.floor(i/columns)*(height+gap);
    items.push(materialCard(i,sel===i,x,y,ww,height));
  }
  const rows=Math.ceil(names.length/columns);
  items.push(saveCancel(M,top+rows*height+(rows-1)*gap+sectionGap,'home'+sel,'settings'));return items;
}
const mediaKeySize=tv?80:96;
const transportY=H-(tv?64:portrait?112:96)-mediaKeySize;
function music(k){
  const anonymous=k.startsWith('noart'), remote=k.startsWith('nodacp'), paused=musicPausedOverride??(k==='paused'||/pause/i.test(k)), compact=/clean$/i.test(k);
  const toggleTarget=anonymous?(paused?'noart':'noartPause'):(paused?'music':'paused');
  const alternate=trackVariant===undefined?k==='next':trackVariant===1;
  const previous=trackVariant===undefined?k==='previous':trackVariant===2;
  const track=anonymous?'Музыка с iPhone':alternate?'Тихая орбита':previous?'Вечер на побережье':'Полярный свет';
  const artist=anonymous?'':alternate?'Студия Форма':'Северный ансамбль';
  const artwork=anonymous?ART[3]:alternate?ART[0]:previous?ART[2]:FJORD;
  const {controlGap,rowGap,sectionGap}=AIRPLAY_KIT.layout.spacing;
  const size=portrait?736:tv?496:544, left=(W-size)/2;
  const titleSize=portrait?60:48,artistSize=portrait?40:32;
  const titleH=Math.round(titleSize*1.2),artistH=Math.round(artistSize*1.2),artGap=portrait?sectionGap:controlGap;
  const groupH=titleH+rowGap+artistH+artGap+size, headerEnd=portrait?128:112;
  const titleY=Math.round((headerEnd+transportY-groupH)/(2*AIRPLAY_KIT.layout.step))*AIRPLAY_KIT.layout.step;
  const artistY=titleY+titleH+rowGap,top=artistY+artistH+artGap;
  const centerText=(s,y,w,z,color=paper,style='Regular')=>tx(s,(W-w)/2,y,w,z,color,style).set({textAlignHorizontal:'CENTER'});
  const tint=image('Рассеянный цвет обложки',artwork,-80,-80,W+160,H+160).set({effects:[{type:'LAYER_BLUR',radius:86,visible:true}]});
  const kids=[tint,box('Тон музыкального фона',0,0,W,H,ink).set({opacity:.78}),...brand('Музыка'),
    centerText(track,titleY,portrait?W-2*M:1440,titleSize,paper,'Medium')];
  if(artist)kids.push(centerText(artist,artistY,W-2*M,artistSize,mute));
  if(remote&&compact)kids.push(hit('nodacp','Показать действия сеанса',0,0,W,H));
  if(!tv&&!remote)kids.push(hit(toggleTarget,paused?'Возобновить касанием':'Приостановить касанием',0,0,W,H));
  const artKids=[image('Обложка',artwork,0,0,size,size,22)];
  if(!anonymous){artKids.push(tx(alternate?'Форма':'Север',32,30,size-64,portrait?27:22,'#EAFBF5','Medium'));}
  const coverName=remote?'Обложка трека':link(toggleTarget,paused?'Продолжить':'Пауза');
  kids.push(frame(coverName,left,top,size,size,artKids,panel,radius.row));
  if(!remote&&!compact){
    const arrowY=top+(size-mediaKeySize)/2;
    kids.push(control('prev','previous',left-controlGap-mediaKeySize,arrowY,false),
      control('next','next',left+size+controlGap,arrowY,false));
  }
  if(remote)kids.push(centerText('Меняйте треки и ставьте музыку на паузу на iPhone.',top+size+sectionGap,W-2*M,30,mint).set({name:'Управление на iPhone'}));
  if(k==='musicseek')kids.push(frame('Подтверждение перемотки',left+16,top+size-84,size-32,66,[tx('Перемотка вперёд',9,17,size-50,25,paper,'Medium').set({textAlignHorizontal:'CENTER'})],'#112425',22));
  if(compact)return kids;
  if(!remote)kids.push(playbackKey(toggleTarget,paused,(W-mediaKeySize)/2,transportY));
  kids.push(playerKey('stop','home0',W-M-mediaKeySize,transportY,'Завершить трансляцию',false,mediaKeySize));
  return kids;
}
const paths={prev:'M5 5v18m17-18L9 14l13 9z',next:'M23 5v18M6 5l13 9-13 9z',play:'M8 5l15 9-15 9z',pause:'M10 6v16m8-16v16',
  stop:'M5 5h18v18H5z M11 11h6v6h-6z',settings:'M3 7h9m6 0h7M3 14h3m6 0h13M3 21h13m6 0h3 M15 4v6M9 11v6m10 1v6'};
function playerKey(symbol,target,x,y,label,hot=false,size=96) {
  const radius=symbol==='stop'?Math.round(size*.29):Math.round(size/2);
  const glyph=hot?color.darkText:paper;
  const face=box('Матовая клавиша',0,0,size,size,hot?mint:color.raised,radius);
  const icon=Math.round(size*.45);
  const mark=$fig.svg('<svg width="'+icon+'" height="'+icon+'" xmlns="http://www.w3.org/2000/svg" viewBox="0 0 28 28"><path d="'+paths[symbol]+'" fill="none" stroke="'+glyph+'" stroke-width="'+(symbol==='pause'?3.8:1.9)+'" stroke-linecap="round" stroke-linejoin="round"/></svg>',{name:label,x:(size-icon)/2,y:(size-icon)/2-1});
  return frame(link(target,label),x,y,size,size,[face,mark],ink,radius);
}
function control(s,target,x,y,hot){
  return playerKey(s,target,x,y,{prev:'Предыдущий трек',next:'Следующий трек',play:'Продолжить',pause:'Пауза'}[s],hot,hot?98:tv?80:96);
}
function veil(name,y,height,top,bottom) {
  return $fig.rectangle({name,x:0,y,width:W,height,fills:[{type:'GRADIENT_LINEAR',
    gradientTransform:[[0,1,0],[-1,0,1]],gradientStops:[
      {position:0,color:{r:.018,g:.028,b:.03,a:top}},
      {position:1,color:{r:.018,g:.028,b:.03,a:bottom}}
    ]}]});
}
function sourceFrame(ratio,verticalClock=false) {
  const width=Math.round(Math.min(W,H*ratio)),height=Math.round(width/ratio),x=(W-width)/2,y=(H-height)/2;
  const layers=[box('Поля исходного кадра',0,0,W,H,'#080B0D'),image('Демонстрационный кадр',FJORD,x,y,width,height)];
  if(verticalClock)layers.push(tx('07:42',x+width*.12,y+height*.17,width*.8,width*.18,'#FFFFFF','Medium'));
  return layers;
}
function centerLine(value,y,size,color=paper,style='Medium',name=value) {
  return tx(value,M,y,W-2*M,size,color,style,name).set({textAlignHorizontal:'CENTER'});
}
function playbackKey(target,paused,x,y) {
  return playerKey(paused?'play':'pause',target,x,y,paused?'Продолжить':'Пауза',true,mediaKeySize);
}
function railTrack(x,y,width,fraction){
  return [box('Длительность',x,y,width,8,line,4),box('Позиция',x,y,width*fraction,8,paper,4),box('Бегунок',x+width*fraction-5,y-9,10,26,mint,5)];
}
function timeRail(t,position,x,y,width,target) {
  const {controlGap,rowGap}=AIRPLAY_KIT.layout.spacing;
  const end=x+width,marker=x+width*position/t.duration;
  const labelX=Math.max(x,Math.min(end-160,marker-80));
  const remainingX=end+controlGap,hitHeight=tv?56:96;
  const track=[...railTrack(x,y,width,position/t.duration),
    tx(clockTime(position),labelX,y+8+rowGap,160,27,paper,'Medium','Время у бегунка').set({textAlignHorizontal:'CENTER'}),
    tx('−'+clockTime(t.duration-position),remainingX,y-12,W-x-remainingX,27,mute,'Medium','Оставшееся время').set({textAlignHorizontal:'RIGHT'}),
    hit(target,'Перемотать по шкале',x,y+4-hitHeight/2,width,hitHeight)];
  return track;
}
function film(k) {
  if(k==='load'||k==='buffer'){
    const a=k==='load'?[box('До первого кадра',0,0,W,H,ink)]:sourceFrame(1920/804);
    a.push(frame('Загрузка',W/2-340,H/2-76,680,152,[$fig.svg('<svg width="64" height="64" xmlns="http://www.w3.org/2000/svg"><circle cx="32" cy="32" r="24" fill="none" stroke="#445450" stroke-width="5"/><path d="M32 8a24 24 0 0 1 24 24" fill="none" stroke="#A2F7D4" stroke-width="5" stroke-linecap="round"/></svg>',{name:'Индикатор',x:33,y:45}),tx(k==='buffer'?'Подгружаем видео…':'Загружаем видео…',126,48,535,35,paper,'Medium')],panel,34));return a;
  }
  if(k.startsWith('mirror')){
    const vertical=k.includes('V'),a=sourceFrame(vertical?9/16:16/9,vertical);
    if(k.endsWith('C')){
      const veilY=transportY-AIRPLAY_KIT.layout.spacing.sectionGap*2;
      a.push(veil('Подложка панели',veilY,H-veilY,0,.98),tx('Повтор экрана',M,transportY+(mediaKeySize-48)/2,675,40,paper,'Medium'));
      a.push(playerKey('stop','home0',W-M-mediaKeySize,transportY,'Завершить трансляцию',false,mediaKeySize));
    } else {
      a.push(hit(k+'C','Показать действия сеанса',0,0,W,H));
    }
    return a;
  }
  const series=k.startsWith('series'),live=k.startsWith('live'),unknown=k.startsWith('unknownVideo');
  const isFilm=!series&&!live&&!unknown,paused=/pause/i.test(k),hidden=/clean/i.test(k);
  const base=series?'series':live?(k.startsWith('liveUnknown')?'liveUnknown':'live'):unknown?'unknownVideo':'video';
  const pausedKey=series?'seriesPause':unknown?'unknownVideoPause':'videopause';
  const a=sourceFrame(isFilm?1920/804:16/9);
  if(hidden){
    a.push(hit(live||paused?base:pausedKey,live?'Показать действия сеанса':paused?'Возобновить касанием':'Приостановить касанием',0,0,W,H));
    return a;
  }

  const {controlGap,rowGap,sectionGap}=AIRPLAY_KIT.layout.spacing;
  const barY=transportY-sectionGap-32-rowGap-8;
  const panelY=live||unknown?transportY-sectionGap*2:barY-sectionGap*3;
  a.push(veil('Дымчатое затемнение',panelY,H-panelY,0,.99),veil('Затемнение заголовка',0,portrait?482:384,.84,0));
  if(live){
    const known=base==='live',by=portrait?192:64,titleSize=portrait?64:68;
    const hY=by+Math.round(32*1.2)+rowGap;
    a.push(centerLine('Север ТВ',by,32,mint,'Medium','Название канала'),
      centerLine(known?'Путешествие к фьордам':'Прямой эфир',hY,titleSize,paper,'Medium','Название передачи'));
    if(known){
      const w=448,h=64,x=(W-w)/2,y=hY+Math.round(titleSize*1.2)+controlGap;
      const textW=136,barW=w-textW-controlGap*3,barX=x+controlGap,barY=y+(h-6)/2;
      a.push(box('Подложка индикатора эфира',x,y,w,h,'#1D2B2D',h/2),
        box('Ход передачи',barX,barY,barW,6,'#728582',3),box('Прошло в передаче',barX,barY,barW*.63,6,mint,3),
        tx('Ещё 12 мин',barX+barW+controlGap,y+(h-31)/2,textW,26,paper,'Medium','Остаток передачи').set({textAlignHorizontal:'RIGHT'}));
    }
    a.push(playerKey('stop','home0',W-M-mediaKeySize,transportY,'Завершить трансляцию',false,mediaKeySize));
    return a;
  }
  const name=series?'У кромки льда':unknown?'Видео с iPhone':'Северный берег';
  if(!tv)a.push(hit(paused?base:pausedKey,paused?'Возобновить касанием':'Приостановить касанием',0,0,W,H));
  const titleY=portrait?232:64,titleSize=portrait?76:72;
  a.push(centerLine(name,titleY,titleSize,paper,'Medium','Название видео'));
  if(series)a.push(centerLine('Сезон 2 · Серия 8 · Линия прибоя',titleY+Math.round(titleSize*1.2)+rowGap,34,paper,'Medium','Эпизод'));
  const back=series?'seriesBack':'vback',forward=series?'seriesForward':'vforward';
  const delta=k===back?-10:k===forward?10:0;
  if(unknown)a.push(tx('01:18',M,transportY+(mediaKeySize-41)/2,260,34,paper,'Medium','Время воспроизведения'));
  else {
    const t=series?PLAYER_TIMES.series:PLAYER_TIMES.film;
    a.push(...timeRail(t,t.initial+delta,M,barY,W-2*M-controlGap-(portrait?152:136),forward));
  }
  if(delta){
    a.push(frame('Отклик перемотки',W/2-117,H/2-56,234,112,[tx(delta<0?'−10 с':'+10 с',30,24,174,46,mint,'Medium').set({textAlignHorizontal:'CENTER'})],panel,56));
  }
  a.push(playbackKey(paused?base:pausedKey,paused,(W-mediaKeySize)/2,transportY));
  a.push(playerKey('stop','home0',W-M-mediaKeySize,transportY,'Завершить трансляцию',false,mediaKeySize));return a;
}
function kitScreen(){
  const gutter=AIRPLAY_KIT.layout.gutter[D],col=portrait?W-2*M:(W-2*M-gutter)/2,primaryY=portrait?328:272,second=portrait?M:M+col+gutter;
  const sections=[...brand(),tx('UI kit',M,portrait?169:132,W-2*M,type.title,paper,'Medium'),
    receiverPlate('Гостиная',M,primaryY,col,portrait?295:286,'name')];
  const matY=portrait?690:627,swatchY=portrait?1003:932;
  sections.push(tx('Материалы',M,matY-56,col,type.body,paper,'Medium'));
  const cw=(col-24)/3;
  for(let i=0;i<names.length;i++)sections.push(materialCard(i,i===1,M+i%3*(cw+12),matY+Math.floor(i/3)*118,cw,106));
  sections.push(tx('Палитра',M,swatchY-70,col,type.body,paper,'Medium'));
  const tones=[['Графит',ink],['Матовый',color.raised],['Никель',color.nickel],['Мята',mint],['Ошибка',warning]],sw=(col-48)/tones.length;
  for(let i=0;i<tones.length;i++){
    const [label,c]=tones[i],x=M+i*(sw+12);
    sections.push(box('Цвет · '+label,x,swatchY,sw,12,c,6).set({strokes:paint(line),strokeWeight:1}),tx(label,x,swatchY+23,sw,type.caption,mute));
  }
  const listY=portrait?1182:330;
  sections.push(tx('Настройки',second,listY-62,col,type.body,paper,'Medium'),
    row('Имя в AirPlay','Гостиная','rename',second,listY,col,true),
    row('Запрашивать код','Включено','pinOff',second,listY+rowStep,col),
    actions(second,listY+rowStep+rowH+controlGap,[btn('К приёмнику','home0',0,0,true),btn('Сменить фон','gallery0')]));
  const playY=portrait?1604:753;
  const sideKey=tv?80:96, centreKey=98,centreY=playY+centreKey/2,playX=second+sideKey+controlGap;
  sections.push(tx('Управление плеером',second,playY-71,col,type.body,paper,'Medium'),
    control('prev','previous',second,centreY-sideKey/2,false),control('play','music',playX,playY,true),control('next','next',playX+centreKey+controlGap,centreY-sideKey/2,false),
    playerKey('stop','home0',second+col-sideKey,centreY-sideKey/2,'Завершить трансляцию',false,sideKey),
    ...railTrack(second,playY+163,col,.43),
    tx('18:24',second,playY+190,130,type.caption,paper,'Medium'),tx('−1:14:36',second+col-130,playY+190,130,type.caption,mute).set({textAlignHorizontal:'RIGHT'}));
  return sections;
}
function body(k){
  if(k==='kit')return kitScreen();
  if(k==='helpM'||k==='helpV'){
    const musicGuide=k==='helpM',[heading,connect]=info[k];
    const playback=musicGuide
      ?(tv?'Нажмите OK на обложке для паузы. Стрелки рядом с обложкой переключают треки. Для перемотки используйте кнопки пульта.':'Коснитесь обложки для паузы. Два касания у края перематывают трек. Стрелки рядом с обложкой переключают треки.')
      :(tv?'Нажмите OK на кадре для паузы. Если видео можно перематывать, кнопки перемотки на пульте сдвигают его на 10 секунд.':'Коснитесь кадра для паузы. Если видео можно перематывать, два касания слева вернут на 10 секунд назад, а справа — перенесут вперёд.');
    const measure=portrait?W-2*M:1320;
    return [...title(heading),stack('Инструкция',M,portrait?416:304,[
      tx(connect,0,0,measure,type.body,paper),
      stack('Управление',0,0,[tx(tv?'С пульта':'На планшете',0,0,measure,type.body,mint,'Medium'),tx(playback,0,0,measure,type.body,mute)],rowGap),
      btn('К справке','help',0,0,true)],sectionGap)];
  }
  if(k==='capabilities'){
    const entries=[['Громкость музыки','helpVolume'],['Возврат к сеансу','helpBackground'],['Видео с iPhone','helpPlayback'],['Показ фотографий','helpPhotos']];
    const y=portrait?490:345;
    return [...title('Возможности AirPlay'),...entries.map(([name,dest],i)=>row(name,'Подробнее',dest,M,y+i*rowStep,portrait?1056:1150,i===0)),btn('К справке','help',M,y+3*rowStep+rowH+sectionGap)];
  }
  const guides={
    helpVolume:['Громкость музыки','Чтобы сделать музыку тише или громче, передвиньте ползунок громкости в плеере на iPhone.'],
    helpBackground:['Возврат к сеансу','Включите «Принимать в фоне» и разрешите показ поверх приложений. Вернуться к трансляции можно через уведомление AirPlay.'],
    helpPlayback:['Видео с iPhone','Ставьте видео на паузу и продолжайте просмотр в плеере на iPhone. Для перемотки выберите место на шкале, если она доступна. Защищённые от копирования видео через этот приёмник не воспроизводятся.'],
    helpPhotos:['Показ фотографий','На iPhone откройте Пункт управления и нажмите «Повтор экрана». Выберите приёмник, затем откройте снимок в приложении «Фото». Листайте фотографии на iPhone.']
  };
  if(guides[k]){
    const [heading,body]=guides[k];
    return [...title(heading),stack('Инструкция',M,portrait?416:304,[tx(body,0,0,portrait?W-2*M:1320,40,paper),btn('К возможностям','capabilities',0,0,true)],sectionGap)];
  }
  if(k==='musicDeclined'){
    const w=portrait?W-2*M:600;
    const osd=frame('Команда источнику',portrait?M:W-M-w,portrait?116:52,w,108,[
      tx('Не удалось поставить на паузу',24,14,w-48,30,paper,'Medium'),
      tx('Попробуйте на iPhone.',24,58,w-48,28,mute)
    ],panel,19);
    return [...music('music'),osd];
  }
  if(k==='streamTimeout')return [...title('Видео не загрузилось'),tx('Проверьте, играет ли видео на iPhone. Если да, отправьте его через AirPlay ещё раз.',M,portrait?485:345,portrait?1020:1360,42,paper),btn('К приёмнику','home0',M,portrait?1230:795,true)];
  if(k.startsWith('home'))return idle(k==='homeName'?0:Number(k.slice(-1)),k);
  if(k.startsWith('gallery'))return gal(k);
  if(['settings','pinOff','bgOff','permGranted'].includes(k))return form(k);
  if(['rename','empty','long','renamed'].includes(k))return editor(k);
  if(['music','musicclean','musicPauseClean','paused','next','previous','musicseek','nodacp','noart','noartPause','noartPauseClean','nodacpClean','noartClean'].includes(k))return music(k);
  if(k.startsWith('mirror')||k.startsWith('series')||k.startsWith('live')||k.startsWith('unknownVideo')||['video','videoclean','videopause','videoPauseClean','vback','vforward','load','buffer'].includes(k))return film(k);
  if(k==='pin'){
    const y=portrait?588:278,cardW=portrait?W-2*M:1230,cardH=portrait?407:384;
    const codePlate=frame('Панель подключения',M,y,cardW,cardH,[
      box('Индекс подключения',40,37,49,5,mint,2),tx('Код AirPlay',40,65,cardW-80,type.body,mint,'Medium'),
      tx('0 8 4 2',36,125,cardW-72,portrait?166:182,paper,'Medium'),
      box('Кромка',40,cardH-37,cardW-80,1,line)],panel,radius.card);
    return [...brand(),codePlate,tx('Введите код на iPhone, iPad или Mac.',M,y+cardH+36,portrait?1000:1330,type.body,mute,'Regular','Подсказка к коду'),btn('Отменить','home0',M,portrait?1310:844)];
  }
  if(k==='help'){
    const y=portrait?502:348, topics=['Повтор экрана','Музыка','Видео','Возможности AirPlay'];
    return [...title('Как подключиться','Подключите оба устройства к одной сети Wi-Fi.'),
      ...topics.map((s,i)=>row(s,i===3?'Подробнее':'Инструкция',['helpS','helpM','helpV','capabilities'][i],M,y+i*rowStep,portrait?1056:1150,!i)),
      btn('Назад','home0',M,y+3*rowStep+rowH+sectionGap)];
  }
  if(['motion','motionOn','reduced'].includes(k)){
    const ids=['motion','motionOn','reduced'],y=portrait?504:375;
    return [...title('Движение'),...['Как в системе','Включено','Уменьшено'].map((s,i)=>row(s,k===ids[i]?'Выбрано':'',ids[i],M,y+rowStep*i,portrait?1056:1150,k===ids[i])),
      saveCancel(M,y+2*rowStep+rowH+sectionGap,'home0','settings')];
  }
  if(k==='map'){
    const routes=[['Запуск','off'],['Настройки','settings'],['Фильм','video'],['Сериал','series'],['Прямой эфир','live'],['Музыка','music'],['Подключение с кодом','pin'],['Подключение без кода','videoclean'],['Вертикальный экран','mirrorV'],['Горизонтальный экран','mirrorH'],['Ошибка видео','videoerror'],['Буферизация','buffer'],['Восстановить связь','lost'],['Музыка без DACP','nodacp'],['Галерея фонов','gallery0'],['Без метаданных','noart'],['Включение с ошибкой','booterror'],['Поток без длительности','unknownVideo'],['Эфир без программы','liveUnknown'],['Загрузка','load'],['К приёмнику','home0']];
    routes.splice(routes.length-1,0,['Возможности AirPlay','capabilities'],['Команда отклонена','musicDeclined'],['Источник не ответил','streamTimeout']);
    const cols=portrait?2:3,gap=AIRPLAY_KIT.layout.gutter[D],ww=(W-2*M-(cols-1)*gap)/cols,dy=(portrait?96:80)+rowGap;
    return [...title('Сценарии AirPlay'),...routes.map(([s,t],i)=>frame(link(t,s),M+(i%cols)*(ww+gap),(portrait?392:256)+Math.floor(i/cols)*dy,ww,portrait?96:80,[tx(s,24,22,ww-48,29,paper,'Medium')],panel,21))];
  }
  const [s,t,b,d,b2,d2]=info[k],y=portrait?570:302;
  const message=[tx(s,0,0,portrait?1056:1430,portrait?80:83,paper,'Medium')];
  if(t)message.push(tx(t,0,0,portrait?1034:1180,38,mute));
  const buttons=[btn(b,d,0,0,true),...(b2?[btn(b2,d2)]:[])];
  return [...brand(),box('Акцент',M,y,80,8,['lost','booterror','videoerror'].includes(k)?warning:mint,4),
    stack('Блок сообщения',M,y+sectionGap,[stack('Сообщение',0,0,message,controlGap),actions(0,0,buttons,portrait)],sectionGap)];
}
const built=[];
for(const k of (ONLY.length?ONLY:keys)){
  if(!catalog[k])throw Error('Unknown key '+k);
  const n=format+' / '+k+' / '+catalog[k];
  if(!force && figma.currentPage.children.some(child=>child.name===n))continue;
  built.push(frame(n,[0,2120,4240][D],keys.indexOf(k)*2090,W,H,body(k)));
}
await $fig.done();
return {format,created:built.map(p=>[p.node.id,p.node.name]),total:keys.length};
}
