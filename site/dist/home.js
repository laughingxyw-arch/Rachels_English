'use strict';
const splitQuery=matchMedia('(min-width: 840px) and (min-height: 500px) and (min-aspect-ratio: 1001/1000)');
function maybeEnterSplitWorkbench(){
 if(window.PracticeApp||!splitQuery.matches)return false;
 if(location.hash==='#quiz'){
  location.replace('expressions.html?quiz=1');
  return true;
 }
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
const EQ=window.ExpressionQuiz;
const reduced=()=>matchMedia('(prefers-reduced-motion:reduce)').matches||document.documentElement.hasAttribute('data-reduced-motion');

function readSavedChunks(){
 try{
  const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');
  return Array.isArray(raw)?raw.filter(item=>item&&item.courseId&&Number.isInteger(item.sentenceId)&&(!item.deletedAt||item.savedAt>item.deletedAt)):[];
 }catch{return [];}
}

let expressionTotal=0;
let catalogCourses=[];
let pagerHandle=null;
let quizHandle=null;
let rootInitialized=false;
const expandedSeries=LB?LB.readExpandedSeries():new Set();

function scrollRoot(pageIdx,instant=false){
 const root=document.querySelector('#root-pager');
 if(!root)return;
 const w=root.clientWidth;
 if(w<=0)return;
 root.scrollTo({left:pageIdx*w,behavior:(instant||reduced())?'auto':'smooth'});
 if(pageIdx===1&&quizHandle)quizHandle.pauseAudio();
}

function practiceHubHtml(courses){
 if(!courses.length)return '';
 let lastId='';
 try{lastId=localStorage.getItem('practice.lastCourse')||'';}catch{}
 const continueCourse=courses.find(c=>c.id===lastId)||courses[0];
 let continuePos=0;
 try{continuePos=Math.max(0,Number(localStorage.getItem('position.'+continueCourse.id))||0);}catch{}
 const isResuming=lastId===continueCourse.id;
 const saved=readSavedChunks();
 const tools=[];
 if(saved.length){
  tools.push(`<a class="hub-tool" data-phrasebook-link href="lesson.html?id=__phrasebook__"><span class="hub-tool-label">收藏</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${saved.length} 句</span></a>`);
 }
 if(expressionTotal>0){
  tools.push(`<a class="hub-tool" href="expressions.html"><span class="hub-tool-label">表达本</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${expressionTotal}</span></a>`);
  const showDot=!EQ||EQ.getTodayQuizCards()===0;
  tools.push(`<button class="hub-tool hub-tool-quiz" type="button" data-open-quiz><span class="hub-tool-value">抽查</span>${showDot?'<span class="cat-tab-dot" aria-hidden="true"></span>':''}</button>`);
 }
 const toolsHtml=tools.length?`<div class="hub-tools${tools.length===1?' single':''}">${tools.join('<span class="hub-divider" aria-hidden="true"></span>')}</div>`:'';
 return `<div class="practice-hub"><a class="hub-continue" href="lesson.html?id=${encodeURIComponent(continueCourse.id)}&autoplay=1"><span class="quick-meta"><span class="quick-eyebrow">${isResuming?`继续 · 第 ${continuePos+1} 句`:'开始今日练习'}</span><span class="quick-title">${htmlEscape(continueCourse.title)}</span></span><svg class="quick-play" viewBox="0 0 24 24" width="15" height="15" aria-hidden="true"><path d="m7 4 13 8-13 8Z" fill="currentColor"/></svg></a>${toolsHtml}</div>`;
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
 const hub=catId==='all'?practiceHubHtml(courses):'';
 if(!entries.length){
  paneEl.innerHTML=`${hub}<p class="cat-empty">该分类暂无课程。</p>`;
  return;
 }
 paneEl.innerHTML=`${hub}<div class="course-grid">${entries.map(e=>e.type==='series'?seriesCardHtml(e):courseCardHtml(e.course,e.inSeries,e.unseen)).join('')}</div>`;
}

function initStandaloneQuiz(){
 const pane=document.querySelector('#quiz-screen');
 if(!EQ||!pane||quizHandle)return;
 quizHandle=EQ.mountQuiz(pane,{
  courses:catalogCourses.length?catalogCourses:(window.COURSES||[]),
  onClose:()=>scrollRoot(1,false),
  onStatsChange:()=>{
   const allPane=document.querySelector('[data-cat-pane="all"]');
   if(allPane)renderPaneContent(allPane,window.COURSES||[],'all',LB.readSeenSet());
  }
 });
}

function renderCourses(){
 if(window.PracticeApp){try{window.COURSES=JSON.parse(PracticeApp.getCourses());}catch{}}
 const courses=window.COURSES||[];
 const tabBar=document.querySelector('#category-tabs');
 const pager=document.querySelector('#course-pager');
 const seenSet=LB.readSeenSet();

 initStandaloneQuiz();

 if(!pagerHandle){
  tabBar.innerHTML=LB.CATEGORIES.map((cat,i)=>`<button class="cat-tab" type="button" role="tab" data-cat="${cat.id}" aria-selected="${i===0}"><span>${htmlEscape(cat.label)}</span></button>`).join('')+'<span class="cat-indicator" aria-hidden="true"></span>';
  pager.innerHTML=LB.CATEGORIES.map(cat=>`<section class="cat-pane" data-cat-pane="${cat.id}" role="tabpanel" aria-label="${htmlEscape(cat.label)}"></section>`).join('');
  LB.CATEGORIES.forEach(cat=>{
   const pane=pager.querySelector(`[data-cat-pane="${cat.id}"]`);
   renderPaneContent(pane,courses,cat.id,seenSet);
  });
  pagerHandle=LB.mountPager({
   tabBarEl:tabBar,
   trackEl:pager,
   initialIndex:LB.readSavedTabIndex(LB.CATEGORIES.length),
   autoHeight:true
  });
 }else{
  LB.CATEGORIES.forEach(cat=>{
   const pane=pager.querySelector(`[data-cat-pane="${cat.id}"]`);
   if(pane)renderPaneContent(pane,courses,cat.id,seenSet);
  });
  pagerHandle.refreshVisuals();
 }

 if(!rootInitialized){
  rootInitialized=true;
  const openQuiz=location.hash==='#quiz';
  requestAnimationFrame(()=>scrollRoot(openQuiz?0:1,true));
  if(openQuiz&&history.replaceState)history.replaceState(null,'',location.pathname+location.search);
 }
 markCourse(sessionStorage.getItem('selected-course'));
}

async function loadCatalogExpressions(){
 if(location.protocol==='file:')return;
 try{
  const res=await fetch('catalog.json',{cache:'no-cache'});
  if(!res.ok)return;
  const catalog=await res.json();
  if(Array.isArray(catalog.courses)){
   catalogCourses=catalog.courses;
   expressionTotal=catalog.courses.reduce((sum,c)=>sum+(Array.isArray(c.expressions)?c.expressions.length:0),0);
   const allPane=document.querySelector('[data-cat-pane="all"]');
   if(allPane)renderPaneContent(allPane,window.COURSES||[],'all',LB.readSeenSet());
   if(quizHandle)quizHandle.setCourses(catalogCourses);
   if(pagerHandle)requestAnimationFrame(()=>pagerHandle.refreshVisuals());
  }
 }catch{}
}

renderCourses();
loadCatalogExpressions();

const rootPagerEl=document.querySelector('#root-pager');
if(rootPagerEl){
 let lastRootPage=1;
 rootPagerEl.addEventListener('scroll',()=>{
  const w=rootPagerEl.clientWidth;
  if(w<=0)return;
  const p=Math.round(rootPagerEl.scrollLeft/w);
  if(p!==lastRootPage){
   lastRootPage=p;
   if(p===1&&quizHandle)quizHandle.pauseAudio();
   if(p===0&&quizHandle)quizHandle.refresh();
  }
 },{passive:true});
}

document.querySelector('#course-pager').addEventListener('click',event=>{
 if(event.target.closest('[data-open-quiz]')){
  scrollRoot(0,false);
  return;
 }
 const pbLink=event.target.closest('[data-phrasebook-link]');
 if(pbLink){
  document.querySelectorAll('.course-link,.course-cover,.course-content h2,[data-phrasebook-link]').forEach(el=>el.style.viewTransitionName='none');
  pbLink.style.viewTransitionName='course-container';
  sessionStorage.setItem('selected-course','__phrasebook__');
  return;
 }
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

window.addEventListener('hashchange',()=>{if(location.hash==='#quiz')scrollRoot(0,false);});

window.refreshCourses=()=>{renderCourses();loadCatalogExpressions();};
if(window.PracticeApp){
 const sync=document.createElement('button');sync.className='sync-courses';sync.setAttribute('aria-label','检查新课程');sync.title='检查新课程';sync.innerHTML='<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round"><path d="M20 7v5h-5M4 17v-5h5"/><path d="M6.5 6a8 8 0 0 1 13 4M4.5 14a8 8 0 0 0 13 4"/></svg>';sync.onclick=()=>PracticeApp.syncCourses();document.querySelector('.library-title').append(sync);
}

function markCourse(id){
 document.querySelectorAll('.course-link,.course-cover,.course-content h2,[data-phrasebook-link]').forEach(el=>el.style.viewTransitionName='none');
 if(!id)return;
 const activeCat=LB.CATEGORIES[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
 const scope=document.querySelector(`[data-cat-pane="${activeCat}"]`)||document;
 if(id==='__phrasebook__'){
  const pb=scope.querySelector('[data-phrasebook-link]');
  if(pb)pb.style.viewTransitionName='course-container';
  return;
 }
 const link=scope.querySelector(`.course-link[data-course="${CSS.escape(id)}"]`);
 if(link){link.style.viewTransitionName='course-container';link.querySelector('.course-cover').style.viewTransitionName='course-cover';link.querySelector('h2').style.viewTransitionName='course-title';}
}
addEventListener('pagereveal',()=>{renderCourses();});
addEventListener('pageshow',()=>{renderCourses();});
