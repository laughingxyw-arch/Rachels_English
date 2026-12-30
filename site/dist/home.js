'use strict';
const splitQuery=matchMedia('(min-width: 840px) and (min-height: 500px) and (min-aspect-ratio: 1001/1000)');
function maybeEnterSplitWorkbench(){
 if(window.PracticeApp||!splitQuery.matches)return false;
 const courses=window.COURSES||[];
 if(!courses.length)return false;
 let lastId='';
 try{lastId=localStorage.getItem('practice.lastCourse')||'';}catch{}
 const target=courses.find(c=>c.id===lastId)||courses[0];
 location.replace(`lesson.html?id=${encodeURIComponent(target.id)}`);
 return true;
}
if(maybeEnterSplitWorkbench()){/* Handed off directly to wide split-view workbench */}
splitQuery.addEventListener('change',()=>{if(splitQuery.matches)maybeEnterSplitWorkbench();});

const htmlEscape=text=>String(text).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));

function readSavedChunks(){
 try{
  const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');
  return Array.isArray(raw)?raw.filter(item=>item&&item.courseId&&Number.isInteger(item.sentenceId)&&(!item.deletedAt||item.savedAt>item.deletedAt)):[];
 }catch{return [];}
}

let expressionTotal=0;

function renderQuickRow(){
 const row=document.querySelector('#quick-row');
 const courses=window.COURSES||[];
 if(!courses.length){row.hidden=true;return;}
 let lastId='';
 try{lastId=localStorage.getItem('practice.lastCourse')||'';}catch{}
 const continueCourse=courses.find(c=>c.id===lastId)||courses[0];
 let continuePos=0;
 try{continuePos=Math.max(0,Number(localStorage.getItem('position.'+continueCourse.id))||0);}catch{}
 const isResuming=lastId===continueCourse.id;
 const saved=readSavedChunks();
 const parts=[];
 parts.push(`<a class="quick-card continue" href="lesson.html?id=${encodeURIComponent(continueCourse.id)}&autoplay=1"><span class="quick-meta"><span class="quick-eyebrow">${isResuming?`继续 · 第 ${continuePos+1} 句`:'开始今日练习'}</span><span class="quick-title">${htmlEscape(continueCourse.title)}</span></span><svg class="quick-play" viewBox="0 0 24 24" width="16" height="16" aria-hidden="true"><path d="m7 4 13 8-13 8Z" fill="currentColor"/></svg></a>`);
 if(saved.length){
  parts.push(`<a class="quick-card tint" href="lesson.html?id=__phrasebook__"><span class="quick-eyebrow">收藏</span><span class="quick-title">${saved.length} 句</span></a>`);
 }
 if(expressionTotal>0){
  parts.push(`<a class="quick-card tint" href="expressions.html"><span class="quick-eyebrow"><span class="quick-dot" aria-hidden="true"></span>表达本</span><span class="quick-title">${expressionTotal} 个</span></a>`);
 }
 row.innerHTML=parts.join('');
 row.hidden=false;
}

function renderCourses(){
 if(window.PracticeApp){try{window.COURSES=JSON.parse(PracticeApp.getCourses());}catch{}}
 const courses=window.COURSES||[];
 document.querySelector('#course-count').textContent=`${courses.length} 门课程`;
 document.querySelector('#course-list').innerHTML=courses.map(c=>`<a class="course-link" data-course="${htmlEscape(c.id)}" href="lesson.html?id=${encodeURIComponent(c.id)}"><div class="course-cover"><img src="${htmlEscape(c.cover)}" alt="${htmlEscape(c.videoTitle||c.title)}" width="780" height="488" decoding="async"><span class="course-length">${Math.round(c.sourceSeconds)}s</span></div><div class="course-content"><h2>${htmlEscape(c.title)}</h2><div class="course-meta">${htmlEscape(c.label)} · ${c.groupCount} 句</div></div></a>`).join('');
 renderQuickRow();
 markCourse(sessionStorage.getItem('selected-course'));
}

async function loadCatalogExpressions(){
 if(location.protocol==='file:')return;
 try{
  const res=await fetch('catalog.json',{cache:'no-cache'});
  if(!res.ok)return;
  const catalog=await res.json();
  if(Array.isArray(catalog.courses)){
   expressionTotal=catalog.courses.reduce((sum,c)=>sum+(Array.isArray(c.expressions)?c.expressions.length:0),0);
   renderQuickRow();
  }
 }catch{}
}

renderCourses();
loadCatalogExpressions();

window.refreshCourses=()=>{renderCourses();loadCatalogExpressions();};
if(window.PracticeApp){
 const sync=document.createElement('button');sync.className='sync-courses';sync.setAttribute('aria-label','检查新课程');sync.title='检查新课程';sync.innerHTML='<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M20 7v5h-5M4 17v-5h5"/><path d="M6.5 6a8 8 0 0 1 13 4M4.5 14a8 8 0 0 0 13 4"/></svg>';sync.onclick=()=>PracticeApp.syncCourses();document.querySelector('.library-title').append(sync);
 document.querySelector('#course-list').addEventListener('click',event=>{const link=event.target.closest('.course-link');if(link){event.preventDefault();PracticeApp.openCourse(new URL(link.href).searchParams.get('id'));}});
}

function markCourse(id){document.querySelectorAll('.course-link,.course-cover,.course-content h2').forEach(el=>el.style.viewTransitionName='none');const link=[...document.querySelectorAll('.course-link')].find(el=>el.dataset.course===id);if(link){link.style.viewTransitionName='course-container';link.querySelector('.course-cover').style.viewTransitionName='course-cover';link.querySelector('h2').style.viewTransitionName='course-title';}}
markCourse(sessionStorage.getItem('selected-course'));
document.querySelector('#course-list').addEventListener('click',event=>{const link=event.target.closest('.course-link');if(link){sessionStorage.setItem('selected-course',link.dataset.course);markCourse(link.dataset.course);}},true);
addEventListener('pagereveal',()=>{renderQuickRow();markCourse(sessionStorage.getItem('selected-course'));});
addEventListener('pageshow',renderQuickRow);
