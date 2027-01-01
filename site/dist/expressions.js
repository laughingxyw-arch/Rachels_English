'use strict';
const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const $=id=>document.getElementById(id);
const SPEEDS=[.65,.8,1];
let speed=1;
try{const s=Number(localStorage.getItem('practice.speed'));if(SPEEDS.includes(s))speed=s;}catch{}
let allCourses=[],groups=[],flatShuffled=[],shuffled=false,quizMode=new URLSearchParams(location.search).get('quiz')==='1';
let maskMode='ALL',revealed=new Set(),activeKey='',playingCourseId='',playingSentenceId=-1;
let quizHandle=null;
const lessonCache=new Map();
const audio=new Audio();
audio.preload='auto';
audio.playbackRate=speed;

const playIcon='<svg viewBox="0 0 24 24" width="20" height="20" aria-hidden="true"><path d="m8 5 12 7-12 7Z" fill="currentColor"/></svg>';
const pauseIcon='<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true"><path d="M9 5v14M16 5v14"/></svg>';
const miniPlaySvg='<svg viewBox="0 0 24 24" width="14" height="14" aria-hidden="true"><path d="m7 4 13 8-13 8Z" fill="currentColor"/></svg>';

function fmtSpeed(v){return v===.65?'0.65×':v===.8?'0.8×':'1.0×';}
function shortCourseTitle(title){
 const head=String(title||'').split('·')[0].trim();
 return head.length>=2&&head.length<=12?head:String(title||'').slice(0,10);
}
function shuffleItems(list){
 const copy=list.slice();
 for(let i=copy.length-1;i>0;i--){
  const j=Math.floor(Math.random()*(i+1));
  [copy[i],copy[j]]=[copy[j],copy[i]];
 }
 return copy;
}
function rebuildShuffled(){
 const flat=[];
 for(const g of groups){
  g.items.forEach((item,idx)=>flat.push({course:g.course,item,idx,key:`${g.course.id}-${item.group}-${idx}`}));
 }
 flatShuffled=shuffleItems(flat);
}

