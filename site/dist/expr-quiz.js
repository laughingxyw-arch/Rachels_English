'use strict';
(() => {
 const MEMORY_KEY = 'practice.quizMemory';
 const DAILY_KEY = 'practice.quizDaily';
 const MUTED_KEY = 'practice.quizMuted';
 const DEFAULT_BATCH = 15;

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

 function buildDeck(courses, memory, batchSize = DEFAULT_BATCH) {
  const all = flattenExpressions(courses);
  if (!all.length) return [];
  const target = Math.min(batchSize, all.length);
  const weak = shuffle(all.filter(it => (memory[it.key]?.m || 0) > 0))
   .sort((a, b) => (memory[b.key]?.m || 0) - (memory[a.key]?.m || 0))
   .slice(0, Math.min(5, Math.floor(target / 3) + 1));
  const picked = new Set(weak.map(it => it.key));
  const rest = shuffle(all.filter(it => !picked.has(it.key)))
   .sort((a, b) => {
    const sa = (memory[a.key]?.s || 0) > 0 ? 1 : 0;
    const sb = (memory[b.key]?.s || 0) > 0 ? 1 : 0;
    if (sa !== sb) return sa - sb;
    return (memory[a.key]?.t || 0) - (memory[b.key]?.t || 0);
   });
  const chosen = shuffle(weak.concat(rest.slice(0, Math.max(0, target - weak.length))));

  const recallSlots = new Set();
  if (chosen.length >= 6) {
   const targetRecall = Math.max(1, Math.floor(chosen.length / 3));
   let cursor = 2;
   while (recallSlots.size < targetRecall && cursor < chosen.length) {
    recallSlots.add(cursor);
    cursor += 3;
   }
   if (recallSlots.size < targetRecall) recallSlots.add(chosen.length - 1);
  }

  const seenLower = new Set();
  const uniquePhrases = [];
  for (const it of all) {
   const low = String(it.expr.phrase || '').toLowerCase();
   if (low && !seenLower.has(low)) {
    seenLower.add(low);
    uniquePhrases.push(it.expr.phrase);
   }
  }

  return chosen.map((flat, idx) => {
   const mode = (uniquePhrases.length < 4 || recallSlots.has(idx)) ? 'recall' : 'choice';
   let options = [];
   if (mode === 'choice') {
    const targetLow = String(flat.expr.phrase || '').toLowerCase();
    const distractors = shuffle(uniquePhrases.filter(p => p.toLowerCase() !== targetLow)).slice(0, 3);
    options = shuffle([flat.expr.phrase, ...distractors]);
   }
   return { key: flat.key, course: flat.course, expr: flat.expr, mode, options, isRetry: false };
  });
 }

 function milestoneTitle(totalRoundsAfter, totalCardsAfter, prevCards, perfectRound, bestStreak, batchSize) {
  const milestones = [50, 100, 200, 300, 500, 1000];
  let crossed = null;
  for (const m of milestones) {
   if (prevCards < m && totalCardsAfter >= m) crossed = m;
  }
  if (crossed !== null) return `累计刷过 ${crossed} 词 · 语感正在成形`;
  if (totalRoundsAfter <= 1) return '开启表达直觉 · 第 1 轮完成';
  if (perfectRound && batchSize >= 10) return '直觉全连 · 零卡壳通关';
  if (bestStreak >= 8) return `最高 ${bestStreak} 连击 · 反应越来越快`;
  return `本轮 ${batchSize} 词全部拿下`;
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

 function launchSparkles(canvas) {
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
  const emerald = document.documentElement.dataset.theme === 'dark' ? '#52c99e' : '#2e9e78';
  const palette = [accent, amber, emerald, accent];

  const particles = Array.from({ length: 32 }, (_, i) => {
   const angle = (i / 32) * Math.PI * 2 + (Math.random() - 0.5) * 0.24;
   return {
    angle,
    speed: 0.45 + Math.random() * 0.65,
    gravity: 0.22 + Math.random() * 0.26,
    size: 3.2 + Math.random() * 3.2,
    streak: i % 3 === 0,
    color: palette[i % palette.length],
    spin: (Math.random() - 0.5) * 4.5,
    delay: (i % 4) * 0.025
   };
  });

  const cx = w * 0.5, cy = h * 0.42, maxR = Math.min(w, h) * 0.52;
  const duration = 1350;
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
    const alpha = t < 0.12 ? t / 0.12 : (t > 0.65 ? Math.max(0, (1 - t) / 0.35) : 1);
    const sz = p.size * (1 - 0.25 * t);
    ctx.save();
    ctx.globalAlpha = alpha * 0.9;
    ctx.fillStyle = p.color;
    if (p.streak) {
     ctx.translate(x, y);
     ctx.rotate(p.spin * t);
     ctx.beginPath();
     ctx.roundRect(-sz * 1.15, -sz * 0.34, sz * 2.3, sz * 0.68, sz * 0.34);
     ctx.fill();
    } else {
     ctx.beginPath();
     ctx.arc(x, y, sz * 0.55, 0, Math.PI * 2);
     ctx.fill();
    }
    ctx.restore();
   }
   requestAnimationFrame(frame);
  }
  requestAnimationFrame(frame);
 }

 function mountQuiz(container, { courses = [], onStatsChange } = {}) {
  let deck = [];
  let targetCount = 0;
  let cursor = 0;
  let clearedKeys = new Set();
  let struggledMap = new Map();
  let retryCounts = new Map();
  let streak = 0;
  let bestStreak = 0;
  let startedAt = 0;
  let elapsedSec = 0;
  let muted = isMuted();
  let selectedOption = null;
  let revealedRecall = false;
  let resolved = false;
  let missed = false;
  let milestone = '';
  let autoTimer = 0;
  let currentCourses = courses;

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

  function recordRoundComplete() {
   const prevCards = Math.max(0, getLifetimeStats().cards - targetCount);
   const daily = readDaily();
   const dk = todayKey();
   const cur = daily[dk] || { c: 0, r: 0 };
   daily[dk] = { c: cur.c || 0, r: (cur.r || 0) + 1 };
   writeJson(DAILY_KEY, daily);
   const after = getLifetimeStats();
   milestone = milestoneTitle(after.rounds, after.cards, prevCards, struggledMap.size === 0, bestStreak, targetCount);
   window.dispatchEvent(new CustomEvent('practice:quiz-changed'));
   if (onStatsChange) onStatsChange();
  }

  function startRound(newCourses) {
   if (Array.isArray(newCourses)) currentCourses = newCourses;
   clearTimeout(autoTimer);
   sharedAudio.pause();
   deck = buildDeck(currentCourses, readMemory(), DEFAULT_BATCH);
   targetCount = deck.length;
   cursor = 0;
   clearedKeys = new Set();
   struggledMap = new Map();
   retryCounts = new Map();
   streak = 0;
   bestStreak = 0;
   startedAt = 0;
   elapsedSec = 0;
   selectedOption = null;
   revealedRecall = false;
   resolved = false;
   missed = false;
   milestone = '';
   render();
  }

  function nextCard() {
   clearTimeout(autoTimer);
   cursor++;
   selectedOption = null;
   revealedRecall = false;
   resolved = false;
   missed = false;
   if (targetCount > 0 && cursor >= deck.length) {
    elapsedSec = startedAt ? Math.max(1, Math.round((Date.now() - startedAt) / 1000)) : 1;
    recordRoundComplete();
   }
   render();
   if (targetCount > 0 && cursor >= deck.length) {
    requestAnimationFrame(() => launchSparkles(container.querySelector('.quiz-sparkles')));
   }
  }

  function handleMiss(card) {
   if (!startedAt) startedAt = Date.now();
   missed = true;
   resolved = true;
   streak = 0;
   struggledMap.set(card.key, card);
   const prevRetries = retryCounts.get(card.key) || 0;
   if (prevRetries < 2) {
    retryCounts.set(card.key, prevRetries + 1);
    const insertAt = Math.min(cursor + 4, deck.length);
    deck.splice(insertAt, 0, { ...card, isRetry: true });
   } else {
    clearedKeys.add(card.key);
   }
   recordAnswer(card.key, true);
   if (!muted) playSentenceAudio(card.course.id, card.expr.group);
  }

  function handleSuccess(card, allowSilentAutoAdvance) {
   if (!startedAt) startedAt = Date.now();
   missed = false;
   resolved = true;
   clearedKeys.add(card.key);
   streak++;
   if (streak > bestStreak) bestStreak = streak;
   recordAnswer(card.key, false);
   if (!muted) playSentenceAudio(card.course.id, card.expr.group);
   if (allowSilentAutoAdvance && muted) {
    const snapCursor = cursor;
    autoTimer = setTimeout(() => { if (cursor === snapCursor) nextCard(); }, reducedMotion() ? 120 : 520);
   }
  }

  function render() {
   if (!targetCount) {
    container.innerHTML = '<div class="quiz-stage"><div class="quiz-card"><p class="quiz-empty">正在加载核心表达，加载完成后即可直接开启 15 词快闪抽查。</p></div></div>';
    return;
   }
   const completed = cursor >= deck.length;
   const progressPct = Math.min(100, Math.round((clearedKeys.size / targetCount) * 100));
   const countLabel = completed ? `${targetCount} / ${targetCount}` : `${Math.min(clearedKeys.size + 1, targetCount)} / ${targetCount}`;
   const streakHtml = !completed && streak >= 3 ? `<span class="quiz-streak">${streak} 连击</span>` : '';

   let bodyHtml = '';
   if (completed) {
    const firstPass = Math.max(0, targetCount - struggledMap.size);
    const sub = struggledMap.size === 0
     ? '零卡壳一次通过 · 表现很稳'
     : `一次过 ${firstPass} 词 · 回马枪拿下 ${struggledMap.size} 词`;
    const timeText = elapsedSec >= 60 ? `${Math.floor(elapsedSec / 60)} 分 ${elapsedSec % 60} 秒` : `${elapsedSec} 秒`;
    let struggledHtml = '';
    if (struggledMap.size > 0) {
     const rows = [...struggledMap.values()].map(sc =>
      `<button type="button" class="quiz-weak-row" data-quiz-replay="${esc(sc.course.id)}" data-quiz-group="${sc.expr.group}"><span class="quiz-weak-main"><span class="quiz-weak-phrase">${esc(sc.expr.phrase)}</span><span class="quiz-weak-zh">${esc(shortGloss(sc.expr.zh))}</span></span><span class="quiz-weak-play">听原声 ›</span></button>`
     ).join('');
     struggledHtml = `<div class="quiz-weak-box"><div class="quiz-weak-head">刚才卡壳的词 · 点按再听一遍</div>${rows}</div>`;
    }
    bodyHtml = `<div class="quiz-celebrate"><canvas class="quiz-sparkles" aria-hidden="true"></canvas><div class="quiz-celebrate-body"><div class="quiz-check-badge" aria-hidden="true"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M5 13l5 5L20 7"/></svg></div><h2 class="quiz-milestone">${esc(milestone || `本轮 ${targetCount} 词全部拿下`)}</h2><p class="quiz-complete-sub">${esc(sub)}</p><div class="quiz-stats"><div class="quiz-stat"><strong>${targetCount} 词</strong><span>拿下</span></div><div class="quiz-stat-sep"></div><div class="quiz-stat"><strong>${bestStreak}</strong><span>最高连击</span></div><div class="quiz-stat-sep"></div><div class="quiz-stat"><strong>${esc(timeText)}</strong><span>用时</span></div></div>${struggledHtml}<button type="button" class="quiz-primary-btn" data-quiz-restart>再来一轮 ${DEFAULT_BATCH} 词</button></div></div>`;
   } else {
    const card = deck[cursor];
    const modeLabel = card.isRetry ? '回马枪 · 再反应一次' : (card.mode === 'recall' ? '脱口而出 · 反射翻卡' : '闪电匹配 · 选出地道表达');
    const courseTag = `${shortCourseTitle(card.course.title)} · ${String(card.expr.group + 1).padStart(2, '0')}`;
    const showOrig = card.expr.text && card.expr.text.toLowerCase() !== card.expr.phrase.toLowerCase();

    let cardExtra = '';
    if (card.mode === 'recall') {
     if (!revealedRecall) {
      cardExtra = `<button type="button" class="quiz-reveal-box" data-quiz-reveal>先在嘴里说出来 · 点此揭晓并听原声</button>`;
     } else {
      cardExtra = `<div class="quiz-divider"></div><div class="quiz-answer-phrase">${esc(card.expr.phrase)}</div>${showOrig ? `<div class="quiz-orig">原句：${esc(card.expr.text)}</div>` : ''}<button type="button" class="quiz-replay-link" data-quiz-replay="${esc(card.course.id)}" data-quiz-group="${card.expr.group}">再听原声 ▸</button>`;
     }
    } else if (resolved) {
     cardExtra = `<div class="quiz-divider"></div><div class="quiz-resolved-row"><span class="quiz-orig">${showOrig ? `原句：${esc(card.expr.text)}` : '已自动播放原声，可顺口跟读'}</span><button type="button" class="quiz-replay-link" data-quiz-replay="${esc(card.course.id)}" data-quiz-group="${card.expr.group}">再听 ▸</button></div>`;
    }

    let actionHtml = '';
    if (card.mode === 'choice') {
     const opts = card.options.map((opt, idx) => {
      const isCorrect = opt.toLowerCase() === card.expr.phrase.toLowerCase();
      const isPicked = selectedOption === opt;
      let cls = 'quiz-opt';
      if (resolved) {
       if (isCorrect) cls += ' correct';
       else if (isPicked) cls += ' wrong';
       else cls += ' dim';
      }
      const mark = resolved ? (isCorrect ? '<span class="quiz-opt-mark">✓</span>' : (isPicked ? '<span class="quiz-opt-mark">×</span>' : '')) : '';
      return `<button type="button" class="${cls}" data-quiz-opt="${idx}"${resolved ? ' disabled' : ''}><span>${esc(opt)}</span>${mark}</button>`;
     }).join('');
     const nextBtn = resolved ? `<button type="button" class="${missed ? 'quiz-soft-btn' : 'quiz-primary-btn'}" data-quiz-next>${missed ? '记住了 · 稍后再抽我 ›' : '下一题 ›'}</button>` : '';
     actionHtml = `<div class="quiz-options">${opts}</div>${nextBtn}`;
    } else if (revealedRecall) {
     actionHtml = `<div class="quiz-recall-actions"><button type="button" class="quiz-miss-btn" data-quiz-recall-miss>卡壳了 · 稍后再抽 ↻</button><button type="button" class="quiz-primary-btn" data-quiz-recall-hit>脱口而出 ✓</button></div>`;
    }

    bodyHtml = `<div class="quiz-card${missed ? ' shake' : ''}"${resolved ? ' data-quiz-card-next' : ''}><div class="quiz-card-meta"><span class="quiz-mode-tag${card.isRetry ? ' retry' : ''}">${esc(modeLabel)}</span><span class="quiz-source-tag">${esc(courseTag)}</span></div><div class="quiz-prompt-zh">${esc(card.expr.zh)}</div>${cardExtra}</div>${actionHtml}`;
   }

   container.innerHTML = `<div class="quiz-stage"><div class="quiz-topbar"><span class="quiz-count">${countLabel}</span>${streakHtml}<span class="quiz-spacer"></span><button type="button" class="quiz-tool-btn${muted ? '' : ' active'}" data-quiz-mute>${muted ? '静音' : '原声'}</button><button type="button" class="quiz-tool-btn" data-quiz-restart>换一批</button></div><div class="quiz-track" aria-hidden="true"><div class="quiz-track-fill" style="width:${progressPct}%"></div></div>${bodyHtml}</div>`;
  }

  container.addEventListener('click', e => {
   const replayBtn = e.target.closest('[data-quiz-replay]');
   if (replayBtn) {
    e.stopPropagation();
    playSentenceAudio(replayBtn.dataset.quizReplay, Number(replayBtn.dataset.quizGroup));
    return;
   }
   if (e.target.closest('[data-quiz-mute]')) {
    muted = !muted;
    setMuted(muted);
    if (muted) sharedAudio.pause();
    render();
    return;
   }
   if (e.target.closest('[data-quiz-restart]')) {
    startRound();
    return;
   }
   const card = deck[cursor];
   if (!card) return;
   if (e.target.closest('[data-quiz-reveal]')) {
    if (!startedAt) startedAt = Date.now();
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
    return;
   }
   if (e.target.closest('[data-quiz-recall-miss]')) {
    handleMiss(card);
    nextCard();
    return;
   }
   if (e.target.closest('[data-quiz-recall-hit]')) {
    handleSuccess(card, false);
    nextCard();
    return;
   }
   if (e.target.closest('[data-quiz-next]') || e.target.closest('[data-quiz-card-next]')) {
    nextCard();
   }
  });

  startRound(courses);

  return {
   setCourses: newCourses => {
    const hadNone = !targetCount;
    currentCourses = newCourses || [];
    if (hadNone && flattenExpressions(currentCourses).length > 0) startRound(currentCourses);
   },
   restart: () => startRound(),
   pauseAudio: () => sharedAudio.pause()
  };
 }

 window.ExpressionQuiz = {
  DEFAULT_BATCH,
  flattenExpressions,
  shortCourseTitle,
  getTodayQuizCards,
  getLifetimeStats,
  mountQuiz
 };
})();
