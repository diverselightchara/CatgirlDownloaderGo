// SPDX-License-Identifier: GPL-3.0-or-later
import {Hct,SchemeExpressive,MaterialDynamicColors,hexFromArgb,argbFromHex,sourceColorFromImageBytes} from '@material/material-color-utilities';
const $=id=>document.getElementById(id);
let preview=new URLSearchParams(location.search).has('preview');
const reduced=matchMedia('(prefers-reduced-motion: reduce)');
let prefs={source:'catgirl',nsfw_mode:'Block NSFW',auto_reload_enabled:false,auto_reload_interval:5,danbooru_tags:''};
let queuedReload=false;
let busy=false,picture=null,timer=null,toastTimer=null,sequence=0,seed=argbFromHex('#b56532');
let local={dynamic:true,motion:false};try{local={...local,...JSON.parse(localStorage.getItem('appearance')||'{}')}}catch{}
const noMotion=()=>reduced.matches||local.motion;
const api=()=>window.go?.main?.App;
function toast(text){$('toast').textContent=String(text);$('toast').hidden=false;clearTimeout(toastTimer);toastTimer=setTimeout(()=>$('toast').hidden=true,5000)}
function spring(from,to,render,kind='spatial') {
 let x=from,v=0,last=0,raf=0,active=true;
 const k=kind==='spatial'?380:500, damping=kind==='spatial'?2*.72*Math.sqrt(k):2*Math.sqrt(k);
 function step(now){if(!active)return;if(noMotion()){render(to);return}let dt=Math.min((now-(last||now))/1000,.032);last=now;
 for(let n=0;n<4;n++){v+=(-k*(x-to)-damping*v)*dt/4;x+=v*dt/4}render(x);
 if(Math.abs(x-to)<.001&&Math.abs(v)<.01){render(to);active=false}else{raf=requestAnimationFrame(step)}}
 if(noMotion()){render(to)}else{raf=requestAnimationFrame(step)}return ()=>{active=false;cancelAnimationFrame(raf)}
}
function theme(color=seed){seed=color;const scheme=new SchemeExpressive(Hct.fromInt(color),matchMedia('(prefers-color-scheme: dark)').matches,0);const colors=new MaterialDynamicColors();for(const role of ['primary','onPrimary','primaryContainer','onPrimaryContainer','secondaryContainer','onSecondaryContainer','tertiaryContainer','onTertiaryContainer','surface','surfaceContainer','surfaceContainerHigh','onSurface','onSurfaceVariant','outline','error']){document.documentElement.style.setProperty('--'+role.replace(/[A-Z]/g,m=>'-'+m.toLowerCase()),hexFromArgb(colors[role]().getArgb(scheme)))}}
function palette(img){if(!local.dynamic)return;try{const c=document.createElement('canvas');c.width=64;c.height=64;const ctx=c.getContext('2d',{willReadFrequently:true});ctx.drawImage(img,0,0,64,64);theme(sourceColorFromImageBytes(ctx.getImageData(0,0,64,64).data))}catch{}}
function shapePath(morph){let d='';for(let i=0;i<=100;i++){const a=i/100*Math.PI*2;const r=43+8*Math.cos(a*6)*(1-morph)+5*Math.cos(a*4)*morph;d+=(i?'L':'M')+(60+Math.cos(a)*r).toFixed(2)+','+(60+Math.sin(a)*r).toFixed(2)}return d+'Z'}
let cancelShape=null,shapeMode=0;
function morphShape(){if(cancelShape)cancelShape();const next=shapeMode?0:1;cancelShape=spring(shapeMode,next,x=>$('shape-path').setAttribute('d',shapePath(x)));shapeMode=next}
$('shape-path').setAttribute('d',shapePath(0));$('viewer').addEventListener('pointerenter',morphShape);
for(const b of document.querySelectorAll('button')){let stop;const transform=x=>{b.style.transform='scale('+x+')';if(b.id==='refresh')b.style.borderRadius=(18+14*x)+'px'};b.addEventListener('pointerdown',()=>{stop?.();stop=spring(1,.94,transform)});for(const event of ['pointerup','pointercancel','pointerleave','blur'])b.addEventListener(event,()=>{stop?.();stop=spring(.94,1,transform)})}
let waveFrame=0;
function animateWave(){cancelAnimationFrame(waveFrame);function frame(t){if(!busy)return;const phase=noMotion()?0:t/200;let d='';for(let x=0;x<=500;x+=3)d+=(x?'L':'M')+x+','+(12+5*Math.sin(x/12-phase)).toFixed(2);$('wave').setAttribute('d',d);if(!noMotion())waveFrame=requestAnimationFrame(frame)}frame(0)}
function schedule(){clearTimeout(timer);if(prefs.auto_reload_enabled&&!busy)timer=setTimeout(reload,prefs.auto_reload_interval*1000)}
function reflect(){for(const b of document.querySelectorAll('[data-source]')){const active=b.dataset.source===prefs.source;b.classList.toggle('active',active);b.setAttribute('aria-pressed',active)}$('auto').checked=prefs.auto_reload_enabled;$('interval-caption').textContent='Every '+prefs.auto_reload_interval+' seconds';$('source-settings').hidden=prefs.source!=='danbooru';$('safety').textContent=prefs.nsfw_mode==='Block NSFW'?'Safe images':prefs.nsfw_mode;$('mode').value=prefs.nsfw_mode;$('interval').value=prefs.auto_reload_interval;$('tags').value=prefs.danbooru_tags;$('dynamic').checked=local.dynamic;$('motion').checked=local.motion;document.body.classList.toggle('reduced-motion',noMotion());}
async function persist(patch){const candidate={...prefs,...patch};try{prefs=preview?candidate:await api().SetPreferences(candidate);reflect();schedule();return true}catch(e){toast(e);reflect();return false}}
function loading(on){busy=on;$('refresh').disabled=on;$('save').disabled=on||!picture;$('progress').hidden=!on;$('viewer').setAttribute('aria-busy',on);$('refresh-label').textContent=on?'Finding…':'Find another';if(on)animateWave();else cancelAnimationFrame(waveFrame)}
function display(p){picture=p;sequence++;const img=$('art');img.onload=()=>{palette(img);spring(.94,1,x=>img.style.transform='scale('+x+')')};img.src=p.data;img.hidden=false;$('empty').hidden=true;$('info').hidden=false;$('image-label').hidden=false;$('image-label').textContent='ART FIND / '+String(sequence).padStart(3,'0');$('source-label').textContent=({'catgirl':'nekos.moe','waifu':'waifu.im','danbooru':'danbooru.donmai.us'})[p.source];$('artist').textContent=p.artist||'Unknown artist';$('dimensions').textContent=p.width+' × '+p.height;$('save').disabled=false;}
async function reload(){if(busy){queuedReload=true;return;}clearTimeout(timer);loading(true);try{if(preview){await new Promise(r=>setTimeout(r,850));display({data:'fixture.svg',artist:'Catgirl Go · original demo illustration',source:prefs.source,link:'',width:800,height:600,filename:'safe-demo.svg'})}else{display(await api().Reload())}}catch(e){toast(e)}finally{loading(false);if(queuedReload){queuedReload=false;reload()}else schedule()}}
async function save(){if(busy||!picture)return;try{if(preview){toast('Preview only. The desktop app opens a native save dialog.');return}const path=await api().Save();if(path)toast('Saved to '+path)}catch(e){toast(e)}}
function openDialog(id){$(id).showModal();spring(22,0,x=>$(id).style.transform='translateY('+x+'px)')}
$('settings').onclick=()=>{reflect();openDialog('settings-dialog')};$('refresh').onclick=reload;$('save').onclick=save;
for(const b of document.querySelectorAll('[data-source]'))b.onclick=async()=>{if(await persist({source:b.dataset.source}))reload()};
$('auto').onchange=()=>persist({auto_reload_enabled:$('auto').checked});
$('source-settings').onclick=()=>openDialog('tags-dialog');
$('apply-settings').onclick=async()=>{const raw=$('interval').valueAsNumber;if(!Number.isInteger(raw)||raw<1||raw>3600){toast('Pick an interval from 1 to 3600 seconds.');return}const old=prefs.nsfw_mode;if(await persist({nsfw_mode:$('mode').value,auto_reload_interval:raw})){local.dynamic=$('dynamic').checked;local.motion=$('motion').checked;try{localStorage.setItem('appearance',JSON.stringify(local))}catch{}reflect();if(local.dynamic&&picture)palette($('art'));else theme(argbFromHex('#b56532'));$('settings-dialog').close();if(old!==prefs.nsfw_mode)reload()}};
$('apply-tags').onclick=async()=>{const raw=$('tags').value;if(await persist({danbooru_tags:raw})){if(raw.toLowerCase().split(/\s+/).some(x=>['loli','shota'].includes(x.replace(/^[-~]/,''))))toast('Moderated search tags were removed.');$('tags-dialog').close();reload()}};
$('info').onclick=()=>{if(!picture)return;$('art-artist').textContent=picture.artist||'Unknown';$('art-link').textContent=picture.link||'No original source provided';$('open-link').disabled=!picture.link;openDialog('art-dialog')};$('open-link').onclick=()=>api()?.OpenArtist();$('about').onclick=()=>openDialog('about-dialog');$('quit').onclick=()=>api()?.Quit();
window.addEventListener('keydown',e=>{if(e.ctrlKey||e.metaKey){const k=e.key.toLowerCase();if(['r','s','q'].includes(k)){e.preventDefault();if(k==='q'){api()?.Quit();return}if(document.querySelector('dialog[open]'))return;k==='r'?reload():save()}}});
reduced.addEventListener('change',()=>{reflect();if(busy)animateWave()});matchMedia('(prefers-color-scheme: dark)').addEventListener('change',()=>theme());
async function boot(){theme();try{if(!preview && api()?.DemoMode){preview=await api().DemoMode()}if(!preview){if(!api())throw 'Open this app using the desktop executable. Browser previews need ?preview=1.';prefs=await api().GetPreferences()}reflect();if(preview&&new URLSearchParams(location.search).get('preview')!=='empty'){display({data:'fixture.svg',artist:'Catgirl Go · original demo illustration',source:'catgirl',link:'',width:800,height:600,filename:'safe-demo.svg'})}else if(!preview)reload()}catch(e){reflect();toast(e)}}
boot();
