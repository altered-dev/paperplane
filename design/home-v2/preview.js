'use strict';
(() => {
  const toggle=document.querySelector('#preview-toggle'), panel=document.querySelector('#preview-panel');
  const screen=document.querySelector('#preview-screen'), scene=document.querySelector('#preview-state');
  const senderField=document.querySelector('#preview-sender'),props=document.querySelector('#preview-capabilities');
  const fields=[['title','Название'],['seekable','Перемотка'],['switchable','Переключение'],['pausable','Пауза'],['durationKnown','Длительность'],['positionKnown','Позиция'],['artist','Исполнитель'],['art','Обложка']];
  for(const [key,label] of fields){
    const row=document.createElement('label'),input=document.createElement('input');
    input.type='checkbox';input.name=key;input.checked=key!=='switchable';
    row.append(input,document.createTextNode(label));props.append(row);
  }
  function propertiesVisible(){props.hidden=!['music','video'].includes(screen.value)||scene.value!=='custom';
    for(const key of ['artist','art'])props.elements[key].parentElement.hidden=screen.value!=='music';
  }
  let previousFocus=null;
  const home=[
    ['permission','Нет разрешения'],['network','Нет сети'],['loading','Загрузка AirPlay'],
    ['error','Ошибка запуска'],['ready','Ожидание · Wi-Fi'],['ethernet','Ожидание · Ethernet'],
    ['edit','Редактирование имени'],['pin','Ввод кода'],['connected','Подключено'],
    ['os-overlay','Android · Поверх других приложений'],['os-wifi','Android · Сеть Wi-Fi']
  ];
  const mirror=[['mirror-loading','Загрузка'],['mirror-error','Ошибка трансляции']];
  for(const [format,label] of [['landscape','Широкий кадр'],['portrait','Вертикальный кадр'],['tablet','Кадр 4:3']]){
    mirror.push(['mirror-player/'+format,label],['mirror-controls/'+format,label+' · управление']);
  }
  // Each fixture opens the same player used by ordinary playback and sender updates.
  const musicScenes=[
    {id:'music-loading',name:'Загрузка музыки'}, {id:'custom',name:'Свои свойства трансляции'}, {id:'play',name:'Воспроизведение'}, {id:'clean',name:'Панель скрыта',hidden:true},
    {id:'pause',name:'Пауза',changes:{playing:false}},
    {id:'next',name:'Следующий трек',track:1}, {id:'nextClean',name:'Следующий трек · панель скрыта',track:1,hidden:true},
    {id:'nextPause',name:'Следующий трек · пауза',track:1,changes:{playing:false}},
    {id:'noArt',name:'Без обложки',changes:{art:null}}, {id:'noArtPause',name:'Без обложки · пауза',changes:{art:null,playing:false}},
    {id:'noMeta',name:'Только звук',changes:{art:null,title:'',artist:'',duration:0,positionKnown:false,remote:false,seek:'none'}},
    {id:'source',name:'Управление на отправителе',changes:{remote:false,seek:'none'}},
    {id:'sourceClean',name:'Управление на отправителе · панель скрыта',changes:{remote:false,seek:'none'},hidden:true}
  ];
  const sections={
    home:{name:'Главный экран',items:home}, mirror:{name:'Повтор экрана',items:mirror},
    music:{name:'Музыкальный плеер',items:musicScenes.map(s=>[s.id,s.name])},
    video:{name:'Видеоплеер',items:videoScenes},
    receive:{name:'Приём файлов',items:[['wait','Ожидание'],['pin','Код подключения'],['active','Загрузка'],['queue','Подключение во время передачи'],['done','Завершено']]},
    upload:{name:'Отправка файлов в браузере',items:[['pin','Ввод кода'],['wrong','Неправильный код'],['cancelled','Отмена на устройстве'],['expired','Время истекло'],['empty','Выбор файлов'],['active','Отправка'],['done','Завершено'],['error','Ошибка соединения']]}
  };
  for(const [key,section] of Object.entries(sections))screen.add(new Option(section.name,key));
  function populate(){
    scene.replaceChildren(...sections[screen.value].items.map(([key,label])=>new Option(label,key)));propertiesVisible();
  }
  function currentMusic(){
    if(music.custom||music.fromSender)return 'custom';
    if(!music.title&&!music.artist&&!music.art)return 'noMeta';
    if(!music.remote)return musicHud?'source':'sourceClean';
    if(!music.art)return music.playing?'noArt':'noArtPause';
    if(musicTrack===1)return !music.playing?'nextPause':musicHud?'next':'nextClean';
    return !music.playing?'pause':musicHud?'play':'clean';
  }
  function openPicker(){
    if(!document.activeElement.closest('.preview-nav'))previousFocus=document.activeElement;
    screen.value=isMirroring()?'mirror':(state==='music-player'||state==='music-loading')?'music':state==='video-player'?'video':'home';
    populate();
    let id=state;
    if(isMirroring()&&['mirror-player','mirror-controls'].includes(state))id=state+'/'+mirrorFormat;
    else if(state==='music-player')id=currentMusic();
    else if(state==='video-player')id=view.querySelector('.video-player')?.currentScene()||videoScene;
    else if(state==='ready')id=editing?'edit':link==='ethernet'?'ethernet':'ready';
    scene.value=id;senderField.value=senderName();propertiesVisible();
    if(screen.value==='video'&&videoSession)for(const [key] of fields)props.elements[key].checked=!!videoSession[key];
    if(screen.value==='music'&&music){
      const active={...music,seekable:musicCan('seek'),switchable:musicCan('switchable'),pausable:musicCan('pausable'),durationKnown:music.duration>0};
      for(const [key] of fields)props.elements[key].checked=!!active[key];
    }
    panel.hidden=false;toggle.setAttribute('aria-expanded','true');screen.focus();
  }
  function closePicker(){panel.hidden=true;toggle.setAttribute('aria-expanded','false');}
  function dismissPicker(){
    closePicker();
    const current=view.querySelector('.music-player,.mirror-surface');
    let target=previousFocus;
    if(!target||target===document.body||!target.isConnected||target.disabled||!target.getClientRects().length||
       (state==='music-player'&&!musicHud&&target!==current)){
      target=state==='music-player'?(musicHud?musicPrimary(current):current):
        state==='mirror-controls'?view.querySelector('.mirror-stop'):
        view.querySelector('.video-hud:not([hidden]) .video-actions button:not(:disabled),.video-hud:not([hidden]) .mirror-stop')||current||view.querySelector('input:not([disabled]),button:not([disabled])');
    }
    (target||toggle).focus();
  }
  function showHome(id){
    if(id==='os-overlay'||id==='os-wifi'){
      const overlay=id==='os-overlay';go(overlay?'permission':'network');systemPanel(overlay?'overlay':'wifi');return;
    }
    if(['ready','ethernet','edit'].includes(id)){
      link=id==='ethernet'?'ethernet':'wifi';go('ready');
      if(id==='edit')view.querySelector('#device').click();
    }else go(id);
  }
  function showScene(){
    const id=scene.value;closePicker();localPreview=true;sender=senderField.value.trim();
    if(screen.value==='home')return showHome(id);
    if(['receive','upload'].includes(screen.value)){
      const role=screen.value==='receive'?'rx':'web',device=matchMedia('(pointer:coarse)').matches?'tablet':'tv';
      return location.assign('file-transfer.html?role='+role+'&state='+id+'&device='+device);
    }
    if(screen.value==='video'){
      const values=Object.fromEntries(fields.map(([key])=>[key,props.elements[key].checked]));
      values.title=values.title?'Северный берег':'';delete values.art;delete values.artist;
      return videoFixture(id,id==='custom'?values:{});
    }
    if(screen.value==='mirror'){
      const [target,format]=id.split('/');mirrorFormat=format||'landscape';
      if(target==='mirror-error')return failMirror(-1);
      go(target);return;
    }
    if(id==='custom'){
      const on=k=>props.elements[k].checked,current=state==='music-player'?music:null,track=demoTracks[0];
      initMusic(current?musicTrack:0,{custom:true,fromSender:!!current?.fromSender,playing:current?.playing??true,
        title:on('title')?(current?.title||track.title):'',artist:on('artist')?(current?.artist||track.artist):'',art:on('art')?(current?.art||track.art):null,
        duration:on('durationKnown')?(current?.duration||track.duration):0,position:on('positionKnown')?(current?.positionKnown?musicPosition():96):0,positionKnown:on('positionKnown'),
        remote:true,pausable:on('pausable'),switchable:on('switchable'),seek:on('seekable')?(current&&current.seek!=='none'?current.seek:'relative'):'none'});
      go('music-player');return;
    }
    if(id==='music-loading'){go(id);return}
    const fixture=musicScenes.find(s=>s.id===id);
    initMusic(fixture.track,fixture.changes);musicHud=!fixture.hidden;go('music-player');
  }
  toggle.onpointerdown=()=>{if(panel.hidden&&!document.activeElement.closest('.preview-nav'))previousFocus=document.activeElement};
  toggle.onclick=()=>{if(panel.hidden)openPicker();else dismissPicker()};
  screen.onchange=populate;scene.onchange=propertiesVisible;
  panel.onsubmit=e=>{e.preventDefault();showScene()};
  // Keep native select navigation separate from the player's D-pad shortcuts.
  toggle.closest('nav').addEventListener('keydown',e=>{
    if(panel.hidden&&e.key.startsWith('Arrow'))return;
    e.stopPropagation();
    if(e.key==='Escape')dismissPicker();
  });
  document.addEventListener('keydown',e=>{
    if(e.code!=='KeyT'||e.altKey||e.ctrlKey||e.metaKey||dialog.open||editing||e.target.matches('textarea,input[type="text"]:not([readonly])'))return;
    e.preventDefault();e.stopPropagation();
    if(panel.hidden)openPicker();else dismissPicker();
  },true);
})();
