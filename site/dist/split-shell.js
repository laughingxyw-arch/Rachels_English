'use strict';
(() => {
 const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
 const LB=window.LibraryBrowse;
 const PHRASEBOOK_ID='__phrasebook__';
 const isExprPage=location.pathname.endsWith('/expressions.html')||location.pathname==='expressions.html';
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
  LB.CATEGORIES.forEach(cat=>{
   const pane=aside.querySelector(`[data-sidebar-pane="${cat.id}"]`);
   if(!pane)return;
   const entries=LB.buildEntries(courses,cat.id,expandedSeries,seenSet);
   pane.innerHTML=`<nav class="sidebar-list" aria-label="${esc(cat.label)}课程">${entries.map(e=>e.type==='series'?sidebarSeriesHtml(e):sidebarCourseHtml(e.course,e.inSeries,e.unseen)).join('')}</nav>`;
  });
 }

 function renderSidebar(){
  const courses=window.COURSES||[];
  const savedCount=readSavedCount();
  const hasSaved=savedCount>0;
  const hasExpr=exprCount>0;
  const phraseSelected=currentId===PHRASEBOOK_ID;
  const exprSelected=isExprPage;

  let shortcutsHtml='';
  if(hasSaved||hasExpr){
   const btns=[];
   if(hasSaved){
    btns.push(`<a class="sidebar-pill${phraseSelected?' active':''}" href="lesson.html?id=__phrasebook__"><svg viewBox="0 0 24 24" width="14" height="14" fill="currentColor" aria-hidden="true"><path d="M6 3h12v18l-6-4.5L6 21Z"/></svg><span>${hasExpr?`收藏 · ${savedCount}`:`直觉句库 · ${savedCount} 句`}</span></a>`);
   }
   if(hasExpr){
    btns.push(`<a class="sidebar-pill${exprSelected?' active':''}" href="expressions.html"><span class="sidebar-dot" aria-hidden="true"></span><span>表达本 · ${exprCount}</span></a>`);
   }
   shortcutsHtml=`<div class="sidebar-shortcuts">${btns.join('')}</div>`;
  }

  if(!pagerHandle){
   const tabsHtml=LB.CATEGORIES.map((cat,i)=>`<button class="cat-tab" type="button" role="tab" data-cat="${cat.id}" aria-selected="${i===0}">${esc(cat.label)}</button>`).join('')+'<span class="cat-indicator" aria-hidden="true"></span>';
   const panesHtml=LB.CATEGORIES.map(cat=>`<div class="cat-pane sidebar-pane" data-sidebar-pane="${cat.id}" role="tabpanel" aria-label="${esc(cat.label)}"></div>`).join('');
   aside.innerHTML=`<div class="sidebar-header"><div class="sidebar-top-row"><span class="library-overline">RACHEL’S ENGLISH</span><button class="theme-cycle" type="button" data-theme-cycle aria-label="切换外观主题">自动</button></div><div class="sidebar-title-row"><h2>原声练习</h2><span class="sidebar-count">${courses.length} 门课程</span></div><div id="sidebar-shortcuts-slot">${shortcutsHtml}</div><div class="cat-tabs sidebar-cat-tabs" role="tablist" aria-label="课程分类">${tabsHtml}</div></div><div class="cat-pager sidebar-pager">${panesHtml}</div>`;
   renderSidebarPanes();
   pagerHandle=LB.mountPager({
    tabBarEl:aside.querySelector('.sidebar-cat-tabs'),
    trackEl:aside.querySelector('.sidebar-pager'),
    initialIndex:LB.readSavedTabIndex()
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
  if(cid&&!isExprPage&&cid===currentId){e.preventDefault();return;}
  if(isExprPage&&link.getAttribute('href')==='expressions.html'){e.preventDefault();return;}
  if(currentId===PHRASEBOOK_ID&&link.getAttribute('href')==='lesson.html?id=__phrasebook__'){e.preventDefault();return;}
  const activeCat=LB.CATEGORIES[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
  const activePane=aside.querySelector(`[data-sidebar-pane="${activeCat}"]`);
  try{if(activePane)sessionStorage.setItem('sidebar.scrollTop.'+activeCat,String(activePane.scrollTop));}catch{}
 });

 renderSidebar();
 requestAnimationFrame(()=>{
  const activeCat=LB.CATEGORIES[pagerHandle?pagerHandle.getIndex():0]?.id||'all';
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
 window.addEventListener('storage',e=>{if(e.key==='practice.savedChunks'||e.key==='practice.seenCourses')renderSidebar();});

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
