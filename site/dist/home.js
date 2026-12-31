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
const LB=window.LibraryBrowse;

function readSavedChunks(){
 try{
  const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');
  return Array.isArray(raw)?raw.filter(item=>item&&item.courseId&&Number.isInteger(item.sentenceId)&&(!item.deletedAt||item.savedAt>item.deletedAt)):[];
 }catch{return [];}
}

let expressionTotal=0;
let pagerHandle=null;
const expandedSeries=LB?LB.readExpandedSeries():new Set();

function renderQuickRow(){
 const hub=document.querySelector('#quick-row');
 const courses=window.COURSES||[];
 if(!courses.length){hub.hidden=true;return;}
 let lastId='';
 try{lastId=localStorage.getItem('practice.lastCourse')||'';}catch{}
 const continueCourse=courses.find(c=>c.id===lastId)||courses[0];
 let continuePos=0;
 try{continuePos=Math.max(0,Number(localStorage.getItem('position.'+continueCourse.id))||0);}catch{}
 const isResuming=lastId===continueCourse.id;
 const saved=readSavedChunks();
 const tools=[];
 if(saved.length){
  tools.push(`<a class="hub-tool" href="lesson.html?id=__phrasebook__"><span class="hub-tool-label">收藏</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${saved.length} 句</span></a>`);
 }
 if(expressionTotal>0){
  tools.push(`<a class="hub-tool" href="expressions.html"><span class="hub-tool-label">表达本</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${expressionTotal} 个</span></a>`);
 }
 const toolsHtml=tools.length?`<div class="hub-tools${tools.length===1?' single':''}">${tools.join('<span class="hub-divider" aria-hidden="true"></span>')}</div>`:'';
 hub.innerHTML=`<a class="hub-continue" href="lesson.html?id=${encodeURIComponent(continueCourse.id)}&autoplay=1"><span class="quick-meta"><span class="quick-eyebrow">${isResuming?`继续 · 第 ${continuePos+1} 句`:'开始今日练习'}</span><span class="quick-title">${htmlEscape(continueCourse.title)}</span></span><svg class="quick-play" viewBox="0 0 24 24" width="15" height="15" aria-hidden="true"><path d="m7 4 13 8-13 8Z" fill="currentColor"/></svg></a>${toolsHtml}`;
 hub.hidden=false;
}

function courseCardHtml(c,inSeries,unseen){
 const dot=unseen?'<span class="unseen-dot" aria-label="未练"></span>':'';
 return `<a class="course-link${inSeries?' in-series':''}" data-course="${htmlEscape(c.id)}" href="lesson.html?id=${encodeURIComponent(c.id)}"><div class="course-cover"><img src="${htmlEscape(c.cover)}" alt="${htmlEscape(c.videoTitle||c.title)}" width="780" height="488" decoding="async"><span class="course-length">${Math.round(c.sourceSeconds)}s</span></div><div class="course-content"><h2>${htmlEscape(c.title)}${dot}</h2><div class="course-meta">${htmlEscape(c.label)} · ${c.groupCount} 句</div></div></a>`;
}

function seriesCardHtml(entry){
 const lead=entry.leadCourse;
 const dot=entry.unseenCount>0?'<span class="unseen-dot" aria-label="有未练课程"></span>':'';
 const shortTitle=String(lead.title||'').replace(/^寻妈记\s*·\s*/,'');
 return `<button class="series-card${entry.expanded?' open':''}" type="button" data-series-toggle="${htmlEscape(entry.id)}" aria-expanded="${entry.expanded}"><div class="series-cover"><img src="${htmlEscape(lead.cover)}" alt="" width="780" height="488" decoding="async"><span class="course-length">${entry.courses.length} 节</span></div><div class="course-content"><h2>${htmlEscape(entry.title)}${dot}</h2><div class="course-meta">合集 · ${htmlEscape(shortTitle)}</div></div><span class="series-chevron" aria-hidden="true">▾</span></button>`;
}

