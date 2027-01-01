'use strict';
(() => {
 const MEMORY_KEY = 'practice.quizMemory';
 const DAILY_KEY = 'practice.quizDaily';
 const MUTED_KEY = 'practice.quizMuted';
 const MILESTONE_STEP = 5;

 const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
 const reducedMotion = () => matchMedia('(prefers-reduced-motion:reduce)').matches || document.documentElement.hasAttribute('data-reduced-motion');

 function todayKey() {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
 }

 function readJson(key) {
  try {
   const raw = JSON.parse(localStorage.getItem(key) || '{}');
   return raw && typeof raw === 'object' && !Array.isArray(raw) ? raw : {};
  } catch { return {}; }
 }

 function writeJson(key, val) {
  try { localStorage.setItem(key, JSON.stringify(val)); } catch {}
 }

 function readMemory() { return readJson(MEMORY_KEY); }
 function readDaily() { return readJson(DAILY_KEY); }
 function isMuted() {
  try { return localStorage.getItem(MUTED_KEY) === '1'; } catch { return false; }
 }
 function setMuted(v) {
  try { localStorage.setItem(MUTED_KEY, v ? '1' : '0'); } catch {}
 }
 function getTodayQuizCards() {
  const daily = readDaily();
  const entry = daily[todayKey()];
  return entry && Number.isFinite(entry.c) ? entry.c : 0;
 }
 function getLifetimeStats() {
  const daily = readDaily();
  let cards = 0, rounds = 0;
  for (const k of Object.keys(daily)) {
   cards += Number(daily[k]?.c) || 0;
   rounds += Number(daily[k]?.r) || 0;
  }
  return { cards, rounds };
 }

 function shortGloss(zh) {
  const s = String(zh || '').split(/[；;]/)[0].trim();
  return s || String(zh || '').trim();
 }

 function shortCourseTitle(title) {
  const head = String(title || '').split('·')[0].trim();
  return head.length >= 2 && head.length <= 12 ? head : String(title || '').slice(0, 10);
 }

 function shuffle(arr) {
  const copy = arr.slice();
  for (let i = copy.length - 1; i > 0; i--) {
   const j = Math.floor(Math.random() * (i + 1));
   [copy[i], copy[j]] = [copy[j], copy[i]];
  }
  return copy;
 }

 function flattenExpressions(courses) {
  const out = [];
  for (const course of (courses || [])) {
   const list = Array.isArray(course.expressions) ? course.expressions : [];
   list.forEach((expr, idx) => {
    out.push({ key: `${course.id}:${expr.group}:${idx}`, course, expr });
   });
  }
  return out;
 }

 function readSavedKeySet() {
  const set = new Set();
  try {
   const raw = JSON.parse(localStorage.getItem('practice.savedChunks') || '[]');
   if (Array.isArray(raw)) {
    raw.forEach(item => {
     if (item && item.courseId && Number.isInteger(item.sentenceId) && (!item.deletedAt || item.savedAt > item.deletedAt)) {
      set.add(`${item.courseId}:${item.sentenceId}`);
     }
    });
   }
  } catch {}
  return set;
 }

 function collectLearnedExpressions(courses) {
  const seenSet = window.LibraryBrowse ? window.LibraryBrowse.readSeenSet() : new Set();
  let lastCourse = '';
  try { lastCourse = localStorage.getItem('practice.lastCourse') || ''; } catch {}
  const savedKeys = readSavedKeySet();
  const out = [];
  for (const course of (courses || [])) {
   const list = Array.isArray(course.expressions) ? course.expressions : [];
   if (!list.length) continue;
   let pos = 0;
   try { pos = Math.max(0, Number(localStorage.getItem('position.' + course.id)) || 0); } catch {}
   const hasBookmark = [...savedKeys].some(k => k.startsWith(course.id + ':'));
   const learned = seenSet.has(course.id) || course.id === lastCourse || pos > 0 || hasBookmark;
   if (!learned) continue;
   const groupCount = Number(course.groupCount) || 0;
   const restrictLong = groupCount > 20 && pos < groupCount - 3;
   const reachLimit = Math.max(pos + 1, 8);
   list.forEach((expr, idx) => {
    const reached = !restrictLong || expr.group <= reachLimit || savedKeys.has(`${course.id}:${expr.group}`);
    if (reached) out.push({ key: `${course.id}:${expr.group}:${idx}`, course, expr });
   });
  }
  return { learned: out, savedKeys };
 }

 function pickNextCard(pool, allFlat, memory, savedKeys, recentKeys, turnIndex) {
  if (!pool.length) return null;
  const recentSet = new Set(recentKeys.slice(-Math.min(6, Math.max(0, pool.length - 1))));
  const candidates = pool.filter(it => !recentSet.has(it.key));
  const list = candidates.length ? candidates : pool;

  const scored = shuffle(list).sort((a, b) => {
   const ma = memory[a.key]?.m || 0;
   const mb = memory[b.key]?.m || 0;
   if ((mb > 0) !== (ma > 0)) return mb > 0 ? 1 : -1;
   if (mb !== ma) return mb - ma;
   const ba = savedKeys.has(`${a.course.id}:${a.expr.group}`) ? 1 : 0;
   const bb = savedKeys.has(`${b.course.id}:${b.expr.group}`) ? 1 : 0;
   if (bb !== ba) return bb - ba;
   const sa = (memory[a.key]?.s || 0) > 0 ? 1 : 0;
   const sb = (memory[b.key]?.s || 0) > 0 ? 1 : 0;
   if (sa !== sb) return sa - sb;
   return (memory[a.key]?.t || 0) - (memory[b.key]?.t || 0);
  });

  const topSlice = scored.slice(0, Math.min(3, scored.length));
  const chosen = topSlice[Math.floor(Math.random() * topSlice.length)];

  const uniqueOf = arr => {
   const seen = new Set();
   const res = [];
   for (const it of arr) {
    const low = String(it.expr.phrase || '').toLowerCase();
    if (low && !seen.has(low)) { seen.add(low); res.push(it.expr.phrase); }
   }
   return res;
  };
  const poolPhrases = uniqueOf(pool);
  const allPhrases = uniqueOf(allFlat);
  const canChoice = allPhrases.length >= 4;
  const wantRecall = turnIndex > 0 && turnIndex % 3 === 2;
  const mode = (!canChoice || wantRecall) ? 'recall' : 'choice';

  let options = [];
  if (mode === 'choice') {
   const targetLow = String(chosen.expr.phrase || '').toLowerCase();
   const samePool = shuffle(poolPhrases.filter(p => p.toLowerCase() !== targetLow));
   const extras = shuffle(allPhrases.filter(p => p.toLowerCase() !== targetLow && !samePool.some(d => d.toLowerCase() === p.toLowerCase())));
   const distractors = samePool.concat(extras).slice(0, 3);
   options = shuffle([chosen.expr.phrase, ...distractors]);
  }
  return { key: chosen.key, course: chosen.course, expr: chosen.expr, mode, options, isRetry: false };
 }

 function milestoneTitle(totalCardsAfter, prevCards, perfectBatch) {
  const milestones = [50, 100, 200, 300, 500, 1000];
  let crossed = null;
  for (const m of milestones) {
   if (prevCards < m && totalCardsAfter >= m) crossed = m;
  }
  if (crossed !== null) return `累计拿下 ${crossed} 词 · 语感正在成形`;
  if (perfectBatch) return `连拿 ${MILESTONE_STEP} 词 · 反应很稳`;
  return `又拿下 ${MILESTONE_STEP} 个表达`;
 }

 const lessonCache = new Map();
 const sharedAudio = new Audio();
 sharedAudio.preload = 'auto';

 function loadLesson(courseId) {
  if (lessonCache.has(courseId)) return Promise.resolve(lessonCache.get(courseId));
  return new Promise((resolve, reject) => {
   const prev = window.LESSON;
   const s = document.createElement('script');
   s.src = `lessons/${encodeURIComponent(courseId)}.js`;
   s.onload = () => {
    const data = window.LESSON;
    window.LESSON = prev;
    if (data) { lessonCache.set(courseId, data); resolve(data); }
    else reject(new Error('无法读取课程'));
   };
   s.onerror = () => { window.LESSON = prev; reject(new Error('加载课程失败')); };
   document.body.append(s);
  });
 }

 async function playSentenceAudio(courseId, sentenceId) {
  try {
   const lesson = await loadLesson(courseId);
   const sent = lesson.groups && lesson.groups[sentenceId];
   if (!sent || !sent.audioFile) return;
   let speed = 1;
   try { const s = Number(localStorage.getItem('practice.speed')); if (s === 0.65 || s === 0.8 || s === 1) speed = s; } catch {}
   sharedAudio.pause();
   sharedAudio.src = sent.audioFile;
   sharedAudio.playbackRate = speed;
   await sharedAudio.play();
  } catch {}
 }

 function launchSparkles(canvas, micro = false) {
  if (!canvas || reducedMotion()) return;
  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const w = canvas.clientWidth || 320;
  const h = canvas.clientHeight || 200;
  canvas.width = Math.round(w * dpr);
  canvas.height = Math.round(h * dpr);
  const ctx = canvas.getContext('2d');
  if (!ctx) return;
  ctx.scale(dpr, dpr);

  const cs = getComputedStyle(document.documentElement);
  const accent = cs.getPropertyValue('--accent').trim() || '#1765c1';
  const amber = cs.getPropertyValue('--expr-swatch').trim() || '#d4891c';
  const dark = document.documentElement.dataset.theme === 'dark' ||
   (document.documentElement.dataset.theme !== 'light' && matchMedia('(prefers-color-scheme:dark)').matches);
  const emerald = dark ? '#52c99e' : '#2e9e78';
  const palette = micro ? [emerald, amber, accent] : [accent, amber, emerald, accent];
  const count = micro ? 12 : 32;

  const particles = Array.from({ length: count }, (_, i) => ({
   angle: (i / count) * Math.PI * 2 + (Math.random() - 0.5) * 0.24,
   speed: (micro ? 0.42 : 0.45) + Math.random() * (micro ? 0.48 : 0.65),
   gravity: (micro ? 0.14 : 0.22) + Math.random() * 0.22,
   size: (micro ? 2.6 : 3.2) + Math.random() * (micro ? 2.0 : 3.2),
   streak: i % (micro ? 2 : 3) === 0,
   color: palette[i % palette.length],
   spin: (Math.random() - 0.5) * 4.2,
   delay: micro ? 0 : (i % 4) * 0.025
  }));

  const cx = w * 0.5, cy = h * (micro ? 0.5 : 0.42), maxR = Math.min(w, h) * 0.5;
  const duration = micro ? 560 : 1250;
  const start = performance.now();

  function frame(now) {
   const rawP = (now - start) / duration;
   ctx.clearRect(0, 0, w, h);
   if (rawP >= 1) return;
   for (const p of particles) {
    const t = Math.max(0, Math.min(1, (rawP - p.delay) / (1 - p.delay)));
    if (t <= 0 || t >= 1) continue;
    const ease = 1 - Math.pow(1 - t, 3);
    const dist = maxR * p.speed * ease;
    const x = cx + Math.cos(p.angle) * dist;
    const y = cy + Math.sin(p.angle) * dist + maxR * p.gravity * t * t;
    const alpha = t < 0.14 ? t / 0.14 : (t > 0.62 ? Math.max(0, (1 - t) / 0.38) : 1);
    const sz = p.size * (1 - 0.28 * t);
    ctx.save();
    ctx.globalAlpha = alpha * 0.9;
    ctx.fillStyle = p.color;
    if (p.streak) {
     ctx.translate(x, y);
     ctx.rotate(p.spin * t);
     ctx.beginPath();
     ctx.roundRect(-sz * 1.1, -sz * 0.34, sz * 2.2, sz * 0.68, sz * 0.34);
     ctx.fill();
    } else {
     ctx.beginPath();
     ctx.arc(x, y, sz * 0.52, 0, Math.PI * 2);
     ctx.fill();
    }
    ctx.restore();
   }
   requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
 }

 function mountQuiz(container, { courses = [], onClose, onStatsChange } = {}) {
  let currentCourses = courses;
  let allowWarmupAll = false;
  let turnIndex = 0;
  let recentKeys = [];
  let retryQueue = [];
  let batchCleared = 0;
  let batchStruggled = new Map();
  let showMilestone = false;
  let milestoneText = '';
  let currentCard = null;
  let muted = isMuted();
  let selectedOption = null;
  let revealedRecall = false;
  let resolved = false;
  let missed = false;
  let lastGain = '';
  let autoTimer = 0;

  function activePoolData() {
   const allFlat = flattenExpressions(currentCourses);
   const { learned, savedKeys } = collectLearnedExpressions(currentCourses);
   const pool = learned.length ? learned : (allowWarmupAll ? allFlat : []);
   return { pool, allFlat, savedKeys };
  }

  function recordAnswer(key, isMissed) {
   const mem = readMemory();
   const prev = mem[key] || { s: 0, m: 0, t: 0 };
   mem[key] = {
    s: (prev.s || 0) + 1,
    m: isMissed ? (prev.m || 0) + 1 : Math.max(0, (prev.m || 0) - 1),
    t: Date.now()
   };
   writeJson(MEMORY_KEY, mem);
   if (!isMissed) {
    const daily = readDaily();
    const dk = todayKey();
    const cur = daily[dk] || { c: 0, r: 0 };
    daily[dk] = { c: (cur.c || 0) + 1, r: cur.r || 0 };
    writeJson(DAILY_KEY, daily);
    window.dispatchEvent(new CustomEvent('practice:quiz-changed'));
    if (onStatsChange) onStatsChange();
   }
  }

  function recordMilestoneRound() {
   const daily = readDaily();
   const dk = todayKey();
   const cur = daily[dk] || { c: 0, r: 0 };
   daily[dk] = { c: cur.c || 0, r: (cur.r || 0) + 1 };
   writeJson(DAILY_KEY, daily);
   window.dispatchEvent(new CustomEvent('practice:quiz-changed'));
   if (onStatsChange) onStatsChange();
  }

  function dealNext(resetTurn = false) {
   clearTimeout(autoTimer);
   if (!resetTurn) turnIndex++;
   selectedOption = null;
   revealedRecall = false;
   resolved = false;
   missed = false;
   lastGain = '';
   const dueIdx = retryQueue.findIndex(r => r.dueAt <= turnIndex);
   if (dueIdx >= 0) {
    const due = retryQueue.splice(dueIdx, 1)[0];
    currentCard = { ...due.card, isRetry: true };
    render();
    return;
   }
   const { pool, allFlat, savedKeys } = activePoolData();
   currentCard = pickNextCard(pool, allFlat, readMemory(), savedKeys, recentKeys, turnIndex);
   render();
  }

  function advanceAfterResolved() {
   if (!missed && batchCleared >= MILESTONE_STEP) {
    showMilestone = true;
    render();
    requestAnimationFrame(() => launchSparkles(container.querySelector('.quiz-sparkles'), false));
    return;
   }
   dealNext(false);
  }

  function handleMiss(card) {
   missed = true;
   resolved = true;
   lastGain = '';
   batchStruggled.set(card.key, card);
   if (!retryQueue.some(r => r.card.key === card.key)) {
    retryQueue.push({ dueAt: turnIndex + 3, card });
   }
   recordAnswer(card.key, true);
   if (!muted) playSentenceAudio(card.course.id, card.expr.group);
  }

  function handleSuccess(card, allowSilentAutoAdvance) {
   missed = false;
   resolved = true;
   recentKeys = recentKeys.concat(card.key).slice(-12);
   const prevLifetime = getLifetimeStats().cards;
   recordAnswer(card.key, false);
   batchCleared++;
   lastGain = '+1 · 已记入今日学习';
   if (!muted) playSentenceAudio(card.course.id, card.expr.group);
   const hitMilestone = batchCleared >= MILESTONE_STEP;
   if (hitMilestone) {
    recordMilestoneRound();
    milestoneText = milestoneTitle(getLifetimeStats().cards, prevLifetime, batchStruggled.size === 0);
   }
   if (allowSilentAutoAdvance && muted) {
    const snapTurn = turnIndex;
    autoTimer = setTimeout(() => {
     if (turnIndex === snapTurn) advanceAfterResolved();
    }, reducedMotion() ? 160 : 620);
   }
  }

  function render() {
   const todayCount = getTodayQuizCards();
   const { pool, allFlat } = activePoolData();
   const closeBtn = onClose ? '<button type="button" class="quiz-close-btn" data-quiz-close>课程 ›</button>' : '';
   const topBar = `<div class="quiz-topbar"><span class="quiz-today-count">${todayCount > 0 ? `今日已刷 ${todayCount} 词` : '随手刷一词'}</span><span class="quiz-spacer"></span><button type="button" class="quiz-tool-btn${muted ? '' : ' active'}" data-quiz-mute>${muted ? '静音' : '原声'}</button>${closeBtn}</div>`;

   let centerHtml = '';
   if (!pool.length) {
    const goBtn = onClose ? '<button type="button" class="quiz-empty-primary" data-quiz-close>去听一节课</button>' : '';
    const warmBtn = allFlat.length ? '<button type="button" class="quiz-empty-soft" data-quiz-warmup>先随便热身一词</button>' : '';
    centerHtml = `<div class="quiz-hero-card quiz-empty-card"><h2>你学过的表达，会在这里等你</h2><p>先去听任意一节课程，学过的核心词组就会自动收录进来——随时右滑刷一个是一个，零压力巩固语感。</p><div class="quiz-empty-actions">${goBtn}${warmBtn}</div></div>`;
   } else if (showMilestone) {
    let struggledHtml = '';
    if (batchStruggled.size > 0) {
     const rows = [...batchStruggled.values()].map(sc =>
      `<button type="button" class="quiz-weak-row" data-quiz-replay="${esc(sc.course.id)}" data-quiz-group="${sc.expr.group}"><span class="quiz-weak-main"><span class="quiz-weak-phrase">${esc(sc.expr.phrase)}</span><span class="quiz-weak-zh">${esc(shortGloss(sc.expr.zh))}</span></span><span class="quiz-weak-play">听原声 ›</span></button>`
     ).join('');
     struggledHtml = `<div class="quiz-weak-box"><div class="quiz-weak-head">刚才卡壳的词 · 点按再听一遍</div>${rows}</div>`;
    }
    const stopBtn = onClose ? '<button type="button" class="quiz-stop-btn" data-quiz-milestone-stop>先到这</button>' : '';
    centerHtml = `<div class="quiz-celebrate"><canvas class="quiz-sparkles" aria-hidden="true"></canvas><div class="quiz-celebrate-body"><div class="quiz-check-badge" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M5 13l5 5L20 7"/></svg></div><h2 class="quiz-milestone">${esc(milestoneText || `又拿下 ${MILESTONE_STEP} 个表达`)}</h2><p class="quiz-complete-sub">今日已刷 ${todayCount} 词 · 全部记入学习记录</p>${struggledHtml}<div class="quiz-milestone-actions">${stopBtn}<button type="button" class="quiz-primary-btn" data-quiz-continue>继续刷</button></div></div></div>`;
   } else if (currentCard) {
    const card = currentCard;
    const sourceLabel = `${card.isRetry ? '再巩固 · ' : ''}${shortCourseTitle(card.course.title)} · 第 ${card.expr.group + 1} 句`;
    const showOrig = card.expr.text && card.expr.text.toLowerCase() !== card.expr.phrase.toLowerCase();
    const replayHtml = (resolved || revealedRecall) ? `<button type="button" class="quiz-replay-link" data-quiz-replay="${esc(card.course.id)}" data-quiz-group="${card.expr.group}">再听 ▸</button>` : '';

    let promptExtra = '';
    if (card.mode === 'recall' && revealedRecall) {
     promptExtra = `<div class="quiz-answer-phrase">${esc(card.expr.phrase)}</div>${showOrig ? `<div class="quiz-orig">${esc(card.expr.text)}</div>` : ''}`;
    } else if (resolved && showOrig) {
     promptExtra = `<div class="quiz-orig">${esc(card.expr.text)}</div>`;
    }

    let bottomZone = '';
    if (card.mode === 'choice') {
     const opts = card.options.map((opt, idx) => {
      const isCorrect = opt.toLowerCase() === card.expr.phrase.toLowerCase();
      const isPicked = selectedOption === opt;
      let cls = 'quiz-row-opt';
      if (resolved) {
       if (isCorrect) cls += ' correct';
       else if (isPicked) cls += ' wrong';
       else cls += ' dim';
      }
      const mark = resolved ? (isCorrect ? '<span class="quiz-opt-mark">✓</span>' : (isPicked ? '<span class="quiz-opt-mark">×</span>' : '')) : '';
      return `<button type="button" class="${cls}" data-quiz-opt="${idx}"${resolved ? ' disabled' : ''}><span>${esc(opt)}</span>${mark}</button>`;
     }).join('');
     bottomZone = `<div class="quiz-row-list">${opts}</div>`;
    } else if (!revealedRecall) {
     bottomZone = `<button type="button" class="quiz-reveal-row" data-quiz-reveal>先试着说出来 · 点此揭晓</button>`;
    } else {
     bottomZone = `<div class="quiz-recall-row"><button type="button" class="quiz-recall-cell muted" data-quiz-recall-miss>再巩固</button><span class="quiz-recall-sep"></span><button type="button" class="quiz-recall-cell ok" data-quiz-recall-hit>脱口而出 ✓</button></div>`;
    }

    const nextSlot = (resolved && card.mode === 'choice')
     ? `<button type="button" class="quiz-next-pill${missed ? ' missed' : ''}" data-quiz-next>${!missed && lastGain ? `<span class="quiz-gain">${esc(lastGain)}</span><span class="quiz-gain-dot">·</span>` : ''}<span>${missed ? '记住了 · 下一个 ›' : '下一个 ›'}</span></button>`
     : '';

    centerHtml = `<div class="quiz-hero-card${missed ? ' shake' : ''}"><canvas class="quiz-micro-sparkles" aria-hidden="true"></canvas><div class="quiz-prompt-zone"${resolved ? ' data-quiz-card-next' : ''}><div class="quiz-card-meta"><span class="quiz-source-tag${card.isRetry ? ' retry' : ''}">${esc(sourceLabel)}</span>${replayHtml}</div><div class="quiz-prompt-zh">${esc(card.expr.zh)}</div>${promptExtra}</div><div class="quiz-card-sep"></div>${bottomZone}</div><div class="quiz-next-slot">${nextSlot}</div>`;
   }

   container.innerHTML = `<div class="quiz-stage">${topBar}<div class="quiz-center">${centerHtml}</div></div>`;
  }

  container.addEventListener('click', e => {
   const replayBtn = e.target.closest('[data-quiz-replay]');
   if (replayBtn) {
    e.stopPropagation();
    playSentenceAudio(replayBtn.dataset.quizReplay, Number(replayBtn.dataset.quizGroup));
    return;
   }
   if (e.target.closest('[data-quiz-close]')) {
    sharedAudio.pause();
    if (onClose) onClose();
    return;
   }
   if (e.target.closest('[data-quiz-milestone-stop]')) {
    sharedAudio.pause();
    showMilestone = false;
    batchCleared = 0;
    batchStruggled = new Map();
    if (onClose) onClose();
    return;
   }
   if (e.target.closest('[data-quiz-continue]')) {
    showMilestone = false;
    batchCleared = 0;
    batchStruggled = new Map();
    dealNext(false);
    return;
   }
   if (e.target.closest('[data-quiz-warmup]')) {
    allowWarmupAll = true;
    dealNext(true);
    return;
   }
   if (e.target.closest('[data-quiz-mute]')) {
    muted = !muted;
    setMuted(muted);
    if (muted) sharedAudio.pause();
    render();
    return;
   }
   const card = currentCard;
   if (!card) return;
   if (e.target.closest('[data-quiz-reveal]')) {
    revealedRecall = true;
    if (!muted) playSentenceAudio(card.course.id, card.expr.group);
    render();
    return;
   }
   const optBtn = e.target.closest('[data-quiz-opt]');
   if (optBtn && !resolved) {
    const idx = Number(optBtn.dataset.quizOpt);
    const picked = card.options[idx];
    selectedOption = picked;
    const ok = picked && picked.toLowerCase() === card.expr.phrase.toLowerCase();
    if (ok) handleSuccess(card, true); else handleMiss(card);
    render();
    if (ok) requestAnimationFrame(() => launchSparkles(container.querySelector('.quiz-micro-sparkles'), true));
    return;
   }
   if (e.target.closest('[data-quiz-recall-miss]')) {
    handleMiss(card);
    dealNext(false);
    return;
   }
   if (e.target.closest('[data-quiz-recall-hit]')) {
    handleSuccess(card, false);
    advanceAfterResolved();
    return;
   }
   if (e.target.closest('[data-quiz-next]') || e.target.closest('[data-quiz-card-next]')) {
    advanceAfterResolved();
   }
  });

  dealNext(true);

  return {
   setCourses: newCourses => {
    currentCourses = newCourses || [];
    const { pool } = activePoolData();
    if (!currentCard || !pool.some(p => p.key === currentCard.key)) {
     dealNext(true);
    } else {
     render();
    }
   },
   refresh: () => {
    const { pool } = activePoolData();
    if (!currentCard || !pool.some(p => p.key === currentCard.key)) dealNext(true);
    else render();
   },
   pauseAudio: () => sharedAudio.pause()
  };
 }

 window.ExpressionQuiz = {
  MILESTONE_STEP,
  flattenExpressions,
  collectLearnedExpressions,
  shortCourseTitle,
  getTodayQuizCards,
  getLifetimeStats,
  mountQuiz
 };
})();
