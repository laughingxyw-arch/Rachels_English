'use strict';
(() => {
 const {groups,drill,continuous}=window.LESSON;
 const course=window.CURRENT_COURSE||{id:'4dXbgvm4_7g',title:''};
 const isPhrasebook=course.id==='__phrasebook__';
 const cues=window.LESSON.cues||groups.map(()=>[]);
 const $=id=>document.getElementById(id);
 const esc=s=>String(s).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
 const shortGloss=zh=>{const s=String(zh||'');const cut=s.split('；')[0].split(';')[0].trim();return cut||s.trim();};
 const audio=new Audio();
 audio.preload='metadata';
 const audioCache={};
 async function sourceURL(which){
  if(location.protocol==='file:')return which;
  if(!audioCache[which]){
   audioCache[which]=fetch(which).then(r=>{if(!r.ok)throw Error('音频加载失败');return r.blob();}).then(b=>URL.createObjectURL(b)).catch(e=>{delete audioCache[which];throw e;});
  }
  return audioCache[which];
 }

 /* Saved preferences */
 const readNum=(k,def,allowed)=>{try{const v=Number(localStorage.getItem(k));if(Number.isFinite(v)&&(!allowed||allowed.includes(v)))return v;}catch{}return def;};
 const readBool=(k,def)=>{try{const v=localStorage.getItem(k);if(v==='true')return true;if(v==='false')return false;}catch{}return def;};
 const readStr=(k,def,allowed)=>{try{const v=localStorage.getItem(k);if(v&&(!allowed||allowed.includes(v)))return v;}catch{}return def;};

 let repeatCount=Math.max(2,Math.min(5,Math.round(readNum('practice.repeats',3))));
 let speed=readNum('practice.speed',1,[.65,.8,1]);
 let gap=readNum('practice.gap',1.5,[1,1.5,2]);
 let shadow=readBool('practice.shadow',false);
 let showTranslation=readBool('practice.translation',false);
 let cuesEnabled=readBool('practice.cues',true);
 let reflex=readBool('practice.reflex',false);
 let loopMode=readStr('practice.loopMode','OFF',['OFF','SENTENCE','LESSON']);
 let mode='original';
 let selected=0,queue=[],index=0,running=false,paused=false,phase='idle',waitLeft=0,waitTotal=0,lastFrame=0,serial=0,playAll=true,played=false,taskStart=0,taskStarts=[],taskWaits=[],taskTotal=0,taskSpansSentences=false,continuousActive=false,peekedId=null;

 /* Saved chunks (直觉句库) */
 function readSavedChunks(){
  try{const raw=JSON.parse(localStorage.getItem('practice.savedChunks')||'[]');return Array.isArray(raw)?raw:[];}catch{return [];}
 }
 let savedChunks=readSavedChunks();
 function isSaved(cid,sid){return savedChunks.some(x=>x.courseId===cid&&x.sentenceId===sid&&(!x.deletedAt||x.savedAt>x.deletedAt));}
 function toggleSave(cid,sid){
  if(cid==='__phrasebook__')return;
  const now=Date.now();
  const existing=savedChunks.find(x=>x.courseId===cid&&x.sentenceId===sid);
  const currently=isSaved(cid,sid);
  const updated=currently
   ?{courseId:cid,sentenceId:sid,savedAt:existing?.savedAt||0,deletedAt:Math.max(now,(existing?.savedAt||0)+1)}
   :{courseId:cid,sentenceId:sid,savedAt:Math.max(now,(existing?.deletedAt||0)+1),deletedAt:existing?.deletedAt||0};
  savedChunks=[updated,...savedChunks.filter(x=>!(x.courseId===cid&&x.sentenceId===sid))];
  try{localStorage.setItem('practice.savedChunks',JSON.stringify(savedChunks));}catch{}
  updateBookmarkUI(cid,sid);
  window.dispatchEvent(new CustomEvent('practice:saved-changed'));
 }

 /* Smart Cues Tracker (exact parity with Android SmartCues.kt) */
 const SmartCues={
  REPLAY_MS:12000,
  BACKTRACK_MS:5000,
  SLOW_THRESHOLD:.66,
  currentId:-1,
  autoId:null,
  manual:null,
  lastHeardId:null,
  lastHeardAt:-1,
  lastAutoFrom:null,
  lastAutoAt:-1,
  reset(id=-1){this.currentId=id;this.autoId=null;this.manual=null;this.lastHeardId=null;this.lastHeardAt=-1;this.lastAutoFrom=null;this.lastAutoAt=-1;},
  onManualStart(id,now){
   if(id!==this.currentId){this.manual=null;this.autoId=null;}
   const replayed=this.lastHeardId===id&&this.lastHeardAt>=0&&(now-this.lastHeardAt)<=this.REPLAY_MS;
   const backtracked=this.lastAutoFrom===id&&this.lastAutoAt>=0&&(now-this.lastAutoAt)<=this.BACKTRACK_MS;
   if(replayed||backtracked)this.autoId=id;
   this.currentId=id;this.lastHeardId=id;this.lastHeardAt=now;
   if(this.lastAutoFrom!==null&&this.lastAutoFrom!==id){this.lastAutoFrom=null;this.lastAutoAt=-1;}
  },
  onAutoAdvance(fromId,toId,loop,isDrill,now){
   if(toId===fromId){
    if(loop==='SENTENCE'&&!isDrill)this.autoId=toId;
    this.currentId=toId;
    return;
   }
   this.lastAutoFrom=fromId;this.lastAutoAt=now;this.currentId=toId;this.autoId=null;this.manual=null;this.lastHeardId=toId;this.lastHeardAt=now;
  },
  onManualToggle(id,currentlyExpanded){
   const next=!currentlyExpanded;
   this.manual=[id,next];
   if(!next&&this.autoId===id)this.autoId=null;
   this.currentId=id;
  },
  shouldExpand(id){
   if(!cuesEnabled)return false;
   if(this.manual&&this.manual[0]===id)return this.manual[1];
   if(speed<=this.SLOW_THRESHOLD)return true;
   return this.autoId===id;
  }
 };

 /* Highlight matched expressions inside phrases cleanly */
 function findExpressionRanges(fullText,expressions){
  if(!fullText||!Array.isArray(expressions)||!expressions.length)return [];
  const lower=fullText.toLowerCase(),cand=[];
  for(const e of expressions){
   const needle=(e.text||'').trim().toLowerCase();
   if(!needle)continue;
   const i=lower.indexOf(needle);
   if(i>=0)cand.push([i,Math.min(fullText.length,i+needle.length)]);
  }
  cand.sort((a,b)=>a[0]-b[0]||b[1]-a[1]);
  const out=[];
  for(const r of cand){if(!out.length||r[0]>=out[out.length-1][1])out.push(r);}
  return out;
 }

 function renderPhrasesHtml(g){
  const fullText=g.phrases.map(p=>p.text).join(' ');
  const ranges=findExpressionRanges(fullText,g.expressions||[]);
  let offset=0;
  return g.phrases.map((p,i)=>{
   if(i>0)offset+=1;
   const pStart=offset,pEnd=offset+p.text.length;
   offset=pEnd;
   const local=ranges.filter(r=>r[1]>pStart&&r[0]<pEnd).map(r=>[Math.max(0,r[0]-pStart),Math.min(p.text.length,r[1]-pStart)]);
   if(!local.length)return `<span class="phrase" data-phrase="${i}">${esc(p.text)}</span>`;
   let html='',cursor=0;
   for(const [a,b] of local){
    if(a>cursor)html+=esc(p.text.slice(cursor,a));
    html+=`<mark class="expr-hl">${esc(p.text.slice(a,b))}</mark>`;
    cursor=b;
   }
   if(cursor<p.text.length)html+=esc(p.text.slice(cursor));
   return `<span class="phrase" data-phrase="${i}">${html}</span>`;
  }).join(' ');
 }

 /* Render per-lesson collapsible expressions card */
 const lessonExprs=isPhrasebook?[]:groups.flatMap(g=>(g.expressions||[]).map(e=>({sentenceId:g.id,expr:e})));
 let lessonExprsOpen=false;
 function renderLessonExprCard(){
  const card=$('lesson-expr-card');
  if(!lessonExprs.length){card.hidden=true;return;}
  card.hidden=false;
  card.classList.toggle('open',lessonExprsOpen);
  card.innerHTML=`<button type="button" class="lesson-expr-toggle" aria-expanded="${lessonExprsOpen}"><span class="lesson-expr-dot" aria-hidden="true"></span><span class="lesson-expr-title">本课核心表达</span><span class="lesson-expr-count">${lessonExprs.length} 个</span><span class="lesson-expr-chevron" aria-hidden="true">›</span></button><div class="lesson-expr-list"${lessonExprsOpen?'':' hidden'}>${lessonExprs.map(item=>`<button type="button" class="lesson-expr-item${item.sentenceId===selected?' focused':''}" data-jump="${item.sentenceId}"><span class="lesson-expr-item-body"><span class="lesson-expr-phrase">${esc(item.expr.phrase)}</span><span class="lesson-expr-zh">${esc(item.expr.zh)}</span></span><span class="lesson-expr-num">${String(item.sentenceId+1).padStart(2,'0')}</span></button>`).join('')}</div>`;
 }
 $('lesson-expr-card').addEventListener('click',e=>{
  if(e.target.closest('.lesson-expr-toggle')){lessonExprsOpen=!lessonExprsOpen;renderLessonExprCard();return;}
  const jump=e.target.closest('[data-jump]');
  if(jump)start(Number(jump.dataset.jump),true,true,true);
 });

 /* Render dialogue cards */
 const bookmarkSvg=(saved)=>saved
  ?'<svg viewBox="0 0 24 24" width="16" height="16" fill="currentColor" aria-hidden="true"><path d="M6 3h12v18l-6-4.5L6 21Z"/></svg>'
  :'<svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M6 3h12v18l-6-4.5L6 21Z"/></svg>';

 $('dialogue').innerHTML=groups.map(g=>{
  const originCid=g.originCourseId||course.id;
  const originSid=g.originSentenceId??g.id;
  const saved=isSaved(originCid,originSid);
  const exprs=g.expressions||[];
  const spoken=g.spoken||'';
  const gCues=cues[g.id]||[];
  const hasPron=Boolean(spoken||gCues.length);
  const phrasesHtml=renderPhrasesHtml(g);
  const exprHtml=exprs.map(e=>`<div class="inline-expr-row"><span class="inline-expr-dot" aria-hidden="true"></span><span>${esc(e.phrase)} · ${esc(shortGloss(e.zh))}</span></div>`).join('');
  const footnoteHtml=hasPron?`<div class="pronunciation-footnote" data-footnote="${g.id}" hidden>${spoken?`<div><span class="footnote-label">实听连读</span><p class="spoken-text">${esc(spoken)}</p></div>`:''}${gCues.length?`<p class="cues-text">${gCues.map(esc).join(' · ')}</p>`:''}</div>`:'';
  return `<article class="sentence${g.id===0?' active':''}" id="sentence-${g.id}" data-card="${g.id}"><div class="sentence-row"><span class="number">${String(g.id+1).padStart(2,'0')}</span><div class="sentence-main">${isPhrasebook&&g.originCourseTitle?`<p class="origin-title">${esc(g.originCourseTitle)}</p>`:''}<div class="normal-view"><button type="button" class="sentence-button" data-sentence="${g.id}" aria-label="播放第 ${g.id+1} 句">${phrasesHtml}</button>${g.zh?`<p class="translation" lang="zh-CN"${showTranslation?'':' hidden'}>${esc(g.zh)}</p>`:''}</div><div class="reflex-view" hidden><p class="reflex-prompt" lang="zh-CN">${esc(g.zh||'先听原声并尝试脱口而出')}</p><div class="reflex-answer" data-reflex-answer="${g.id}" hidden><button type="button" class="sentence-button" data-sentence="${g.id}" aria-label="播放第 ${g.id+1} 句">${phrasesHtml}</button></div><button type="button" class="peek-btn" data-peek="${g.id}" hidden>看原文</button></div><div class="sentence-footer" data-footer="${g.id}" hidden><div class="inline-exprs">${exprHtml}</div>${hasPron?`<button type="button" class="cue-toggle" data-cue-toggle="${g.id}">发音提示 ▾</button>`:''}</div>${footnoteHtml}</div><button type="button" class="bookmark-btn${saved?' saved':''}" data-save-course="${esc(originCid)}" data-save-sentence="${originSid}" aria-label="${saved?'取消收藏':'收藏'}第 ${g.id+1} 句" aria-pressed="${saved}">${bookmarkSvg(saved)}</button></div></article>`;
 }).join('');

 function updateBookmarkUI(cid,sid){
  const saved=isSaved(cid,sid);
  document.querySelectorAll(`[data-save-course="${CSS.escape(cid)}"][data-save-sentence="${sid}"]`).forEach(btn=>{
   btn.classList.toggle('saved',saved);
   btn.setAttribute('aria-pressed',String(saved));
   btn.innerHTML=bookmarkSvg(saved);
  });
 }

 function syncCardViews(){
  const reflexRevealed=running&&phase!=='prompt';
  groups.forEach(g=>{
   const card=$(`sentence-${g.id}`);
   const active=g.id===selected;
   card.classList.toggle('active',active);
   const normalView=card.querySelector('.normal-view');
   const reflexView=card.querySelector('.reflex-view');
   normalView.hidden=reflex;
   reflexView.hidden=!reflex;
   const tr=normalView.querySelector('.translation');
   if(tr)tr.hidden=!showTranslation;

   const showReflexAns=active&&reflexRevealed||peekedId===g.id;
   const reflexAns=card.querySelector(`[data-reflex-answer="${g.id}"]`);
   const peekBtn=card.querySelector(`[data-peek="${g.id}"]`);
   if(reflex){
    reflexAns.hidden=!showReflexAns;
    if(active&&!reflexRevealed){
     peekBtn.hidden=false;
     peekBtn.textContent=peekedId===g.id?'收起原文':'看原文';
    }else{
     peekBtn.hidden=true;
    }
   }

   const hasPron=cuesEnabled&&Boolean(g.spoken||(cues[g.id]&&cues[g.id].length));
   const hasExpr=(g.expressions||[]).length>0;
   const allowHints=active&&(!reflex||showReflexAns);
   const expanded=allowHints&&hasPron&&SmartCues.shouldExpand(g.id);
   const footer=card.querySelector(`[data-footer="${g.id}"]`);
   const toggle=card.querySelector(`[data-cue-toggle="${g.id}"]`);
   const foot=card.querySelector(`[data-footnote="${g.id}"]`);
   footer.hidden=!(allowHints&&(hasExpr||hasPron));
   if(toggle){toggle.hidden=!hasPron;toggle.textContent=expanded?'收起 ▴':'发音提示 ▾';}
   if(foot)foot.hidden=!expanded;
  });
  renderLessonExprCard();
 }

 /* Icons & Dock UI */
 const icons={play:'<path d="m8 5 12 7-12 7Z" fill="currentColor" stroke="none"/>',pause:'<path d="M9 5v14M16 5v14" stroke-width="2.6"/>',prev:'<path d="M6 5v14m13-14-10 7 10 7Z"/>',next:'<path d="M18 5v14M5 5l10 7-10 7Z"/>'};
 const icon=k=>`<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${icons[k]}</svg>`;
 $('previous').innerHTML=icon('prev');
 $('next').innerHTML=icon('next');
 function playLabel(label){$('play').innerHTML=icon(label==='暂停'?'pause':'play');$('play').setAttribute('aria-label',label);$('play').title=label;}
 playLabel('播放');

 const loopLabels={OFF:'不循环',SENTENCE:'单句',LESSON:'整集'};
 function syncControlsUI(){
  $('reflex-quick').setAttribute('aria-pressed',String(reflex));
  $('translation-quick').setAttribute('aria-pressed',String(showTranslation));
  $('loop-quick').textContent=loopLabels[loopMode]+' ▾';
  $('loop-quick').setAttribute('aria-pressed',String(loopMode!=='OFF'));
  document.querySelectorAll('#loop-tray [data-loop]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.loop===loopMode)));
  $('mode-toggle').textContent=mode==='drill'?`复读`:'原句';
  $('repeat-setting').hidden=mode!=='drill';
  document.querySelectorAll('[data-repeat]').forEach(b=>b.setAttribute('aria-pressed',String(Number(b.dataset.repeat)===repeatCount)));
  document.querySelectorAll('[data-speed]').forEach(b=>b.setAttribute('aria-pressed',String(Number(b.dataset.speed)===speed)));
  $('shadow').checked=shadow;
  $('gap-label').hidden=!shadow;
  document.querySelectorAll('[data-gap]').forEach(b=>b.setAttribute('aria-pressed',String(Number(b.dataset.gap)===gap)));
  $('cues').checked=cuesEnabled;
 }

 const FOLLOW_IDLE_RESUME_MS=6000;
 let followSuspended=false;
 let followIdleTimer=0;
 let programmaticScrollUntil=0;

 function clearFollowIdleTimer(){
  if(followIdleTimer){clearTimeout(followIdleTimer);followIdleTimer=0;}
 }
 function scheduleFollowIdleResume(){
  clearFollowIdleTimer();
  if(!followSuspended||!running||paused)return;
  followIdleTimer=setTimeout(()=>{
   followIdleTimer=0;
   if(followSuspended&&running&&!paused){
    followSuspended=false;
    scrollToSentence(selected,true);
   }
  },FOLLOW_IDLE_RESUME_MS);
 }
 function noteUserScroll(){
  if(performance.now()<programmaticScrollUntil)return;
  followSuspended=true;
  scheduleFollowIdleResume();
 }
 window.addEventListener('wheel',noteUserScroll,{passive:true});
 window.addEventListener('touchmove',noteUserScroll,{passive:true});
 window.addEventListener('scroll',()=>{if(performance.now()>=programmaticScrollUntil&&followSuspended)scheduleFollowIdleResume();},{passive:true});

 function scrollToSentence(id,forceCenter=false){
  const el=$(`sentence-${id}`);
  if(!el)return;
  const rect=el.getBoundingClientRect();
  const playerEl=document.querySelector('.player');
  const usable=Math.max(160,(playerEl?playerEl.getBoundingClientRect().top:window.innerHeight)-16);
  const upper=usable*0.28,lower=usable*0.72;
  const cardCenter=rect.top+rect.height/2;
  const targetCenter=usable*0.50;
  const outOfBand=rect.height<=lower-upper?(rect.top<upper||rect.bottom>lower):(cardCenter<upper||cardCenter>lower);
  const needMove=forceCenter?Math.abs(cardCenter-targetCenter)>8:outOfBand;
  if(!needMove)return;
  const targetY=window.scrollY+(cardCenter-targetCenter);
  const reduced=matchMedia('(prefers-reduced-motion: reduce)').matches||document.documentElement.hasAttribute('data-reduced-motion');
  programmaticScrollUntil=performance.now()+(reduced?120:650);
  window.scrollTo({top:Math.max(0,targetY),behavior:reduced?'instant':'smooth'});
 }

 function focusGroup(id,scroll=false,forceCenter=false){
  if(selected!==id){clearHighlight();peekedId=null;}
  selected=id;
  $('previous').disabled=id===0;
  $('next').disabled=id===groups.length-1;
  if(!isPhrasebook){
   try{localStorage.setItem('practice.lastCourse',course.id);localStorage.setItem('position.'+course.id,String(id));}catch{}
  }
  $('position').textContent=`${String(id+1).padStart(2,'0')} / ${String(groups.length).padStart(2,'0')}`;
  syncCardViews();
  if(scroll&&(!followSuspended||forceCenter)){
   scrollToSentence(id,forceCenter);
  }
 }

 function clearHighlight(){
  window.ReadingTrace?.clear();
  document.querySelectorAll('.speaking').forEach(e=>e.classList.remove('speaking'));
 }
 function setWaitCaption(text='',prompting=false){
  const el=$('wait-caption');
  el.textContent=text;
  el.classList.toggle('prompting',prompting);
 }
 function progress(v){
  const el=document.querySelector('.progress');
  el.hidden=v===null;
  if(v===null){el.removeAttribute('aria-valuenow');return;}
  const p=Math.max(0,Math.min(100,v));
  $('progress-fill').style.transition=p===0?'none':'';
  $('progress-fill').style.width=p+'%';
  el.setAttribute('aria-valuenow',Math.round(p));
 }

 function canUseContinuous(){return mode==='original'&&!shadow&&playAll&&loopMode!=='SENTENCE'&&!reflex&&Boolean(continuous);}
 function clipWait(i){
  const item=queue[i];if(!item)return 0;
  if(i===queue.length-1&&!shadow&&loopMode==='OFF')return 0;
  const next=queue[i+1];
  if(shadow)return Math.max(.8,((item.duration-.2)/speed)*gap);
  if(mode==='drill')return (next&&next.group===item.group&&next.repeat>1?.7:1.2);
  return .5;
 }
 function reflexPromptSec(item){return Math.max(1.8,Math.min(4.8,(item.duration/speed)*.95));}

 function rebuildTimeline(){
  taskSpansSentences=queue.some(item=>item.group!==queue[0]?.group);
  taskTotal=0;taskStarts=[];
  taskWaits=queue.map((item,i)=>{
   taskStarts[i]=taskTotal;
   const dur=item.duration/speed;
   const wait=(i===queue.length-1&&!shadow&&loopMode!=='LESSON')?0:clipWait(i);
   taskTotal+=dur+wait;
   return wait;
  });
  if(running&&phase==='wait'){
   const frac=waitTotal?1-waitLeft/waitTotal:0;
   waitTotal=clipWait(index);
   waitLeft=waitTotal*(1-Math.max(0,Math.min(1,frac)));
  }
 }
 function taskProgress(local=0,complete=false){
  if(loopMode==='SENTENCE'||!taskSpansSentences){progress(null);return;}
  const item=queue[index];
  const elapsed=item?(taskStarts[index]||0)+Math.min(item.duration,local)/speed+(phase==='wait'?Math.max(0,waitTotal-waitLeft):0):taskTotal;
  progress(complete?100:taskTotal?elapsed/taskTotal*100:0);
 }

 function makeQueue(id,all){
  if(continuousActive&&continuous){
   return groups.filter(g=>g.id>=id).map((g,idx,arr)=>{
    const end=arr[idx+1]?arr[idx+1].start:continuous.sourceStart+continuous.duration;
    return {group:g.id,start:g.start-continuous.sourceStart,duration:end-g.start,sourceStart:g.start,lead:0,audioFile:continuous.audioFile,whole:true,repeat:1,total:1};
   });
  }
  if(mode==='original'){
   return groups.filter(g=>all?g.id>=id:g.id===id).map(g=>({group:g.id,start:0,duration:g.duration,sourceStart:g.start,lead:g.lead,audioFile:g.audioFile,whole:true,repeat:1,total:1}));
  }
  return drill.filter(b=>all?b.group>=id:b.group===id).flatMap(b=>Array.from({length:repeatCount},(_,i)=>({group:b.group,start:0,duration:b.duration_seconds,sourceStart:b.sourceStart,lead:b.lead,audioFile:b.audioFile,whole:b.whole,repeat:i+1,total:repeatCount})));
 }

 function stop(){
  serial++;audio.pause();running=false;paused=false;phase='idle';played=false;
  clearHighlight();playLabel('播放');progress(null);setWaitCaption('');syncCardViews();
 }

 function start(id=selected,all=true,playWhenReady=true,manual=true){
  if(manual){followSuspended=false;clearFollowIdleTimer();}
  if(manual&&playWhenReady)SmartCues.onManualStart(id,performance.now());
  stop();
  playAll=all;
  taskStart=loopMode==='LESSON'&&all?0:id;
  continuousActive=canUseContinuous();
  queue=makeQueue(taskStart,all);
  index=Math.max(0,queue.findIndex(item=>item.group===id));
  rebuildTimeline();
  running=true;paused=!playWhenReady;
  playLabel(paused?'播放':'暂停');
  beginClip();
 }

 async function beginClip(){
  const token=++serial,item=queue[index];
  if(!item)return finish();
  focusGroup(item.group,true);
  played=false;
  setWaitCaption('');
  const shouldPrompt=!paused&&reflex&&!continuousActive&&item.repeat===1&&(index===0||queue[index-1]?.group!==item.group);
  if(shouldPrompt){
   phase='prompt';
   waitLeft=waitTotal=reflexPromptSec(item);
   lastFrame=performance.now();
   syncCardViews();
   try{
    const src=await sourceURL(item.audioFile);
    if(token!==serial||!running)return;
    if(audio.src!==new URL(src,location.href).href)audio.src=src;
    audio.playbackRate=speed;
   }catch{}
   return;
  }
  await playCurrentAudio(token,item);
 }

 function boostPassiveForGroup(groupId){
  const g=groups[groupId];
  if(!g||!g.expressions||!g.expressions.length)return;
  const originCid=g.originCourseId||course.id;
  const originSid=g.originSentenceId??g.id;
  window.ExpressionQuiz?.passiveBoostSentence(originCid,originSid,g.expressions.length);
 }

 async function playCurrentAudio(token,item){
  phase='loading';
  syncCardViews();
  try{
   const src=await sourceURL(item.audioFile);
   if(token!==serial||!running)return;
   const targetHref=new URL(src,location.href).href;
   if(audio.src!==targetHref)audio.src=src;
   if(audio.readyState<2){
    await new Promise((resolve,reject)=>{
     const clean=()=>{audio.removeEventListener('loadeddata',ok);audio.removeEventListener('error',bad);};
     const ok=()=>{clean();resolve();};
     const bad=()=>{clean();reject(new Error('音频加载失败'));};
     audio.addEventListener('loadeddata',ok,{once:true});
     audio.addEventListener('error',bad,{once:true});
    });
   }
   if(token!==serial||!running)return;
   audio.playbackRate=speed;
   if(Math.abs(audio.currentTime-item.start)>.02){
    await new Promise(resolve=>{audio.addEventListener('seeked',resolve,{once:true});audio.currentTime=item.start;});
   }
   if(token!==serial||!running)return;
   if(!paused){await audio.play();if(token!==serial||!running)return;boostPassiveForGroup(item.group);}
   phase='audio';played=true;
   if(paused)audio.pause();
   syncCardViews();
  }catch{
   if(token!==serial)return;
   stop();
   setWaitCaption('音频加载失败，请点击句子重试');
  }
 }

 function enterWait(){
  audio.pause();clearHighlight();
  if(continuousActive){
   if(loopMode==='LESSON'){
    SmartCues.onAutoAdvance(selected,0,loopMode,false,performance.now());
    index=0;beginClip();return;
   }
   return finish();
  }
  if(index===queue.length-1&&!shadow&&loopMode==='OFF'){advance();return;}
  phase='wait';
  waitLeft=waitTotal=clipWait(index);
  lastFrame=performance.now();
 }

 function advance(){
  const prevGroup=queue[index]?.group;
  if(loopMode==='SENTENCE'&&prevGroup!==undefined&&queue[index+1]?.group!==prevGroup){
   index=queue.findIndex(item=>item.group===prevGroup);
   SmartCues.onAutoAdvance(prevGroup,prevGroup,loopMode,mode==='drill',performance.now());
   beginClip();return;
  }
  index++;
  if(index>=queue.length){
   if(loopMode==='LESSON'&&queue.length){
    index=0;
    if(prevGroup!==undefined)SmartCues.onAutoAdvance(prevGroup,queue[0].group,loopMode,mode==='drill',performance.now());
    beginClip();return;
   }
   return finish();
  }
  const nextGroup=queue[index].group;
  if(prevGroup!==undefined)SmartCues.onAutoAdvance(prevGroup,nextGroup,loopMode,mode==='drill',performance.now());
  beginClip();
 }

 function finish(){
  stop();
  taskProgress(0,true);
 }

 function frame(now){
  const delta=lastFrame?Math.min(.1,(now-lastFrame)/1000):0;
  lastFrame=now;
  if(running&&!paused){
   const item=queue[index];
   if(phase==='prompt'){
    waitLeft-=delta;
    setWaitCaption(`先试着说出英文 · ${Math.max(0,waitLeft).toFixed(1)} 秒`,true);
    if(waitLeft<=0){setWaitCaption('');playCurrentAudio(serial,item);}
   }else if(phase==='audio'&&played){
    if(continuousActive&&continuous){
     const source=continuous.sourceStart+audio.currentTime;
     let idx=0;
     for(let i=0;i<queue.length;i++){if(queue[i].sourceStart<=source)idx=i;else break;}
     if(idx!==index){
      const prevG=queue[index]?.group;
      clearHighlight();
      index=idx;
      const nextG=queue[index].group;
      if(prevG!==undefined&&prevG!==nextG)SmartCues.onAutoAdvance(prevG,nextG,loopMode,false,now);
      boostPassiveForGroup(nextG);
      focusGroup(nextG,true);
     }
     const cur=queue[index];
     taskProgress(Math.max(0,source-cur.sourceStart));
     highlightSentence(cur.group,source);
    }else if(item){
     const local=Math.max(0,audio.currentTime-item.start);
     taskProgress(local);
     highlightSentence(item.group,item.sourceStart+local-item.lead);
    }
   }else if(phase==='wait'){
    waitLeft-=delta;
    if(item)taskProgress(item.duration);
    setWaitCaption(shadow?`跟读 · ${Math.max(0,waitLeft).toFixed(1)} 秒`:'');
    if(waitLeft<=0){setWaitCaption('');advance();}
   }
  }
  requestAnimationFrame(frame);
 }

 function highlightSentence(groupId,source){
  const card=$(`sentence-${groupId}`);
  const scopeEl=reflex?card.querySelector('.reflex-view'):card.querySelector('.normal-view');
  groups[groupId].phrases.forEach((p,i)=>{
   const el=scopeEl.querySelector(`[data-phrase="${i}"]`);
   if(!el)return;
   const speaking=source>=p.start&&source<p.end;
   el.classList.toggle('speaking',speaking);
   const prog=p.end>p.start?Math.max(0,Math.min(1,(source-p.start)/(p.end-p.start))):0;
   window.ReadingTrace?.draw(el,prog,speaking);
  });
 }

 /* Event listeners */
 $('dialogue').addEventListener('click',e=>{
  const saveBtn=e.target.closest('[data-save-course]');
  if(saveBtn){e.stopPropagation();toggleSave(saveBtn.dataset.saveCourse,Number(saveBtn.dataset.saveSentence));return;}
  const cueBtn=e.target.closest('[data-cue-toggle]');
  if(cueBtn){
   e.stopPropagation();
   const sid=Number(cueBtn.dataset.cueToggle);
   SmartCues.onManualToggle(sid,SmartCues.shouldExpand(sid));
   syncCardViews();
   window.ReadingTrace?.invalidate();
   return;
  }
  const peekBtn=e.target.closest('[data-peek]');
  if(peekBtn){
   e.stopPropagation();
   const sid=Number(peekBtn.dataset.peek);
   peekedId=peekedId===sid?null:sid;
   syncCardViews();
   window.ReadingTrace?.invalidate();
   return;
  }
  const card=e.target.closest('[data-card]');
  if(card)start(Number(card.dataset.card),true,true,true);
 });

 $('play').onclick=async()=>{
  if(!running){start(selected,true,true,true);return;}
  paused=!paused;lastFrame=performance.now();playLabel(paused?'播放':'暂停');
  if(paused){clearFollowIdleTimer();audio.pause();}
  else {
   followSuspended=false;clearFollowIdleTimer();scrollToSentence(selected,false);
   if(phase==='audio'){try{audio.playbackRate=speed;await audio.play();}catch{stop();}}
  }
 };
 $('previous').onclick=()=>start(Math.max(0,selected-1),true,!running||!paused,true);
 $('next').onclick=()=>start(Math.min(groups.length-1,selected+1),true,!running||!paused,true);
 $('mode-toggle').onclick=()=>{
  const resume=running,wasPaused=paused;
  mode=mode==='original'?'drill':'original';
  syncControlsUI();
  if(resume)start(selected,true,!wasPaused,false);
 };
 $('reflex-quick').onclick=()=>{
  const resume=running,wasPaused=paused;
  reflex=!reflex;peekedId=null;
  try{localStorage.setItem('practice.reflex',String(reflex));}catch{}
  syncControlsUI();syncCardViews();window.ReadingTrace?.invalidate();
  if(resume&&continuousActive!==canUseContinuous())start(selected,true,!wasPaused,false);
 };
 $('translation-quick').onclick=()=>{
  showTranslation=!showTranslation;
  try{localStorage.setItem('practice.translation',String(showTranslation));}catch{}
  syncControlsUI();syncCardViews();
 };
 $('loop-quick').onclick=()=>{
  const tray=$('loop-tray');
  const open=tray.hidden;
  tray.hidden=!open;
  $('loop-quick').setAttribute('aria-expanded',String(open));
 };
 $('loop-tray').addEventListener('click',e=>{
  const btn=e.target.closest('[data-loop]');
  if(!btn)return;
  const resume=running,wasPaused=paused;
  loopMode=btn.dataset.loop;
  try{localStorage.setItem('practice.loopMode',loopMode);}catch{}
  $('loop-tray').hidden=true;
  $('loop-quick').setAttribute('aria-expanded','false');
  syncControlsUI();
  if(resume&&continuousActive!==canUseContinuous())start(selected,true,!wasPaused,false);
  else rebuildTimeline();
 });
 document.querySelectorAll('[data-repeat]').forEach(btn=>btn.onclick=()=>{
  repeatCount=Number(btn.dataset.repeat);
  try{localStorage.setItem('practice.repeats',String(repeatCount));}catch{}
  syncControlsUI();
  if(mode==='drill'&&running)start(selected,true,!paused,false);
 });
 document.querySelectorAll('[data-speed]').forEach(btn=>btn.onclick=()=>{
  speed=Number(btn.dataset.speed);
  try{localStorage.setItem('practice.speed',String(speed));}catch{}
  audio.playbackRate=speed;
  syncControlsUI();syncCardViews();rebuildTimeline();
 });
 $('shadow').onchange=()=>{
  const resume=running,wasPaused=paused;
  shadow=$('shadow').checked;
  try{localStorage.setItem('practice.shadow',String(shadow));}catch{}
  syncControlsUI();
  if(resume&&continuousActive!==canUseContinuous())start(selected,true,!wasPaused,false);
  else rebuildTimeline();
 };
 document.querySelectorAll('[data-gap]').forEach(btn=>btn.onclick=()=>{
  gap=Number(btn.dataset.gap);
  try{localStorage.setItem('practice.gap',String(gap));}catch{}
  syncControlsUI();rebuildTimeline();
 });
 $('cues').onchange=()=>{
  cuesEnabled=$('cues').checked;
  try{localStorage.setItem('practice.cues',String(cuesEnabled));}catch{}
  syncControlsUI();syncCardViews();
 };

 const settings=document.querySelector('.settings');
 const settingsTrigger=settings.querySelector('summary');
 function closeSettings(returnFocus=false){
  if(window.closePracticeSettings){window.closePracticeSettings(returnFocus);return;}
  settings.open=false;settingsTrigger.setAttribute('aria-expanded','false');
  if(returnFocus)settingsTrigger.focus();
 }
 $('close-settings').onclick=()=>closeSettings(true);
 document.addEventListener('pointerdown',e=>{
  if(settings.open&&!settings.contains(e.target))closeSettings();
  if(!$('loop-tray').hidden&&!$('loop-tray').contains(e.target)&&e.target!==$('loop-quick')){$('loop-tray').hidden=true;$('loop-quick').setAttribute('aria-expanded','false');}
 });
 document.addEventListener('keydown',e=>{
  if(e.key==='Escape'){
   if(settings.open){e.preventDefault();closeSettings(true);}
   if(!$('loop-tray').hidden){$('loop-tray').hidden=true;$('loop-quick').setAttribute('aria-expanded','false');}
  }
  if(e.code==='Space'&&!['BUTTON','INPUT','SELECT','TEXTAREA','A','SUMMARY'].includes(document.activeElement.tagName)){
   e.preventDefault();$('play').click();
  }
 });

 audio.addEventListener('ended',()=>{if(running&&phase==='audio')enterWait();});
 window.addEventListener('pagehide',stop);

 /* Init */
 const urlParams=new URLSearchParams(location.search);
 const requestedSentence=urlParams.get('sentence');
 let resume=0;
 if(requestedSentence!==null&&Number.isFinite(Number(requestedSentence))){
  resume=Number(requestedSentence);
 }else if(!isPhrasebook){
  try{resume=Number(localStorage.getItem('position.'+course.id))||0;}catch{}
 }
 resume=Math.max(0,Math.min(groups.length-1,resume));
 SmartCues.reset(resume);
 syncControlsUI();
 focusGroup(resume,requestedSentence!==null,requestedSentence!==null);
 if(urlParams.get('autoplay')==='1'){
  start(resume,true,true,false);
 }
 requestAnimationFrame(frame);
})();
