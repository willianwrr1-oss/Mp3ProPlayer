// Três estilos de espectro para o painel inferior (usam bands e peaks de base.js).
function visorVerde(){
  const X=74,W=852,bw=W/31,base=1242,rows=14,h=92/rows;
  for(let i=0;i<31;i++){
    for(let j=0;j<rows;j++){const on=j<bands[i]*rows;g.fillStyle=on?(j/rows<.78?'#6effe8':'#ff963c'):'#0c2626';
      if(on){g.shadowColor=g.fillStyle;g.shadowBlur=6}g.fillRect(X+i*bw+3,base-(j+1)*h+2,bw-6,h-2.5);g.shadowBlur=0}
    g.fillStyle='#c8fff8';g.fillRect(X+i*bw+3,base-peaks[i]*92-2,bw-6,2.5);
  }
  [['20',0],['200',.33],['1k',.56],['5k',.79],['20k',1]].forEach(([s,f])=>text(s,X+8+(W-20)*f,1255,13,'#46beb4','center','sans-serif',false));
}
function medidores(){
  const nomes=['31','63','125','250','500','1k','2k','4k','8k','16k'];
  nomes.forEach((n,k)=>{
    const w=164,h=66,x=68+(k%5)*175,y=1128+Math.floor(k/5)*69,cx=x+w/2,cy=y+h+10,v=bands[k*3+1];
    const gr=g.createRadialGradient(cx,y+h*.6,10,cx,y+h*.6,110);gr.addColorStop(0,'#ffe2a0');gr.addColorStop(1,'#b88c50');
    g.fillStyle=gr;rr(x,y,w,h,5);g.fill();
    g.save();rr(x,y,w,h,5);g.clip();
    for(let i=0;i<=12;i++){const a=(-48+96*i/12)*Math.PI/180;line([cx+Math.sin(a)*56,cy-Math.cos(a)*56],[cx+Math.sin(a)*65,cy-Math.cos(a)*65],2,i>=9?'#be2819':'#322214')}
    const a=(-48+96*v)*Math.PI/180;line([cx,cy],[cx+Math.sin(a)*66,cy-Math.cos(a)*66],2.6,'#1c120c');
    disc(cx,cy,8,'#1e1c1c');text(n+(n.endsWith('k')?'Hz':' Hz'),cx,y+h-14,13,'#3c2818','center','sans-serif',false);
    if(v>.8)disc(x+w-12,y+11,5,'#ff3c28');g.restore();
  });
}
const rastro=[];
function osciloscopio(){
  const X=72,Y=1134,W=856,H=122;
  g.lineWidth=1;g.strokeStyle='rgba(70,200,110,.22)';g.beginPath();
  for(let i=0;i<=18;i++){g.moveTo(X+i*W/18,Y);g.lineTo(X+i*W/18,Y+H)}
  for(let j=0;j<=4;j++){g.moveTo(X,Y+j*H/4);g.lineTo(X+W,Y+j*H/4)}g.stroke();
  rastro.push(Array.from(bands));if(rastro.length>14)rastro.shift();
  g.save();rr(60,1124,880,142,9);g.clip();g.lineJoin='round';
  rastro.forEach((tr,n)=>{const ult=n===rastro.length-1,p=tr.map((v,i)=>[X+i*W/30,Y+H-4-v*(H-10)]);
    g.beginPath();g.moveTo(...p[0]);for(let i=1;i<30;i++)g.quadraticCurveTo(...p[i],(p[i][0]+p[i+1][0])/2,(p[i][1]+p[i+1][1])/2);g.lineTo(...p[30]);
    g.strokeStyle=ult?'#d8ffe0':'rgba(80,255,130,'+(.04+.3*n/14)+')';g.lineWidth=ult?3.5:2.5;
    if(ult){g.shadowColor='#3dff7a';g.shadowBlur=16}g.stroke();g.shadowBlur=0});
  g.restore();
}
