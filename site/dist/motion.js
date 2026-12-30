'use strict';
(() => {
 const lessonShell=document.body.classList.contains('home')?null:document.querySelector('.shell');if(lessonShell)lessonShell.style.viewTransitionName='course-container';
 const preference=matchMedia('(prefers-reduced-motion: reduce)');
 const reduced=()=>preference.matches||Boolean(window.PracticeApp?.reducedMotion?.());
 const sync=()=>document.documentElement.toggleAttribute('data-reduced-motion',reduced());
 sync();preference.addEventListener('change',sync);addEventListener('pageshow',sync);
 const transparency=matchMedia('(prefers-reduced-transparency: reduce)'),contrast=matchMedia('(prefers-contrast: more)'),forced=matchMedia('(forced-colors: active)');
 const stored=key=>{try{return localStorage.getItem(key)==='true';}catch{return false;}};
 const visualSync=()=>{
  const solid=transparency.matches||stored('practice.reduce-transparency'),high=contrast.matches||forced.matches||stored('practice.enhance-contrast');
  document.documentElement.toggleAttribute('data-solid-material',solid||high);document.documentElement.toggleAttribute('data-high-contrast',high);
  const caption=document.getElementById('appearance-value');if(caption)caption.textContent=high?'高对比度':solid?'实色':'自动';
 };
 [transparency,contrast,forced].forEach(query=>query.addEventListener('change',visualSync));addEventListener('pageshow',visualSync);
 for(const [id,key] of [['reduce-transparency','practice.reduce-transparency'],['enhance-contrast','practice.enhance-contrast']]){
  const input=document.getElementById(id);if(input){input.checked=stored(key);input.addEventListener('change',()=>{try{localStorage.setItem(key,String(input.checked));}catch{}visualSync();});}
 }
 const appearance=document.getElementById('appearance-toggle');if(appearance)appearance.addEventListener('click',()=>{const options=document.getElementById('appearance-options');options.hidden=!options.hidden;appearance.setAttribute('aria-expanded',String(!options.hidden));});
 visualSync();

 /* Theme mode switcher: auto (system) / light / dark */
 const THEME_KEY='practice.theme',THEMES=['auto','dark','light'];
 const themeMeta={
  auto:{label:'自动',icon:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="8"/><path d="M12 4a8 8 0 0 1 0 16Z" fill="currentColor" stroke="none"/></svg>'},
  light:{label:'浅色',icon:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.41-1.41M17.66 6.34l1.41-1.41"/></svg>'},
  dark:{label:'深色',icon:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79Z"/></svg>'}
 };
 function readTheme(){try{const v=localStorage.getItem(THEME_KEY);if(THEMES.includes(v))return v;}catch{}return 'auto';}
 function applyTheme(mode){
  const next=THEMES.includes(mode)?mode:'auto';
  if(next==='auto')delete document.documentElement.dataset.theme;
  else document.documentElement.dataset.theme=next;
  try{localStorage.setItem(THEME_KEY,next);}catch{}
  syncThemeUI(next);
 }
 function syncThemeUI(mode=readTheme()){
  document.querySelectorAll('[data-theme-choice]').forEach(btn=>{
   btn.setAttribute('aria-pressed',String(btn.dataset.themeChoice===mode));
  });
  const m=themeMeta[mode]||themeMeta.auto;
  document.querySelectorAll('[data-theme-cycle]').forEach(btn=>{
   btn.innerHTML=`${m.icon}<span>${m.label}</span>`;
   btn.setAttribute('aria-label',`切换外观主题（当前：${m.label}）`);
   btn.title=`外观：${m.label}（点击切换）`;
  });
 }
 window.PracticeTheme={
  get:readTheme,
  set:applyTheme,
  cycle(){const cur=readTheme();applyTheme(THEMES[(THEMES.indexOf(cur)+1)%THEMES.length]);},
  sync:()=>syncThemeUI()
 };
 document.addEventListener('click',event=>{
  const choice=event.target.closest('[data-theme-choice]');
  if(choice){applyTheme(choice.dataset.themeChoice);return;}
  const cyc=event.target.closest('[data-theme-cycle]');
  if(cyc){window.PracticeTheme.cycle();}
 });
 addEventListener('storage',event=>{if(event.key===THEME_KEY)applyTheme(readTheme());});
 addEventListener('pageshow',()=>applyTheme(readTheme()));
 applyTheme(readTheme());
 // Each spring retains position and velocity when its target changes.
 function spring(draw,initial=0){let x=initial,v=0,target=initial,frame=0,last=0;const tick=time=>{const dt=Math.min((time-last)/1000||1/60,.032);last=time;v+=(500*(target-x)-45*v)*dt;x+=v*dt;draw(x);if(Math.abs(target-x)+Math.abs(v)>.02)frame=requestAnimationFrame(tick);else{x=target;v=0;frame=0;draw(x);}};return{to(value){target=value;if(reduced()){cancelAnimationFrame(frame);frame=0;x=target;v=0;draw(x);}else if(!frame){last=performance.now();frame=requestAnimationFrame(tick);}},set(value){cancelAnimationFrame(frame);frame=0;x=target=value;v=0;draw(x);}};}
 const presses=new WeakMap();
 document.addEventListener('pointerdown',event=>{const el=event.target.closest('button,summary,.course-link');if(!el||el.classList.contains('sentence-button'))return;let motion=presses.get(el);if(!motion){const visual=el.querySelector('svg,.course-cover');motion=spring(x=>{if(visual)visual.style.setProperty('scale',String(x));},1);presses.set(el,motion);}motion.to(.97);const reset=()=>{motion.to(1);removeEventListener('pointerup',reset);removeEventListener('pointercancel',reset);};addEventListener('pointerup',reset,{once:true});addEventListener('pointercancel',reset,{once:true});});
 const modes=document.querySelector('.modes');
 if(modes){const plate=document.createElement('span');plate.className='mode-plate';plate.setAttribute('aria-hidden','true');modes.prepend(plate);const move=spring(x=>plate.style.transform=`translateX(${x}px)`);const position=()=>{const selected=modes.querySelector('.selected');if(selected){plate.style.width=selected.offsetWidth+'px';move.to(selected.offsetLeft-4);}};new MutationObserver(position).observe(modes,{subtree:true,attributes:true,attributeFilter:['class']});new ResizeObserver(position).observe(modes);position();}
 const player=document.querySelector('.player');if(player&&!reduced())player.animate([{opacity:0,transform:'translateY(14px)'},{opacity:1,transform:'translateY(0)'}],{duration:260,delay:100,easing:'cubic-bezier(.18,.8,.22,1)',fill:'backwards'});
 const settings=document.querySelector('.settings');
 if(settings){
  const panel=settings.querySelector('.settings-panel'),handle=panel.querySelector('.settings-heading'),trigger=settings.querySelector('summary');
  let start=0,drag=0,down=false,closing=null;
  const motion=spring(y=>{panel.style.transform=`translateY(${y}px) scale(${1-Math.min(Math.max(y,0)/2500,.05)})`;panel.style.opacity=String(1-Math.min(Math.max(y,0)/420,.5));});
  const finishClose=focus=>{settings.open=false;trigger.setAttribute('aria-expanded','false');motion.set(0);if(focus)trigger.focus();};
  window.closePracticeSettings=(focus=false)=>{
   if(!settings.open||closing)return;
   if(reduced()){finishClose(focus);return;}
   const style=getComputedStyle(panel);
   closing=panel.animate([{transform:style.transform,opacity:style.opacity},{transform:'translateY(18px) scale(.98)',opacity:0}],{duration:160,easing:'cubic-bezier(.3,0,.8,.4)'});
   closing.finished.then(()=>{finishClose(focus);closing=null;},()=>{closing=null;});
  };
  trigger.addEventListener('click',event=>{
   if(closing){event.preventDefault();closing.cancel();motion.to(0);return;}
   if(settings.open){event.preventDefault();window.closePracticeSettings(true);}
  });
  settings.addEventListener('toggle',()=>{if(settings.open){motion.set(reduced()?0:18);motion.to(0);}else motion.set(0);});
  handle.addEventListener('pointerdown',event=>{if(event.target.closest('button')||event.button!==0)return;if(closing)closing.cancel();start=event.clientY;drag=0;down=true;handle.setPointerCapture(event.pointerId);motion.set(0);});
  handle.addEventListener('pointermove',event=>{if(down){drag=Math.max(-12,event.clientY-start);motion.set(drag);}});
  const finish=event=>{if(!down)return;down=false;if(handle.hasPointerCapture(event.pointerId))handle.releasePointerCapture(event.pointerId);if(event.type!=='pointercancel'&&drag>72)window.closePracticeSettings(true);else motion.to(0);};
  handle.addEventListener('pointerup',finish);handle.addEventListener('pointercancel',finish);
 }
 addEventListener('pageswap',()=>{
  const cover=document.querySelector('.lesson-cover');
  if(cover){const r=cover.getBoundingClientRect();if(r.bottom<=0||r.top>=innerHeight){cover.style.viewTransitionName='none';const title=document.querySelector('.heading h1');if(title)title.style.viewTransitionName='none';}}
 });
 // Navigations can be interrupted instead of locking the interface behind snapshots.
 addEventListener('pagereveal',event=>{if(!event.viewTransition)return;if(reduced())event.viewTransition.skipTransition();else{const interrupt=()=>event.viewTransition.skipTransition();addEventListener('pointerdown',interrupt,{once:true});event.viewTransition.finished.finally(()=>removeEventListener('pointerdown',interrupt));}});
})();
