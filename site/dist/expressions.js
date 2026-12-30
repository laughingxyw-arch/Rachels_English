'use strict';
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const $=id=>document.getElementById(id);
const SPEEDS=[.65,.8,1];
let speed=1;
try{const s=Number(localStorage.getItem('practice.speed'));if(SPEEDS.includes(s))speed=s;}catch{}
let groups=[],maskMode='ALL',revealed=new Set(),activeKey='',playingCourseId='',playingSentenceId=-1;
const lessonCache=new Map();
const audio=new Audio();
audio.preload='auto';
audio.playbackRate=speed;

const playIcon='<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><path d="m8 5 12 7-12 7Z" fill="currentColor"/></svg>';
const pauseIcon='<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M9 5v14M16 5v14"/></svg>';
const miniPlaySvg='<svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true"><path d="m7 4 13 8-13 8Z" fill="currentColor"/></svg>';

function fmtSpeed(v){return v===.65?'0.65×':v===.8?'0.8×':'1.0×';}
function updateDock(){
 const wrap=$('expr-player-wrap');
 if(!playingCourseId){wrap.hidden=true;return;}
 wrap.hidden=false;
 const grp=groups.find(g=>g.course.id===playingCourseId);
 $('expr-dock-title').textContent=grp?`${grp.course.title} · 第 ${playingSentenceId+1} 句`:'原声播放';
 $('expr-dock-title').href=`lesson.html?id=${encodeURIComponent(playingCourseId)}`;
 $('expr-open-link').href=`lesson.html?id=${encodeURIComponent(playingCourseId)}`;
 $('expr-speed-btn').textContent=fmtSpeed(speed);
 const isPlaying=!audio.paused&&!audio.ended;
 $('expr-play-btn').innerHTML=isPlaying?pauseIcon:playIcon;
 $('expr-play-btn').setAttribute('aria-label',isPlaying?'暂停':'播放');
}

function loadLesson(courseId){
 if(lessonCache.has(courseId))return Promise.resolve(lessonCache.get(courseId));
 return new Promise((resolve,reject)=>{
  const prev=window.LESSON;
  const s=document.createElement('script');
  s.src=`lessons/${encodeURIComponent(courseId)}.js`;
  s.onload=()=>{const data=window.LESSON;window.LESSON=prev;if(data){lessonCache.set(courseId,data);resolve(data);}else reject(new Error('无法读取课程'));};
  s.onerror=()=>{window.LESSON=prev;reject(new Error('加载课程失败'));};
  document.body.append(s);
 });
}

async function playExpression(courseId,sentenceId,key){
 activeKey=key;
 playingCourseId=courseId;
 playingSentenceId=sentenceId;
 renderList();
 updateDock();
 try{
  const lesson=await loadLesson(courseId);
  const sent=lesson.groups[sentenceId];
  if(!sent)return;
  audio.pause();
  audio.src=sent.audioFile;
  audio.playbackRate=speed;
  await audio.play();
  updateDock();
 }catch{
  updateDock();
 }
}

function renderList(){
 const container=$('expr-content');
 const total=groups.reduce((sum,g)=>sum+g.items.length,0);
 $('expr-subtitle').textContent=total>0
  ?`${total} 个核心表达 · 来自 ${groups.length} 门课程 · 点词组直听原声`
  :'新导入课程的核心表达会自动汇总在这里';
 $('mask-bar').hidden=total===0;
 if(!total){
  container.innerHTML='<div class="empty-box">后续导入带核心表达标注的课程后，会自动汇总在这里，点任意词组即可直接播放原句原声。</div>';
  return;
 }
 container.innerHTML=groups.map(g=>{
  const cards=g.items.map((item,idx)=>{
   const key=`${g.course.id}-${item.group}-${idx}`;
   const isPlaying=activeKey===key&&playingCourseId===g.course.id&&playingSentenceId===item.group&&!audio.ended;
   const isRevealed=revealed.has(key)||isPlaying;
   const hideEn=maskMode==='HIDE_EN'&&!isRevealed;
   const hideZh=maskMode==='HIDE_ZH'&&!isRevealed;
   const showOrig=!hideEn&&item.text.toLowerCase()!==item.phrase.toLowerCase();
   return `<button type="button" class="expr-card${isPlaying?' playing':''}" data-course="${esc(g.course.id)}" data-group="${item.group}" data-key="${esc(key)}"><div class="expr-card-body">${hideEn?'<span class="expr-mask-pill">试着脱口而出 · 点此揭晓并听原声</span>':`<div class="expr-card-phrase">${esc(item.phrase)}</div>`}${hideZh?'<div class="expr-mask-zh">点此显示中文并听原声</div>':`<div class="expr-card-zh">${esc(item.zh)}</div>`}${showOrig?`<div class="expr-card-orig">原句：${esc(item.text)}</div>`:''}</div><div class="expr-card-side">${miniPlaySvg}<span class="expr-card-sent">第 ${String(item.group+1).padStart(2,'0')} 句</span></div></button>`;
  }).join('');
  return `<div class="expr-course-head"><div><h2 class="expr-course-title">${esc(g.course.title)}</h2><div class="expr-course-meta">${esc(g.course.label)} · ${g.items.length} 个表达</div></div><a class="expr-open-course" href="lesson.html?id=${encodeURIComponent(g.course.id)}">打开课程 ›</a></div><div class="expr-cards">${cards}</div>`;
 }).join('');
}

$('mask-bar').addEventListener('click',e=>{
 const btn=e.target.closest('[data-mask]');
 if(!btn)return;
 maskMode=btn.dataset.mask;
 revealed=new Set();
 document.querySelectorAll('#mask-bar [data-mask]').forEach(b=>b.setAttribute('aria-pressed',String(b===btn)));
 renderList();
});

$('expr-content').addEventListener('click',e=>{
 const card=e.target.closest('.expr-card');
 if(!card)return;
 const key=card.dataset.key;
 if(maskMode!=='ALL')revealed.add(key);
 playExpression(card.dataset.course,Number(card.dataset.group),key);
});

$('expr-play-btn').onclick=async()=>{
 if(!playingCourseId)return;
 if(audio.paused){
  try{if(audio.ended)audio.currentTime=0;audio.playbackRate=speed;await audio.play();}catch{}
 }else{audio.pause();}
 updateDock();
};

$('expr-speed-btn').onclick=()=>{
 const next=SPEEDS[(SPEEDS.indexOf(speed)+1)%SPEEDS.length];
 speed=next;
 audio.playbackRate=speed;
 try{localStorage.setItem('practice.speed',String(speed));}catch{}
 updateDock();
};

audio.addEventListener('play',updateDock);
audio.addEventListener('pause',updateDock);
audio.addEventListener('ended',()=>{renderList();updateDock();});

async function init(){
 try{
  const res=await fetch('catalog.json',{cache:'no-cache'});
  if(res.ok){
   const catalog=await res.json();
   groups=(catalog.courses||[]).filter(c=>Array.isArray(c.expressions)&&c.expressions.length>0).map(course=>({course,items:course.expressions}));
   renderList();
   return;
  }
 }catch{}
 groups=(window.COURSES||[]).filter(c=>Array.isArray(c.expressions)&&c.expressions.length>0).map(course=>({course,items:course.expressions}));
 renderList();
}
init();
