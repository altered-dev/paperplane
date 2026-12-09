function drawPaperplaneDots(canvas, time, reducedMotion) {
  const ctx=canvas.getContext('2d'),w=innerWidth,h=innerHeight,scale=Math.min(devicePixelRatio||1,1.5);
  if(canvas.width!==Math.round(w*scale)||canvas.height!==Math.round(h*scale)){
    canvas.width=Math.round(w*scale);canvas.height=Math.round(h*scale);
  }
  ctx.setTransform(scale,0,0,scale,0,0);ctx.fillStyle='#151717';ctx.fillRect(0,0,w,h);
  const t=reducedMotion?0:time/5500;
  for(let j=0;j<h;j+=14)for(let i=0;i<w;i+=14){
    const x=i/w,y=j/h,noise=Math.sin(i*.1595+j*.3565)*43758.5453,r=noise-Math.floor(noise);
    const fade=.17+.83*Math.min(1,((x-.5)/.59)**2+((y-.48)/.57)**2);
    const wave=.5+.23*Math.sin(x*9+y*4+1.15*Math.sin(t*.83))+.18*Math.cos(y*13-x*6+t*.69)+.09*Math.sin(x*19+y*6-t*1.16+r*.38);
    const a=Math.max(wave,0)**1.65*fade*(.65+.35*r),side=1.45+a*1.8;
    ctx.fillStyle='rgba(184,192,186,'+(a*.53)+')';ctx.fillRect(i-side/2,j-side/2,side,side);
  }
}
