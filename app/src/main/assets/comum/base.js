// Parte comum das telas do MP3 Pro Player. Quem toca é o app: a página só desenha e envia os toques.
// App -> página: Som.update(estado)   Página -> app: AndroidSom.cmd(nome, a, b)
const cv=document.getElementById('c'),g=cv.getContext('2d');
const TAU=Math.PI*2;
const send=(n,a=0,b=0)=>{if(window.AndroidSom)window.AndroidSom.cmd(n,a,b)};
const S={state:'stop',pos:0,dur:0,at:0,title:'',artist:'',l:0,r:0,raw:[],vol:.5,bass:0,clar:0,surr:0,idx:0,n:0,preset:'Plano',on:true,loud:false,eq:[0,0,0,0,0,0],shuffle:false,repeat:0,spin:0,turn:0};
let held=null;
window.Som={update(u){
  for(const k of ['title','artist','l','r','shuffle','repeat','dur','idx','n','preset','on','loud'])if(u[k]!==undefined)S[k]=u[k];
  for(const k of ['vol','bass','clar','surr'])if(u[k]!==undefined&&held!==k)S[k]=u[k];
  if(u.bands)S.raw=u.bands;
  if(u.eq&&held!=='eq')S.eq=u.eq;
  if(u.pos!==undefined){S.pos=u.pos;S.at=performance.now()}
  if(u.play!==undefined)S.state=u.play?'play':(S.pos>0?'pause':'stop');
}};
const position=()=>Math.min(S.dur||1e12,S.pos+(S.state==='play'?Math.min(1200,performance.now()-S.at):0));
const clamp=(v,a,b)=>Math.max(a,Math.min(b,v));
const fmt=s=>Math.floor(s/60)+':'+String(Math.floor(s%60)).padStart(2,'0');
const rr=(x,y,w,h,r)=>{g.beginPath();g.roundRect(x,y,w,h,r)};
const disc=(x,y,r,f)=>{g.beginPath();g.arc(x,y,r,0,TAU);g.fillStyle=f;g.fill()};
const line=(a,b,w,c)=>{g.beginPath();g.moveTo(...a);g.lineTo(...b);g.lineWidth=w;g.strokeStyle=c;g.lineCap='round';g.stroke()};
const text=(s,x,y,size,color,al='center',font='monospace',glow=true)=>{g.font='bold '+size+'px '+font;g.textAlign=al;g.textBaseline='middle';g.fillStyle=color;if(glow){g.shadowColor=color;g.shadowBlur=7}g.fillText(s,x,y);g.shadowBlur=0};
const cabe=(s,w,font)=>{g.font=font;if(g.measureText(s).width<=w)return s;while(s.length>1&&g.measureText(s+'…').width>w)s=s.slice(0,-1);return s+'…'};
function marquee(s,x,y,w,size,color){
  g.save();rr(x,y-size,w,size*2,2);g.clip();g.font='bold '+size+'px sans-serif';const m=g.measureText(s).width;
  if(m<w-10)text(s,x+w/2,y,size,color,'center','sans-serif');
  else{const off=(performance.now()/1000*50)%(m+90);text(s,x+6-off,y,size,color,'left','sans-serif');text(s,x+6-off+m+90,y,size,color,'left','sans-serif')}
  g.restore();
}
// ---------- toques ----------
const Z=[];const btn=(x,y,w,h,fn,lit)=>{const z={x,y,w,h,fn,lit};Z.push(z);return z};
const drag=(x,y,w,h,key,fn)=>Z.push({x,y,w,h,key,drag:fn});
const toggle=()=>send(S.state==='play'?'pause':'play');
let scale=1,seen='',active=null,pressed=null,pressT=0;
const isDown=z=>pressed===z&&performance.now()-pressT<160;
function fit(){
  seen=innerWidth+'x'+innerHeight;scale=Math.min(innerWidth/1000,innerHeight/1440);
  const d=window.devicePixelRatio||1,cw=1000*scale,ch=1440*scale;
  cv.style.width=cw+'px';cv.style.height=ch+'px';cv.width=Math.round(cw*d);cv.height=Math.round(ch*d);
}
addEventListener('resize',fit);
const pt=e=>{const r=cv.getBoundingClientRect();return[(e.clientX-r.left)/scale,(e.clientY-r.top)/scale]};
let tocarNaTela=null;   // cada página define a área que toca/pausa
cv.onpointerdown=e=>{const[x,y]=pt(e);
  let z=null,best=22;for(const q of Z){const d=Math.hypot(Math.max(q.x-x,0,x-q.x-q.w),Math.max(q.y-y,0,y-q.y-q.h));if(d<best){best=d;z=q}}
  if(!z){if(tocarNaTela&&tocarNaTela(x,y))toggle();return}
  cv.setPointerCapture(e.pointerId);if(z.drag){active=z;held=z.key;z.drag(x,y,true)}else{pressed=z;pressT=performance.now();z.fn()}};
cv.onpointermove=e=>{if(!active)return;const[x,y]=pt(e);active.drag(x,y,false)};
cv.onpointerup=cv.onpointercancel=()=>{active=null;setTimeout(()=>{if(!active)held=null},300)};

