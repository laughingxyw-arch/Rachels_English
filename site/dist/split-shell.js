'use strict';
(() => {
 const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
 const LB=window.LibraryBrowse;
 const EQ=window.ExpressionQuiz;
 const SIDEBAR_CATS=LB.SIDEBAR_CATEGORIES||LB.CATEGORIES;
 const SIDEBAR_TAB_KEY='practice.sidebarTab';
 const PHRASEBOOK_ID='__phrasebook__';
 const isExprPage=location.pathname.endsWith('/expressions.html')||location.pathname==='expressions.html';
 const isQuizQuery=()=>isExprPage&&new URLSearchParams(location.search).get('quiz')==='1';
 const currentId=isExprPage?'__expressions__':(new URLSearchParams(location.search).get('id')||(window.COURSES&&window.COURSES[0]?.id)||'');

 function readSavedCount(){
  try{
   const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');
   return Array.isArray(raw)?raw.filter(x=>x&&x.courseId&&Number.isInteger(x.sentenceId)&&(!x.deletedAt||x.savedAt>x.deletedAt)).length:0;
  }catch{return 0;}
 }

 let exprCount=0;
 let pagerHandle=null;
 const expandedSeries=LB?LB.readExpandedSeries():new Set();
 const aside=document.createElement('aside');
 aside.className='split-sidebar';
 aside.setAttribute('aria-label','课程导航侧栏');
 document.body.classList.add('has-split');
 document.body.prepend(aside);

 function sidebarCourseHtml(c,inSeries,unseen){
  const active=!isExprPage&&currentId===c.id;
  const dot=unseen&&!active?'<span class="unseen-dot" aria-label="未练"></span>':'';
  return `<a class="sidebar-course${active?' active':''}${inSeries?' in-series':''}" data-sidebar-course="${esc(c.id)}" href="lesson.html?id=${encodeURIComponent(c.id)}"${active?' aria-current="page"':''}><span class="sidebar-indicator" aria-hidden="true"></span><span class="sidebar-cover"><img src="${esc(c.cover)}" alt="" width="72" height="46" decoding="async"><span class="sidebar-dur">${Math.round(c.sourceSeconds)}s</span></span><span class="sidebar-info"><span class="sidebar-course-title">${esc(c.title)}${dot}</span><span class="sidebar-course-meta">${esc(c.label)} · ${c.groupCount} 句</span></span></a>`;
 }

 function sidebarSeriesHtml(entry){
  const lead=entry.leadCourse;
  const hasActive=!isExprPage&&entry.courses.some(c=>c.id===currentId);
  const dot=entry.unseenCount>0?'<span class="unseen-dot" aria-label="有未练课程"></span>':'';
  const shortTitle=String(lead.title||'').replace(/^寻妈记\s*·\s*/,'');
  return `<button class="sidebar-series${entry.expanded?' open':''}${hasActive&&!entry.expanded?' active':''}" type="button" data-sidebar-series="${esc(entry.id)}" aria-expanded="${entry.expanded}"><span class="sidebar-indicator" aria-hidden="true"></span><span class="sidebar-cover series-stack"><img src="${esc(lead.cover)}" alt="" width="72" height="46" decoding="async"><span class="sidebar-dur">${entry.courses.length} 节</span></span><span class="sidebar-info"><span class="sidebar-course-title">${esc(entry.title)}${dot}</span><span class="sidebar-course-meta">合集 · ${esc(shortTitle)}</span></span><span class="series-chevron" aria-hidden="true">▾</span></button>`;
 }

 function renderSidebarPanes(){
  const courses=window.COURSES||[];
  const seenSet=LB.readSeenSet();
  SIDEBAR_CATS.forEach(cat=>{
   const pane=aside.querySelector(`[data-sidebar-pane="${cat.id}"]`);
   if(!pane)return;
   const entries=LB.buildEntries(courses,cat.id,expandedSeries,seenSet);
   pane.innerHTML=`<nav class="sidebar-list" aria-label="${esc(cat.label)}课程">${entries.map(e=>e.type==='series'?sidebarSeriesHtml(e):sidebarCourseHtml(e.course,e.inSeries,e.unseen)).join('')}</nav>`;
  });
 }

 function renderSidebar(){
  const savedCount=readSavedCount();
  const hasSaved=savedCount>0;
  const hasExpr=exprCount>0;
  const quizSelected=isQuizQuery();
  const phraseSelected=currentId===PHRASEBOOK_ID;
  const exprSelected=isExprPage&&!quizSelected;

  let shortcutsHtml='';
  if(hasSaved||hasExpr){
   const btns=[];
   if(hasSaved){
    btns.push(`<a class="sidebar-hub-item${phraseSelected?' active':''}" href="lesson.html?id=__phrasebook__"><span class="hub-tool-label">${hasExpr?'收藏':'直觉句库'}</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${savedCount} 句</span></a>`);
   }
   if(hasExpr){
    btns.push(`<a class="sidebar-hub-item${exprSelected?' active':''}" href="expressions.html"><span class="hub-tool-label">表达本</span><span class="hub-tool-sep" aria-hidden="true">·</span><span class="hub-tool-value">${exprCount}</span></a>`);
    if(exprCount>=4){
     const showDot=!quizSelected&&(!EQ||EQ.getTodayQuizCards()===0);
     btns.push(`<a class="sidebar-hub-item sidebar-hub-quiz${quizSelected?' active':''}" href="expressions.html?quiz=1"><span class="hub-tool-value">抽查</span>${showDot?'<span class="cat-tab-dot" aria-hidden="true"></span>':''}</a>`);
    }
   }
   shortcutsHtml=`<div class="sidebar-hub${btns.length===1?' single':''}">${btns.join('<span class="hub-divider" aria-hidden="true"></span>')}</div>`;
  }

  if(!pagerHandle){
   const tabsHtml=SIDEBAR_CATS.map((cat,i)=>`<button class="cat-tab" type="button" role="tab" data-cat="${cat.id}" aria-selected="${i===0}">${esc(cat.label)}</button>`).join('')+'<span class="cat-indicator" aria-hidden="true"></span>';
   const panesHtml=SIDEBAR_CATS.map(cat=>`<div class="cat-pane sidebar-pane" data-sidebar-pane="${cat.id}" role="tabpanel" aria-label="${esc(cat.label)}"></div>`).join('');
   aside.innerHTML=`<div class="sidebar-header"><div class="sidebar-title-row"><h2>原声练习</h2><button class="theme-cycle" type="button" data-theme-cycle aria-label="切换外观主题">自动</button></div><div id="sidebar-shortcuts-slot">${shortcutsHtml}</div><div class="cat-tabs sidebar-cat-tabs" role="tablist" aria-label="课程分类">${tabsHtml}</div></div><div class="cat-pager sidebar-pager">${panesHtml}</div>`;
   renderSidebarPanes();
   pagerHandle=LB.mountPager({
    tabBarEl:aside.querySelector('.sidebar-cat-tabs'),
    trackEl:aside.querySelector('.sidebar-pager'),
    initialIndex:LB.readSavedTabIndex(SIDEBAR_CATS.length,SIDEBAR_TAB_KEY),
    storageKey:SIDEBAR_TAB_KEY
   });
  }else{
   const slot=aside.querySelector('#sidebar-shortcuts-slot');
   if(slot)slot.innerHTML=shortcutsHtml;
   renderSidebarPanes();
   pagerHandle.refreshVisuals();
  }
  window.PracticeTheme?.sync();
 }

 aside.addEventListener('click',e=>{
  const seriesBtn=e.target.closest('[data-sidebar-series]');
  if(seriesBtn){
   const sid=seriesBtn.dataset.sidebarSeries;
   if(expandedSeries.has(sid))expandedSeries.delete(sid); else expandedSeries.add(sid);
   LB.saveExpandedSeries(expandedSeries);
   renderSidebarPanes();
   return;
  }
  const link=e.target.closest('a');
  if(!link)return;
  const cid=link.dataset.sidebarCourse;
  const href=link.getAttribute('href');
  if(cid&&!isExprPage&&cid===currentId){e.preventDefault();return;}
  if(isExprPage&&!isQuizQuery()&&href==='expressions.html'){e.preventDefault();return;}
  if(isQuizQuery()&&href==='expressions.html?quiz=1'){e.preventDefault();return;}
  if(currentId===PHRASEBOOK_ID&&href==='lesson.html?id=__phrasebook__'){e.preventDefault();return;}
  const activeCat=SIDEBAR_CATS[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
  const activePane=aside.querySelector(`[data-sidebar-pane="${activeCat}"]`);
  try{if(activePane)sessionStorage.setItem('sidebar.scrollTop.'+activeCat,String(activePane.scrollTop));}catch{}
 });

 renderSidebar();
 requestAnimationFrame(()=>{
  const activeCat=SIDEBAR_CATS[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
  const activePane=aside.querySelector(`[data-sidebar-pane="${activeCat}"]`);
  if(!activePane)return;
  try{
   const savedScroll=Number(sessionStorage.getItem('sidebar.scrollTop.'+activeCat));
   if(Number.isFinite(savedScroll)&&savedScroll>0)activePane.scrollTop=savedScroll;
   else{
    const activeEl=activePane.querySelector('.sidebar-course.active,.sidebar-series.active');
    if(activeEl)activeEl.scrollIntoView({block:'nearest'});
   }
  }catch{}
 });

 window.addEventListener('practice:saved-changed',renderSidebar);
 window.addEventListener('practice:seen-changed',renderSidebarPanes);
 window.addEventListener('practice:quiz-changed',renderSidebar);
 window.addEventListener('practice:expr-mode-changed',renderSidebar);
 window.addEventListener('storage',e=>{if(e.key==='practice.savedChunks'||e.key==='practice.seenCourses'||e.key==='practice.quizDaily')renderSidebar();});

 async function loadExprCount(){
  if(location.protocol==='file:')return;
  try{
   const res=await fetch('catalog.json',{cache:'no-cache'});
   if(!res.ok)return;
   const catalog=await res.json();
   if(Array.isArray(catalog.courses)){
    exprCount=catalog.courses.reduce((s,c)=>s+(Array.isArray(c.expressions)?c.expressions.length:0),0);
    renderSidebar();
   }
  }catch{}
 }
 loadExprCount();
})();