function updateDock(){
 const wrap=$('expr-player-wrap');
 if(!playingCourseId||quizMode){wrap.hidden=true;return;}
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

function cardHtml(course,item,idx,key,showCourseLabel){
 const isPlaying=activeKey===key&&playingCourseId===course.id&&playingSentenceId===item.group&&!audio.ended;
 const isRevealed=revealed.has(key)||isPlaying;
 const hideEn=maskMode==='HIDE_EN'&&!isRevealed;
 const hideZh=maskMode==='HIDE_ZH'&&!isRevealed;
 const showOrig=!hideEn&&item.text.toLowerCase()!==item.phrase.toLowerCase();
 const subLabel=showCourseLabel?`${esc(shortCourseTitle(course.title))} · 第 ${String(item.group+1).padStart(2,'0')} 句`:`第 ${String(item.group+1).padStart(2,'0')} 句`;
 const fam=window.ExpressionQuiz?.getFamiliarity(`${course.id}:${item.group}:${idx}`);
 const famHtml=fam&&fam.label?`<span class="expr-fam ${fam.tier}">${esc(fam.label)}</span>`:'';
 return `<button type="button" class="expr-card${isPlaying?' playing':''}" data-course="${esc(course.id)}" data-group="${item.group}" data-key="${esc(key)}"><div class="expr-card-body">${hideEn?'<span class="expr-mask-pill">试着脱口而出 · 点此揭晓并听原声</span>':`<div class="expr-card-phrase">${esc(item.phrase)}</div>`}${hideZh?'<div class="expr-mask-zh">点此显示中文并听原声</div>':`<div class="expr-card-zh">${esc(item.zh)}</div>`}${showOrig?`<div class="expr-card-orig">原句：${esc(item.text)}</div>`:''}</div><div class="expr-card-side">${famHtml}${miniPlaySvg}<span class="expr-card-sent">${subLabel}</span></div></button>`;
}

function syncModeView(){
 const total=groups.reduce((sum,g)=>sum+g.items.length,0);
 const stage=$('expr-quiz-stage');
 const listEl=$('expr-content');
 const banner=$('expr-quiz-banner');
 const maskBar=$('mask-bar');
 const toggleBtn=$('expr-shuffle-toggle');
 const reshuffleBtn=$('expr-reshuffle');
 const h1=document.querySelector('.expr-header-row h1');

 if(quizMode){
  audio.pause();
  if(h1)h1.textContent='随手抽查';
  $('expr-subtitle').textContent=total>=4?'只抽学过的表达 · 刷一个算一个，零压力巩固':'正在加载核心表达…';
  banner.hidden=false;
  banner.innerHTML='<span class="expr-quiz-banner-copy"><strong>返回表达本列表</strong><span>浏览全部核心表达与遮罩自测</span></span><span class="expr-quiz-banner-go">列表 ›</span>';
  maskBar.hidden=true;
  toggleBtn.hidden=true;
  reshuffleBtn.hidden=true;
  listEl.hidden=true;
  stage.hidden=false;
  if(window.ExpressionQuiz){
   if(!quizHandle)quizHandle=window.ExpressionQuiz.mountQuiz(stage,{courses:allCourses});
   else quizHandle.setCourses(allCourses);
  }
  updateDock();
  return;
 }

 if(quizHandle)quizHandle.pauseAudio();
 if(h1)h1.textContent='表达本';
 stage.hidden=true;
 listEl.hidden=false;
 banner.hidden=total<4;
 banner.innerHTML='<span class="expr-quiz-banner-copy"><strong>随手抽查</strong><span>只抽学过的表达 · 刷一个算一个，零压力巩固</span></span><span class="expr-quiz-banner-go">开始 ›</span>';
 toggleBtn.hidden=total<=1;
 toggleBtn.textContent=shuffled?'按课程':'随机';
 toggleBtn.classList.toggle('active',shuffled);
 reshuffleBtn.hidden=!shuffled||total<=1;
 renderList();
 updateDock();
}

function renderList(){
 const container=$('expr-content');
 const total=groups.reduce((sum,g)=>sum+g.items.length,0);
 $('expr-subtitle').textContent=total>0
  ?`${total} 个核心表达 · 来自 ${groups.length} 门课程 · 点词组直听原声`
  :'新导入课程的核心表达会自动汇总在这里';
 $('mask-bar').hidden=total===0||quizMode;
 if(!total){
  container.innerHTML='<div class="empty-box">后续导入带核心表达标注的课程后，会自动汇总在这里，点任意词组即可直接播放原句原声。</div>';
  return;
 }
 if(shuffled){
  if(!flatShuffled.length)rebuildShuffled();
  container.innerHTML=`<div class="expr-cards">${flatShuffled.map(entry=>cardHtml(entry.course,entry.item,entry.idx,entry.key,true)).join('')}</div>`;
  return;
 }
 container.innerHTML=groups.map(g=>{
  const cards=g.items.map((item,idx)=>cardHtml(g.course,item,idx,`${g.course.id}-${item.group}-${idx}`,false)).join('');
  return `<div class="expr-course-head"><div><h2 class="expr-course-title">${esc(g.course.title)}</h2><div class="expr-course-meta">${esc(g.course.label)} · ${g.items.length} 个表达</div></div><a class="expr-open-course" href="lesson.html?id=${encodeURIComponent(g.course.id)}">打开课程 ›</a></div><div class="expr-cards">${cards}</div>`;
 }).join('');
}

$('expr-shuffle-toggle').addEventListener('click',()=>{
 shuffled=!shuffled;
 if(shuffled)rebuildShuffled();
 revealed=new Set();
 syncModeView();
 window.scrollTo({top:0,behavior:'auto'});
});

$('expr-reshuffle').addEventListener('click',()=>{
 rebuildShuffled();
 revealed=new Set();
 renderList();
 window.scrollTo({top:0,behavior:'auto'});
});

$('expr-quiz-banner').addEventListener('click',()=>{
 const isSplit=document.body.classList.contains('has-split')&&matchMedia('(min-width: 840px) and (min-height: 500px) and (min-aspect-ratio: 1001/1000)').matches;
 if(!quizMode&&!isSplit){
  location.href='app.html#quiz';
  return;
 }
 quizMode=!quizMode;
 const nextUrl=quizMode?'expressions.html?quiz=1':'expressions.html';
 if(history.replaceState)history.replaceState(null,'',nextUrl);
 window.dispatchEvent(new CustomEvent('practice:expr-mode-changed'));
 syncModeView();
});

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
   allCourses=catalog.courses||[];
   groups=allCourses.filter(c=>Array.isArray(c.expressions)&&c.expressions.length>0).map(course=>({course,items:course.expressions}));
   syncModeView();
   return;
  }
 }catch{}
 allCourses=window.COURSES||[];
 groups=allCourses.filter(c=>Array.isArray(c.expressions)&&c.expressions.length>0).map(course=>({course,items:course.expressions}));
 syncModeView();
}
init();