// botão giratório: arrastar para cima aumenta
function botao(x,y,r,key){let y0=0,v0=0;drag(x-r,y-r,r*2,r*2,key,(px,py,first)=>{if(first){y0=py;v0=S[key]}S[key]=clamp(v0+(y0-py)/220,0,1);send(key,S[key])})}
function marca(x,y,r,v,cor,w){const a=-2.4+4.8*v;line([x+Math.sin(a)*r*.35,y-Math.cos(a)*r*.35],[x+Math.sin(a)*r*.78,y-Math.cos(a)*r*.78],w,cor)}
// ---------- painel inferior (título, progresso, aleatório, repetir, ±10 s e volume) ----------
const zShuffle=btn(60,1340,88,54,()=>send('shuffle'),()=>S.shuffle);
const zRepeat=btn(162,1340,88,54,()=>send('repeat'),()=>S.repeat>0);
btn(264,1340,88,54,()=>send('jump',-10000));btn(366,1340,88,54,()=>send('jump',10000));
drag(540,1340,330,54,'vol',px=>{S.vol=clamp((px-550)/310,0,1);send('vol',S.vol)});
drag(196,1276,608,50,'seek',px=>{const f=clamp((px-204)/592,0,.999);if(S.dur){S.pos=f*S.dur;S.at=performance.now();send('seek',S.pos)}});
function painel(t,dur,p){
  marquee(S.title?(S.artist?S.title+' · '+S.artist:S.title):'Nada tocando',74,1062,852,32,'#ffb347');
  text(fmt(t/1000),126,1302,30,'#f3e3c8');text('-'+fmt(Math.max(0,dur-t)/1000),874,1302,30,'#f3e3c8');
  g.fillStyle='#ff962a';g.fillRect(204,1298,592*p,6);disc(204+592*p,1301,13,'#ffd9a0');
  g.fillStyle='#ff962a';g.fillRect(548,1364,314*S.vol,6);disc(550+310*S.vol,1367,14,'#e4e6ea');
  for(const z of[zShuffle,zRepeat])if(z.lit())disc(z.x+z.w/2,1327,5,'#5dff8a');
  if(S.repeat===1)text('1',228,1327,16,'#5dff8a');
}
// ---------- análise do som ----------
const bands=new Float32Array(31),peaks=new Float32Array(31),holds=new Float32Array(31);let vuL=0,vuR=0;
function analyse(dt){
  const on=S.state==='play';
  const vu=v=>on?clamp((20*Math.log10(v+1e-6)+30)/30,0,1):0;
  for(let b=0;b<31;b++){const t=on?clamp(S.raw[b]||0,0,1):0;bands[b]+=(t-bands[b])*(t>bands[b]?.6:.15);
    if(bands[b]>=peaks[b]){peaks[b]=bands[b];holds[b]=.45}else if((holds[b]-=dt)<0)peaks[b]=Math.max(0,peaks[b]-dt*.7)}
  vuL+=(vu(S.l)-vuL)*Math.min(1,dt*11);vuR+=(vu(S.r)-vuR)*Math.min(1,dt*11);
}
// ---------- laço de desenho ----------
function iniciar(arquivos,desenhar){
  const imgs={};let falta=Object.keys(arquivos).length,last=0;
  function frame(now){
    const dt=Math.min(.05,(now-last)/1000);last=now;
    S.spin+=((S.state==='play'?1:0)-S.spin)*Math.min(1,dt*3);S.turn=(S.turn+dt*S.spin)%3600;
    const t=position(),dur=S.dur,p=dur?clamp(t/dur,0,1):0;
    if(seen!==innerWidth+'x'+innerHeight)fit();
    analyse(dt);const k=cv.width/1000;g.setTransform(k,0,0,k,0,0);g.drawImage(imgs.fundo,0,0);
    desenhar(imgs,t,dur,p);painel(t,dur,p);
    if(pressed&&isDown(pressed)){g.fillStyle='rgba(0,0,0,.3)';rr(pressed.x,pressed.y,pressed.w,pressed.h,9);g.fill()}
    requestAnimationFrame(frame);
  }
  for(const[n,src]of Object.entries(arquivos)){const i=new Image();i.onload=()=>{if(--falta===0){fit();last=performance.now();requestAnimationFrame(frame)}};i.src=src;imgs[n]=i}
}
// ícones das três teclas de transporte
function icones(zs){
  g.fillStyle='#202125';
  const tri=(x,y,d)=>{g.beginPath();g.moveTo(x-10*d,y-15);g.lineTo(x-10*d,y+15);g.lineTo(x+12*d,y);g.fill()};
  zs.forEach((z,i)=>{const x=z.x+z.w/2,y=z.y+z.h/2+(isDown(z)?4:0);
    if(i===0){tri(x+3,y,-1);g.fillRect(x-16,y-14,6,28)}
    else if(i===2){tri(x-3,y,1);g.fillRect(x+10,y-14,6,28)}
    else if(S.state==='play'){g.fillRect(x-13,y-15,9,30);g.fillRect(x+4,y-15,9,30)}
    else tri(x,y,1)});
}
window.__s=S;
