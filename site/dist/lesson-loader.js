'use strict';
if(window.PracticeApp){try{window.COURSES=JSON.parse(PracticeApp.getCourses());}catch{}}
const params=new URLSearchParams(location.search);
const lessonId=params.get('id')||(window.COURSES&&window.COURSES[0]?.id)||'4dXbgvm4_7g';
const PHRASEBOOK_ID='__phrasebook__';

function mountApp(){
 const app=document.createElement('script');
 app.src='app.js';
 app.onload=()=>document.querySelector('#dialogue').removeAttribute('aria-busy');
 document.body.append(app);
}

function loadLessonScript(courseId){
 return new Promise((resolve,reject)=>{
  const prev=window.LESSON;
  const s=document.createElement('script');
  s.src='lessons/'+encodeURIComponent(courseId)+'.js';
  s.onload=()=>{const data=window.LESSON;window.LESSON=prev;if(data)resolve(data);else reject(new Error('invalid'));};
  s.onerror=()=>{window.LESSON=prev;reject(new Error('missing'));};
  document.body.append(s);
 });
}

async function initPhrasebook(){
 let saved=[];
 try{
  const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');
  if(Array.isArray(raw))saved=raw.filter(x=>x&&x.courseId&&Number.isInteger(x.sentenceId)&&(!x.deletedAt||x.savedAt>x.deletedAt));
 }catch{}
 if(!saved.length){location.replace('index.html');return;}
 const heading=document.querySelector('.heading');
 const badge=document.createElement('div');
 badge.className='phrasebook-cover';
 badge.innerHTML='<svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor" aria-hidden="true"><path d="M6 3h12v18l-6-4.5L6 21Z"/></svg>';
 heading.prepend(badge);
 document.title='直觉句库 · 原声跟读';
 const h1=document.querySelector('#lesson-title');
 h1.innerHTML='';
 h1.append(document.createTextNode('直觉句库'));
 const label=document.createElement('span');
 label.textContent=`我的收藏 · ${saved.length} 句`;
 h1.append(label);
 document.querySelector('#dock-title').textContent='直觉句库';
 document.querySelector('#dialogue').setAttribute('aria-busy','true');

 const courseById=new Map((window.COURSES||[]).map(c=>[c.id,c]));
 const uniqueIds=[...new Set(saved.map(x=>x.courseId))].filter(id=>courseById.has(id));
 const loaded=new Map();
 for(const cid of uniqueIds){
  try{loaded.set(cid,await loadLessonScript(cid));}catch{}
 }
 const groups=[],drill=[],cues=[];
 for(const chunk of saved){
  const lesson=loaded.get(chunk.courseId);
  const course=courseById.get(chunk.courseId);
  const orig=lesson?.groups?.[chunk.sentenceId];
  if(!orig||!course)continue;
  const newId=groups.length;
  groups.push({...orig,id:newId,originCourseId:chunk.courseId,originSentenceId:orig.id,originCourseTitle:course.title});
  cues.push((lesson.cues&&lesson.cues[orig.id])||[]);
  const matching=(lesson.drill||[]).filter(b=>b.group===orig.id);
  if(matching.length){
   matching.forEach(b=>drill.push({...b,group:newId}));
  }else{
   drill.push({group:newId,whole:true,audioFile:orig.audioFile,duration_seconds:orig.duration,sourceStart:orig.start,lead:orig.lead,repeats:3});
  }
 }
 if(!groups.length){location.replace('index.html');return;}
 window.CURRENT_COURSE={id:PHRASEBOOK_ID,title:'直觉句库',label:`我的收藏 · ${groups.length} 句`,noSource:true};
 window.LESSON={groups,drill,cues,continuous:null};
 mountApp();
}

if(lessonId===PHRASEBOOK_ID){
 initPhrasebook();
}else{
 const course=(window.COURSES||[]).find(item=>item.id===lessonId);
 if(!course){location.replace('index.html');}
 else{
  window.CURRENT_COURSE=course;
  window.LibraryBrowse?.markSeen(course.id);
  const cover=document.createElement('img');
  cover.className='lesson-cover';
  cover.src=course.cover;
  cover.alt='';
  cover.width=76;
  cover.height=50;
  cover.style.viewTransitionName='course-cover';
  document.querySelector('.heading').prepend(cover);
  const h1=document.querySelector('#lesson-title');
  h1.style.viewTransitionName='course-title';
  document.title=course.title+' · 原声跟读';
  h1.innerHTML='';
  h1.append(document.createTextNode(course.title));
  const label=document.createElement('span');
  label.textContent=course.label;
  h1.append(label);
  document.querySelector('#dock-title').textContent=course.title;
  const sourceLink=document.querySelector('.source');
  if(course.noSource){
   sourceLink.hidden=true;
  }else{
   sourceLink.href=course.sourceUrl||('https://www.youtube.com/watch?v='+course.id+(course.sourceStartSeconds?'&t='+Math.floor(course.sourceStartSeconds)+'s':''));
   sourceLink.hidden=false;
  }
  document.querySelector('#dialogue').setAttribute('aria-busy','true');
  const data=document.createElement('script');
  data.src='lessons/'+encodeURIComponent(course.id)+'.js';
  data.onload=mountApp;
  data.onerror=()=>{document.querySelector('#dialogue').textContent='课程文件未加载，请刷新重试。';};
  document.body.append(data);
 }
}
