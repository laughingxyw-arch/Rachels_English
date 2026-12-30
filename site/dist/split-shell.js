'use strict';
(() => {
 const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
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
 const aside=document.createElement('aside');
 aside.className='split-sidebar';
 aside.setAttribute('aria-label','课程导航侧栏');
 document.body.classList.add('has-split');
 document.body.prepend(aside);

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

  const listHtml=courses.map(c=>{
   const active=!isExprPage&&currentId===c.id;
   return `<a class="sidebar-course${active?' active':''}" data-sidebar-course="${esc(c.id)}" href="lesson.html?id=${encodeURIComponent(c.id)}"${active?' aria-current="page"':''}><span class="sidebar-indicator" aria-hidden="true"></span><span class="sidebar-cover"><img src="${esc(c.cover)}" alt="" width="72" height="46" decoding="async"><span class="sidebar-dur">${Math.round(c.sourceSeconds)}s</span></span><span class="sidebar-info"><span class="sidebar-course-title">${esc(c.title)}</span><span class="sidebar-course-meta">${esc(c.label)} · ${c.groupCount} 句</span></span></a>`;
  }).join('');

  aside.innerHTML=`<div class="sidebar-header"><div class="sidebar-top-row"><span class="library-overline">RACHEL’S ENGLISH</span><button class="theme-cycle" type="button" data-theme-cycle aria-label="切换外观主题">自动</button></div><div class="sidebar-title-row"><h2>原声练习</h2><span class="sidebar-count">${courses.length} 门课程</span></div>${shortcutsHtml}</div><nav class="sidebar-list" aria-label="全部课程">${listHtml}</nav>`;
  window.PracticeTheme?.sync();
 }

 aside.addEventListener('click',e=>{
  const link=e.target.closest('a');
  if(!link)return;
  const cid=link.dataset.sidebarCourse;
  // Guard re-tapping the already open course so playback is never interrupted.
  if(cid&&!isExprPage&&cid===currentId){e.preventDefault();return;}
  if(isExprPage&&link.getAttribute('href')==='expressions.html'){e.preventDefault();return;}
  if(currentId===PHRASEBOOK_ID&&link.getAttribute('href')==='lesson.html?id=__phrasebook__'){e.preventDefault();return;}
  try{sessionStorage.setItem('sidebar.scrollTop',String(aside.scrollTop));}catch{}
 });

 renderSidebar();
 try{
  const savedScroll=Number(sessionStorage.getItem('sidebar.scrollTop'));
  if(Number.isFinite(savedScroll)&&savedScroll>0)aside.scrollTop=savedScroll;
  else{
   const activeEl=aside.querySelector('.sidebar-course.active');
   if(activeEl)activeEl.scrollIntoView({block:'nearest'});
  }
 }catch{}

 window.addEventListener('practice:saved-changed',renderSidebar);
 window.addEventListener('storage',e=>{if(e.key==='practice.savedChunks')renderSidebar();});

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
