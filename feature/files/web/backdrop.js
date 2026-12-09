'use strict';
// Match the receiver's BackdropGrid spacing, wave phases and centre falloff.
(() => {
  const canvas = document.getElementById('backdrop');
  const ctx = canvas.getContext('2d');
  if (!ctx) return;
  const motion = matchMedia('(prefers-reduced-motion: reduce)');
  let dots = [], phase = 0, timer;
  function draw() {
    ctx.clearRect(0,0,canvas.clientWidth,canvas.clientHeight);
    ctx.fillStyle = '#b8c0ba';
    const a = 1.15 * Math.sin(phase * .83), b = phase * .69, c = -phase * 1.16;
    for (const dot of dots) {
      const wave = .5 + .23*Math.sin(dot.a + a) + .18*Math.cos(dot.b + b) + .09*Math.sin(dot.c + c);
      const level = Math.floor(31 * Math.pow(Math.max(0,wave),1.65) * dot.weight);
      if (!level) continue;
      const strength = (level + .5)/31, side = 1.45 + 1.8*strength;
      ctx.globalAlpha = .53*strength;
      ctx.fillRect(dot.x-side/2,dot.y-side/2,side,side);
    }
    if (!motion.matches) {
      phase += .04;
      timer = setTimeout(draw,110);
    }
  }
  function refresh() {
    clearTimeout(timer);
    if (document.hidden) return;
    const w=canvas.clientWidth, h=canvas.clientHeight;
    if (!w || !h) return;
    const scale=Math.min(devicePixelRatio || 1,1280/Math.max(w,h));
    canvas.width=Math.max(1,Math.round(w*scale)); canvas.height=Math.max(1,Math.round(h*scale));
    ctx.setTransform(canvas.width/w,0,0,canvas.height/h,0,0);
    dots=[];
    for (let y=0;y<h;y+=14) for (let x=0;x<w;x+=14) {
      const px=x/w, py=y/h, noise=Math.sin(x*.1595+y*.3565)*43758.5453;
      const seed=noise-Math.floor(noise);
      const edge=.17+.83*Math.min(1,((px-.5)/.59)**2+((py-.48)/.57)**2);
      dots.push({x,y,a:px*9+py*4,b:py*13-px*6,c:px*19+py*6+seed*.38,weight:edge*(.65+.35*seed)});
    }
    if (motion.matches) phase=0;
    draw();
  }
  window.addEventListener('resize',refresh);
  document.addEventListener('visibilitychange',refresh);
  motion.addEventListener('change',refresh);
  refresh();
})();
