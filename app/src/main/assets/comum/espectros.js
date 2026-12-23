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
// barras de LED de 31 faixas, em qualquer área
function leds(X,Y,W,H,linhas){
  const bw=W/31,h=H/linhas;
  for(let i=0;i<31;i++){
    for(let j=0;j<linhas;j++){const u=j/linhas;g.globalAlpha=j<bands[i]*linhas?1:.13;g.fillStyle=u<.6?'#2deb69':u<.82?'#ffc82d':'#ff4132';
      g.fillRect(X+i*bw+1,Y+H-(j+1)*h+.6,bw-2,h-1.4)}
    g.globalAlpha=1;g.fillStyle='#f2fff9';g.fillRect(X+i*bw+1,Y+H-peaks[i]*H-2,bw-2,2.5);
  }
}
function curva(){
  const X=72,Y=1132,W=856,H=126;
  g.lineWidth=1;g.strokeStyle='rgba(90,130,200,.2)';g.beginPath();for(let j=0;j<=4;j++){g.moveTo(X,Y+j*H/4);g.lineTo(X+W,Y+j*H/4)}g.stroke();
  const pts=a=>Array.from(a,(v,i)=>[X+i*W/30,Y+H-v*(H-6)]);
  const traco=p=>{g.moveTo(...p[0]);for(let i=1;i<30;i++)g.quadraticCurveTo(...p[i],(p[i][0]+p[i+1][0])/2,(p[i][1]+p[i+1][1])/2);g.lineTo(...p[30])};
  const p=pts(bands),gr=g.createLinearGradient(0,Y,0,Y+H);gr.addColorStop(0,'rgba(90,170,255,.75)');gr.addColorStop(1,'rgba(30,70,150,.15)');
  g.beginPath();traco(p);g.lineTo(X+W,Y+H);g.lineTo(X,Y+H);g.fillStyle=gr;g.fill();
  g.beginPath();traco(p);g.lineWidth=3;g.strokeStyle='#bfe2ff';g.shadowColor='#5aa9ff';g.shadowBlur=10;g.stroke();g.shadowBlur=0;
  g.beginPath();traco(pts(peaks));g.lineWidth=1.5;g.strokeStyle='#ffaa5a';g.stroke();
}
// alto-falante: amplia o cone do próprio fundo conforme o grave
let graveMedia=0;
function forca(){const k=(bands[0]+bands[1]+bands[2]+bands[3])/4;graveMedia+=(k*k-graveMedia)*.5;return S.state==='play'?clamp(graveMedia*1.5,0,1):0}
function cone(img,x,y,r,e){
  const R=r*.66,k=1+e*.09,dy=Math.sin(performance.now()/1000*88+y)*e*2.2;
  g.save();g.beginPath();g.arc(x,y,r*.82,0,TAU);g.clip();g.beginPath();g.arc(x,y+dy,R*k,0,TAU);g.clip();
  g.drawImage(img,x-R,y-R,R*2,R*2,x-R*k,y+dy-R*k,R*2*k,R*2*k);g.restore();
  if(e>.05){g.beginPath();g.arc(x,y+dy,R*k+1,0,TAU);g.lineWidth=2+e*4;g.strokeStyle='rgba(0,0,0,'+Math.min(.6,e*.6)+')';g.stroke();
    g.beginPath();g.arc(x,y+dy,r*(.74+.04*e),-2.7,-.9);g.lineWidth=2.5;g.strokeStyle='rgba(220,228,240,'+e*.45+')';g.stroke()}
}
// carretel de fita com dentes, para os toca-fitas
function carretel(x,y,r,cubo,ang){
  disc(x,y,r,'#5c3620');for(let q=r-3;q>cubo+2;q-=3){g.beginPath();g.arc(x,y,q,0,TAU);g.lineWidth=1;g.strokeStyle='#73482a';g.stroke()}
  g.beginPath();g.arc(x,y,r-2,ang,ang+1.1);g.lineWidth=3;g.strokeStyle='#b0784e';g.stroke();
  disc(x,y,cubo,'#e8eaee');disc(x,y,cubo*.66,'#101012');
  for(let k=0;k<3;k++){const a=ang+k*TAU/3;line([x,y],[x+Math.cos(a)*cubo*.7,y+Math.sin(a)*cubo*.7],cubo*.3,'#f0f1f4')}
  disc(x+Math.cos(ang+1.05)*cubo*.83,y+Math.sin(ang+1.05)*cubo*.83,cubo*.13,'#d2281e');
}