function renderPaneContent(paneEl,courses,catId,seenSet){
 const entries=LB.buildEntries(courses,catId,expandedSeries,seenSet);
 if(!entries.length){
  paneEl.innerHTML='<p class="cat-empty">该分类暂无课程。</p>';
  return;
 }
 paneEl.innerHTML=`<div class="course-grid">${entries.map(e=>e.type==='series'?seriesCardHtml(e):courseCardHtml(e.course,e.inSeries,e.unseen)).join('')}</div>`;
}

function renderCourses(){
 if(window.PracticeApp){try{window.COURSES=JSON.parse(PracticeApp.getCourses());}catch{}}
 const courses=window.COURSES||[];
 const tabBar=document.querySelector('#category-tabs');
 const pager=document.querySelector('#course-pager');
 const seenSet=LB.readSeenSet();

 if(!pagerHandle){
  tabBar.innerHTML=LB.CATEGORIES.map((cat,i)=>`<button class="cat-tab" type="button" role="tab" data-cat="${cat.id}" aria-selected="${i===0}">${htmlEscape(cat.label)}</button>`).join('')+'<span class="cat-indicator" aria-hidden="true"></span>';
  pager.innerHTML=LB.CATEGORIES.map(cat=>`<section class="cat-pane" data-cat-pane="${cat.id}" role="tabpanel" aria-label="${htmlEscape(cat.label)}"></section>`).join('');
  LB.CATEGORIES.forEach(cat=>{
   const pane=pager.querySelector(`[data-cat-pane="${cat.id}"]`);
   renderPaneContent(pane,courses,cat.id,seenSet);
  });
  pagerHandle=LB.mountPager({
   tabBarEl:tabBar,
   trackEl:pager,
   initialIndex:LB.readSavedTabIndex(),
   autoHeight:true
  });
 }else{
  LB.CATEGORIES.forEach(cat=>{
   const pane=pager.querySelector(`[data-cat-pane="${cat.id}"]`);
   if(pane)renderPaneContent(pane,courses,cat.id,seenSet);
  });
  pagerHandle.refreshVisuals();
 }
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

document.querySelector('#course-pager').addEventListener('click',event=>{
 const toggle=event.target.closest('[data-series-toggle]');
 if(toggle){
  const sid=toggle.dataset.seriesToggle;
  if(expandedSeries.has(sid))expandedSeries.delete(sid); else expandedSeries.add(sid);
  LB.saveExpandedSeries(expandedSeries);
  const allPane=document.querySelector('[data-cat-pane="all"]');
  if(allPane)renderPaneContent(allPane,window.COURSES||[],'all',LB.readSeenSet());
  if(pagerHandle)pagerHandle.refreshVisuals();
  return;
 }
 const link=event.target.closest('.course-link');
 if(link){
  const cid=link.dataset.course;
  LB.markSeen(cid);
  sessionStorage.setItem('selected-course',cid);
  markCourse(cid);
  if(window.PracticeApp){
   event.preventDefault();
   PracticeApp.openCourse(cid);
  }
 }
});

window.refreshCourses=()=>{renderCourses();loadCatalogExpressions();};
if(window.PracticeApp){
 const sync=document.createElement('button');sync.className='sync-courses';sync.setAttribute('aria-label','检查新课程');sync.title='检查新课程';sync.innerHTML='<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M20 7v5h-5M4 17v-5h5"/><path d="M6.5 6a8 8 0 0 1 13 4M4.5 14a8 8 0 0 0 13 4"/></svg>';sync.onclick=()=>PracticeApp.syncCourses();document.querySelector('.library-title').append(sync);
}

function markCourse(id){
 document.querySelectorAll('.course-link,.course-cover,.course-content h2').forEach(el=>el.style.viewTransitionName='none');
 if(!id)return;
 const activeCat=LB.CATEGORIES[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
 const scope=document.querySelector(`[data-cat-pane="${activeCat}"]`)||document;
 const link=scope.querySelector(`.course-link[data-course="${CSS.escape(id)}"]`);
 if(link){link.style.viewTransitionName='course-container';link.querySelector('.course-cover').style.viewTransitionName='course-cover';link.querySelector('h2').style.viewTransitionName='course-title';}
}
addEventListener('pagereveal',()=>{renderCourses();});
addEventListener('pageshow',()=>{renderCourses();});
