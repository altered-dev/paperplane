'use strict';

const materials = [
  {id:'satin', name:'Сатин', seconds:16, crop:1.72},
  {id:'mercury', name:'Ртуть', seconds:12, crop:1.44},
  {id:'tide', name:'Прилив', seconds:20, crop:1.68},
  {id:'graphite', name:'Графит', seconds:30, crop:1.1},
  {id:'bismuth', name:'Висмут', seconds:18, crop:1, anchor:.71},
  {id:'tungsten', name:'Вольфрам', seconds:24, crop:1, anchor:.65}
];

function createMaterialRenderer() {
  const root = document.documentElement;
  const canvas = document.getElementById('material');
  const plate = document.getElementById('plate');
  const reflection = document.getElementById('reflection');
  const query = new URLSearchParams(location.search);
  const fixed = query.has('phase') && Number.isFinite(Number(query.get('phase')))
    ? ((Number(query.get('phase')) % 1) + 1) % 1 : null;
  // Local file restrictions prevent texture uploads in some browsers. The plate
  // and its animated local reflection are always available beneath the canvas.
  const gl = location.protocol === 'file:' ? null : canvas.getContext('webgl', {
    alpha:false, antialias:false, depth:false, stencil:false, powerPreference:'low-power'
  });
  let engine = gl;
  let texture = null, locations, selected, serial = 0, pending = 0, lastDraw = 0;
  let elapsed = 0, started = 0, playing = true, loaded = false;
  const vertex = 'attribute vec2 position; varying vec2 coord; void main(){coord=position*.5+.5;gl_Position=vec4(position,0.,1.);}';
  const fragment = `
    precision highp float;
    varying vec2 coord;
    uniform sampler2D plate;
    uniform vec2 crop;
    uniform float kind, angle, ui, anchor;
    const float tau=6.28318530718;
    float luminance(vec3 rgb){return dot(rgb,vec3(.2126,.7152,.0722));}
    void main(){
      vec2 view=coord;
      vec2 uv=view*crop+vec2(anchor,.5)*(1.-crop);
      float t=angle;
      float x=uv.x, y=uv.y;
      vec2 shift=vec2(0.);
      float light=0., cold=0.;
      vec3 film=vec3(0.);
      if(kind<.5){
        // A softbox glides along the rolled nickel, without moving its axis.
        float arc=1.8*x+2.8*y+.48*sin(3.8*x-2.2*y);
        float fold=sin(arc*2.4-t);
        float swell=cos(arc*2.3-t+.55);
        shift=vec2(.006*fold,.014*swell+.004*sin(arc*5.+t));
        light=.115*fold+.035*cos(2.*arc-t);
        cold=.011*swell;
      }else if(kind<1.5){
        // Two lobes breathe towards a fixed neck in opposing local fields.
        vec2 neck=uv-vec2(.493,.46);
        float left=exp(-7.*length(neck-vec2(-.15,.035)));
        float right=exp(-6.*length(neck-vec2(.15,-.035)));
        float beat=cos(t), rim=sin(t+.4);
        shift=vec2(.047*(left-right)*beat,.017*(left+right)*rim);
        light=.14*(left-right)*rim+.06*cos(6.*x-4.*y-t);
        cold=.035*exp(-8.*abs(neck.x))*rim;
      }else if(kind<2.5){
        // Refraction traverses the interior as a long crest. The rim follows
        // only a fraction of the wave, keeping the overall lens recognizable.
        float depth=clamp(1.-length((uv-.5)*vec2(1.85,2.8)),0.,1.);
        float front=6.8*x+3.*y+1.2*cos(3.1*y)-t;
        float wave=sin(front), lag=sin(front-1.45);
        shift=(.32+.68*depth)*vec2(.021*wave,.026*lag);
        light=.085*wave+.04*lag;
        cold=.045*wave*depth;
      }else if(kind<3.5){
        // Broad pressure bands run across many angled graphite ribs together.
        // Spatially varying deformation preserves the fixed frame and fine grain.
        float ridge=4.2*x+3.1*y+.8*sin(3.8*y-1.3*x);
        float pressure=sin(ridge*1.28-t);
        float shoulder=cos(ridge*1.28-t+.3);
        shift=vec2(.017*pressure,.013*shoulder)+.003*vec2(sin(7.*y+t),cos(6.*x-t));
        light=.15*shoulder;
        cold=.022*pressure;
      }else if(kind<4.5){
        // Concentric growth terraces pick up a traveling thin-film reflection.
        vec2 q=uv-vec2(.72,.50);
        vec2 face=vec2(.93*q.x+.37*q.y,-.37*q.x+.93*q.y);
        float terrace=max(abs(face.x)*1.5,abs(face.y));
        float sheen=sin(13.*terrace-t);
        light=.12*sheen;
        film=.048*vec3(cos(9.*terrace-t),sin(9.*terrace-t),-cos(9.*terrace-t));
      }else{
        // The rigid, sintered body stays dark; a long softbox grazes the polished bevel.
        float lamp=.5+.5*cos(t);
        float footprint=x+.42*(1.-y)-mix(.76,1.13,lamp);
        light=.17*exp(-29.*footprint*footprint)-.035;
        cold=.011*sin(t);
      }
      float quiet=1.-ui*.50*(1.-smoothstep(.22,.78,view.x))*smoothstep(.08,.62,1.-view.y);
      vec3 rgb=texture2D(plate,clamp(uv+shift*quiet,.001,.999)).rgb;
      float y0=luminance(rgb);
      float shoulder=smoothstep(.04,.6,y0)*(1.-.38*smoothstep(.76,.99,y0));
      rgb+=quiet*shoulder*(light*vec3(.93,1.,.97)+cold*vec3(-.48,.64,.67)+film);
      gl_FragColor=vec4(clamp(rgb,0.,1.),1.);
    }`;

  function compile(type, source) {
    const shader=gl.createShader(type);
    gl.shaderSource(shader,source); gl.compileShader(shader);
    if (!gl.getShaderParameter(shader,gl.COMPILE_STATUS)) throw Error(gl.getShaderInfoLog(shader));
    return shader;
  }
  if (engine) {
    try {
      const program=gl.createProgram();
      gl.attachShader(program,compile(gl.VERTEX_SHADER,vertex));
      gl.attachShader(program,compile(gl.FRAGMENT_SHADER,fragment));
      gl.bindAttribLocation(program,0,'position'); gl.linkProgram(program);
      if (!gl.getProgramParameter(program,gl.LINK_STATUS)) throw Error(gl.getProgramInfoLog(program));
      gl.useProgram(program);
      const buffer=gl.createBuffer(); gl.bindBuffer(gl.ARRAY_BUFFER,buffer);
      gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),gl.STATIC_DRAW);
      gl.vertexAttribPointer(0,2,gl.FLOAT,false,0,0); gl.enableVertexAttribArray(0);
      locations=Object.fromEntries(['crop','kind','angle','ui','anchor'].map(n=>[n,gl.getUniformLocation(program,n)]));
      texture=gl.createTexture(); gl.bindTexture(gl.TEXTURE_2D,texture);
      for(const parameter of [gl.TEXTURE_WRAP_S,gl.TEXTURE_WRAP_T]) gl.texParameteri(gl.TEXTURE_2D,parameter,gl.CLAMP_TO_EDGE);
      for(const parameter of [gl.TEXTURE_MIN_FILTER,gl.TEXTURE_MAG_FILTER]) gl.texParameteri(gl.TEXTURE_2D,parameter,gl.LINEAR);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL,true);
    } catch(error) { console.warn(error); engine=null; }
  }
  const phase = now => fixed ?? ((elapsed+(started ? now-started : 0))/(selected.seconds*1000))%1;
  function paint(now) {
    if (!engine || !loaded) return;
    const ratio=canvas.width/canvas.height, photo=plate.naturalWidth/plate.naturalHeight;
    gl.viewport(0,0,canvas.width,canvas.height);
    gl.uniform2f(locations.crop,Math.min(1,ratio/photo)/selected.crop,Math.min(1,photo/ratio)/selected.crop);
    gl.uniform1f(locations.kind,materials.indexOf(selected));
    gl.uniform1f(locations.anchor,canvas.width<canvas.height?(selected.anchor??.5):.5);
    gl.uniform1f(locations.angle,phase(now)*2*Math.PI);
    gl.uniform1f(locations.ui,root.classList.contains('bare')?0:1);
    gl.drawArrays(gl.TRIANGLES,0,3);
  }
  function loop(now) {
    pending=0;
    if(!started || !engine || !loaded) return;
    if(now-lastDraw>=1000/30-.5){paint(now);lastDraw=now;}
    pending=requestAnimationFrame(loop);
  }
  function sync() {
    const now=performance.now(), advance=playing && !document.hidden && fixed===null;
    if(started){elapsed+=now-started; started=0;}
    if(pending) cancelAnimationFrame(pending); pending=0;
    if(advance && loaded) started=now;
    root.classList.toggle('still',!playing);
    root.classList.toggle('sleeping',document.hidden);
    if(loaded && !document.hidden) paint(now);
    if(started && engine) pending=requestAnimationFrame(loop);
  }
  async function setMaterial(id) {
    const material=materials.find(item=>item.id===id) || materials[0];
    const ticket=++serial;
    if(pending) cancelAnimationFrame(pending);pending=0;
    loaded=false; started=0; elapsed=0; selected=material;
    const path='art/'+material.id+'.jpg';
    root.dataset.material=material.id; root.dataset.ready='loading';
    root.style.setProperty('--plate','url("'+path+'")');
    root.style.setProperty('--cycle',material.seconds+'s');
    root.style.setProperty('--crop',String(material.crop));
    root.style.setProperty('--portrait-anchor',((material.anchor??.5)*100)+'%');
    root.classList.remove('gl-ready');
    reflection.style.animationDelay=fixed===null?'':(-fixed*material.seconds)+'s';
    reflection.style.animationPlayState=fixed===null?'':'paused';
    plate.src=path;
    try { await plate.decode(); }
    catch(error) { if(ticket===serial) root.dataset.ready='image-error'; return; }
    if(ticket!==serial) return;
    if(engine) try {gl.texImage2D(gl.TEXTURE_2D,0,gl.RGB,gl.RGB,gl.UNSIGNED_BYTE,plate);}
    catch(error){console.warn(error);engine=null;}
    loaded=true; root.classList.toggle('gl-ready',!!engine);
    sync(); root.dataset.ready=engine?'webgl':'plate';
  }
  function resize() {
    if(!canvas.clientWidth || !canvas.clientHeight) return;
    const density=Math.min(devicePixelRatio,1920/Math.max(canvas.clientWidth,canvas.clientHeight));
    canvas.width=Math.max(1,Math.round(canvas.clientWidth*density));
    canvas.height=Math.max(1,Math.round(canvas.clientHeight*density));sync();
  }
  canvas.addEventListener('webglcontextlost',event=>{
    event.preventDefault(); engine=null; root.classList.remove('gl-ready');root.dataset.ready='plate';sync();
  });
  window.addEventListener('resize',resize); document.addEventListener('visibilitychange',sync);resize();
  return {setMaterial, setMotion(value){playing=value;sync();},repaint(){if(loaded)paint(performance.now());}};
}
