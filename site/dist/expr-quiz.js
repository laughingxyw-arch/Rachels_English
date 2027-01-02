'use strict';
(() => {
 const MEMORY_KEY = 'practice.quizMemory';
 const DAILY_KEY = 'practice.quizDaily';
 const MUTED_KEY = 'practice.quizMuted';
 const MILESTONE_STEP = 5;
 const MS_PER_DAY = 86400000;
 const PASSIVE_BOOST_COOLDOWN_MS = 12 * 3600000;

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

 function normalizeEntry(raw) {
  if (!raw || typeof raw !== 'object') return { s: 0, m: 0, t: 0, st: 0, d: 5.0 };
  const s = Math.max(0, Number(raw.s) || 0);
  const m = Math.max(0, Number(raw.m) || 0);
  const t = Math.max(0, Number(raw.t) || 0);
  const hasSt = Number.isFinite(Number(raw.st)) && Number(raw.st) > 0;
  const st = hasSt ? Math.min(365, Math.max(0, Number(raw.st))) : (s > 0 ? (m > 0 ? 0.8 : 2.2) : 0);
  const hasD = Number.isFinite(Number(raw.d)) && Number(raw.d) >= 1;
  const d = hasD ? Math.min(10, Math.max(1, Number(raw.d))) : Math.min(10, Math.max(1, 5.0 + m * 0.7));
  return { s, m, t, st, d };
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

 /* Lightweight FSRS (DSR) mirroring Android FsrsScheduler.kt */
 function fsrsImplicitGrade(missed, responseMs, usedHint = false) {
  if (missed) return 1; // AGAIN
  if (usedHint) return 2; // HARD
  if (responseMs > 0 && responseMs <= 2500) return 4; // EASY
  if (responseMs > 6500) return 2; // HARD
  return 3; // GOOD
 }

 function fsrsRetrievability(entry, nowMs) {
  if (!entry || entry.st <= 0 || entry.t <= 0) return 1.0;
  const elapsedDays = Math.max(0, (nowMs - entry.t) / MS_PER_DAY);
  return Math.min(1, Math.max(0, Math.pow(1 + elapsedDays / (9 * entry.st), -1)));
 }

 function fsrsReview(rawEntry, grade, nowMs) {
  const prev = normalizeEntry(rawEntry);
  const isMiss = grade === 1;
  const nextS = prev.s + 1;
  const nextM = isMiss ? prev.m + 1 : Math.max(0, prev.m - 1);

  if (prev.st <= 0) {
   const init = grade === 1 ? [0.4, 7.0]
    : grade === 2 ? [1.0, 5.8]
    : grade === 4 ? [5.8, 3.6]
    : [2.4, 4.9];
   return { s: nextS, m: nextM, t: nowMs, st: init[0], d: init[1] };
  }

  const r = fsrsRetrievability(prev, nowMs);
  const rawD = prev.d - 0.65 * (grade - 3);
  const nextD = Math.min(10, Math.max(1, 0.9 * rawD + 0.1 * 5.0));

  let nextSt;
  if (isMiss) {
   nextSt = Math.max(0.35, 0.32 * Math.pow(prev.st, 0.45) * Math.pow(11 - nextD, 0.15));
  } else {
   const mult = grade === 2 ? 0.72 : grade === 4 ? 1.38 : 1.0;
   const spacingBonus = Math.max(0.18, Math.exp(0.95 * (1 - r)) - 1);
   const growth = 1 + 1.85 * (11 - nextD) * Math.pow(prev.st, -0.18) * spacingBonus * mult;
   nextSt = Math.min(365, Math.max(0.4, prev.st * growth));
  }
  return {
   s: nextS,
   m: nextM,
   t: nowMs,
   st: Number(nextSt.toFixed(3)),
   d: Number(nextD.toFixed(2))
  };
 }

 function fsrsPassiveBoost(rawEntry, nowMs) {
  const prev = rawEntry ? normalizeEntry(rawEntry) : null;
  if (prev && prev.t > 0 && nowMs - prev.t < PASSIVE_BOOST_COOLDOWN_MS) return null;
  if (!prev || prev.st <= 0) {
   return { s: prev ? prev.s : 0, m: prev ? prev.m : 0, t: nowMs, st: 1.0, d: 5.0 };
  }
  return {
   s: prev.s,
   m: prev.m,
   t: nowMs,
   st: Number(Math.min(365, Math.max(0.4, prev.st * 1.08)).toFixed(3)),
   d: prev.d
  };
 }

 function fsrsFamiliarity(rawEntry) {
  if (!rawEntry) return { tier: 'unseen', label: '' };
  const e = normalizeEntry(rawEntry);
  if (e.s === 0 && e.st <= 0) return { tier: 'unseen', label: '' };
  if (e.st >= 10) return { tier: 'intuitive', label: '直觉' };
  if (e.st >= 2) return { tier: 'learning', label: '渐熟' };
  return { tier: 'new', label: '初识' };
 }

 function getFamiliarity(key) {
  const mem = readMemory();
  return fsrsFamiliarity(mem[key]);
 }

 function passiveBoostSentence(courseId, sentenceId, exprCount) {
  if (!courseId || !Number.isInteger(sentenceId) || !exprCount) return;
  const mem = readMemory();
  const nowMs = Date.now();
  let changed = false;
  for (let idx = 0; idx < exprCount; idx++) {
   const key = `${courseId}:${sentenceId}:${idx}`;
   const next = fsrsPassiveBoost(mem[key], nowMs);
   if (next) {
    mem[key] = next;
    changed = true;
   }
  }
  if (changed) writeJson(MEMORY_KEY, mem);
 }

 function fsrsTargetMode(entry, canChoice, muted, turnIndex) {
  const st = entry ? entry.st : 0;
  const missed = entry ? entry.m : 0;
  if (st >= 10 && missed === 0) return muted ? 'recall' : 'listen';
  if (st >= 2 && missed === 0) return 'recall';
  if (!canChoice) return 'recall';
  return (turnIndex > 0 && turnIndex % 4 === 3 && (entry?.s || 0) > 0) ? 'recall' : 'choice';
 }

 function fsrsPriorityScore(rawEntry, bookmarked, nowMs) {
  const bookmarkBonus = bookmarked ? 0.15 : 0;
  const entry = rawEntry ? normalizeEntry(rawEntry) : null;
  if (!entry || entry.s === 0) return 1.35 + bookmarkBonus;
  const r = fsrsRetrievability(entry, nowMs);
  const missBoost = entry.m > 0 ? 0.65 + Math.min(entry.m, 4) * 0.15 : 0;
  const forgettingUrgency = (1 - r) * 2.4;
  const dueBoost = r < 0.92 ? 0.85 : 0;
  return dueBoost + forgettingUrgency + missBoost + bookmarkBonus;
 }

 function shortGloss(zh) {
  const s = String(zh || '').split(/[；;]/)[0].trim();
  return s || String(zh || '').trim();
 }

 function sanitizePromptZh(raw) {
  return String(raw || '').replace(/\s*[（(][^）)]*[A-Za-z][^）)]*[）)]/g, '').trim();
 }

 function zhHighlightParts(sentenceZh, zhSpan, fallbackZh) {
  const s = String(sentenceZh || '').trim();
  if (!s) return null;
  const explicit = String(zhSpan || '').trim();
  if (explicit) {
   const idx = s.indexOf(explicit);
   if (idx >= 0) return { before: s.slice(0, idx), target: s.slice(idx, idx + explicit.length), after: s.slice(idx + explicit.length) };
  }
  const glosses = String(fallbackZh || '').split(/[；;]/).map(g => g.trim()).filter(g => g.length >= 2);
  for (const g of glosses) {
   const idx = s.indexOf(g);
   if (idx >= 0) return { before: s.slice(0, idx), target: s.slice(idx, idx + g.length), after: s.slice(idx + g.length) };
  }
  return null;
 }

 function renderZhPromptHtml(promptZh, zhParts, okTone = false) {
  if (!zhParts) return esc(promptZh);
  return `<span class="quiz-zh-dim">${esc(zhParts.before)}</span><mark class="quiz-zh-hit${okTone ? ' ok' : ''}">${esc(zhParts.target)}</mark><span class="quiz-zh-dim">${esc(zhParts.after)}</span>`;
 }

 function optionText(expr) {
  const t = String(expr?.text || '').trim();
  return t || String(expr?.phrase || '').trim();
 }

 function clozeParts(sentence, targetText) {
  const s = String(sentence || '').trim();
  const t = String(targetText || '').trim();
  if (!s || !t) return null;
  const escaped = t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  let m = null;
  try { m = new RegExp(`(?<![A-Za-z0-9])${escaped}(?![A-Za-z0-9])`, 'i').exec(s); } catch {}
  let idx = m ? m.index : s.toLowerCase().indexOf(t.toLowerCase());
  if (idx < 0) return null;
  const len = m ? m[0].length : t.length;
  return { before: s.slice(0, idx), target: s.slice(idx, idx + len), after: s.slice(idx + len) };
 }

 function patternFootnote(expr) {
  const spoken = optionText(expr);
  const pattern = String(expr?.phrase || '').trim();
  const gloss = shortGloss(expr?.zh || '');
  if (pattern && pattern.toLowerCase() !== spoken.toLowerCase()) {
   return gloss ? `通用表达 · ${pattern} · ${gloss}` : `通用表达 · ${pattern}`;
  }
  return gloss;
 }

 function renderClozeHtml(parts, revealed, cls, okTone = false) {
  if (!parts) return '';
  const mid = revealed
   ? `<mark class="quiz-cloze-hit${okTone ? ' ok' : ''}">${esc(parts.target)}</mark>`
   : '<span class="quiz-cloze-blank" aria-label="待填入表达">____</span>';
  return `<div class="quiz-cloze ${cls}${revealed ? ' revealed' : ''}">${esc(parts.before)}${mid}${esc(parts.after)}</div>`;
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

 function pickNextCard(pool, allFlat, memory, savedKeys, recentKeys, turnIndex, muted = false, nowMs = Date.now()) {
  if (!pool.length) return null;
  const recentSet = new Set(recentKeys.slice(-Math.min(6, Math.max(0, pool.length - 1))));
  const candidates = pool.filter(it => !recentSet.has(it.key));
  const list = candidates.length ? candidates : pool;

  const scored = shuffle(list).sort((a, b) => {
   const sa = fsrsPriorityScore(memory[a.key], savedKeys.has(`${a.course.id}:${a.expr.group}`), nowMs);
   const sb = fsrsPriorityScore(memory[b.key], savedKeys.has(`${b.course.id}:${b.expr.group}`), nowMs);
   return sb - sa;
  });

  const topSlice = scored.slice(0, Math.min(2, scored.length));
  const chosen = topSlice[Math.floor(Math.random() * topSlice.length)];
  const chosenEntry = memory[chosen.key] ? normalizeEntry(memory[chosen.key]) : null;

  const uniqueOf = arr => {
   const seen = new Set();
   const res = [];
   for (const it of arr) {
    const opt = optionText(it.expr);
    const low = opt.toLowerCase();
    if (low && !seen.has(low)) { seen.add(low); res.push(opt); }
   }
   return res;
  };
  const poolPhrases = uniqueOf(pool);
  const allPhrases = uniqueOf(allFlat);
  const canChoice = allPhrases.length >= 4;
  const mode = fsrsTargetMode(chosenEntry, canChoice, muted, turnIndex);

  let options = [];
  if (mode === 'choice') {
   const targetOpt = optionText(chosen.expr);
   const targetLow = targetOpt.toLowerCase();
   const samePool = shuffle(poolPhrases.filter(p => p.toLowerCase() !== targetLow));
   const extras = shuffle(allPhrases.filter(p => p.toLowerCase() !== targetLow && !samePool.some(d => d.toLowerCase() === p.toLowerCase())));
   const distractors = samePool.concat(extras).slice(0, 3);
   options = shuffle([targetOpt, ...distractors]);
  }
  const r = fsrsRetrievability(chosenEntry, nowMs);
  const rescueHint = Boolean(chosenEntry && chosenEntry.s > 0 && r < 0.90);
  return { key: chosen.key, course: chosen.course, expr: chosen.expr, mode, options, isRetry: false, rescueHint };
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
 let playSerial = 0;

 function stopAudio() {
  playSerial++;
  sharedAudio.pause();
  try { sharedAudio.currentTime = 0; } catch {}
 }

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
  const serial = ++playSerial;
  sharedAudio.pause();
  try {
   const lesson = await loadLesson(courseId);
   if (serial !== playSerial) return;
   const sent = lesson.groups && lesson.groups[sentenceId];
   if (!sent || !sent.audioFile) return;
   // Always play quiz native audio at fixed 1.0x speed so retrieval trains real-world fluency.
   sharedAudio.pause();
   sharedAudio.src = sent.audioFile;
   sharedAudio.playbackRate = 1;
   if (serial !== playSerial) return;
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
  let usedHint = false;
  let revealedDirect = false;
  let cardShownAt = performance.now();
  let revealLatencyMs = 0;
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

  function recordAnswer(key, isMissed, responseMs = 0, hintUsed = false) {
   const mem = readMemory();
   const grade = fsrsImplicitGrade(isMissed, responseMs, hintUsed);
   mem[key] = fsrsReview(mem[key], grade, Date.now());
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

  function dealNext(resetTurn = false, autoplayListen = true) {
   clearTimeout(autoTimer);
   stopAudio();
   if (!resetTurn) turnIndex++;
   selectedOption = null;
   revealedRecall = false;
   usedHint = false;
   revealedDirect = false;
   cardShownAt = performance.now();
   revealLatencyMs = 0;
   resolved = false;
   missed = false;
   lastGain = '';
   const dueIdx = retryQueue.findIndex(r => r.dueAt <= turnIndex);
   if (dueIdx >= 0) {
    const due = retryQueue.splice(dueIdx, 1)[0];
    currentCard = { ...due.card, isRetry: true, rescueHint: false };
   } else {
    const { pool, allFlat, savedKeys } = activePoolData();
    currentCard = pickNextCard(pool, allFlat, readMemory(), savedKeys, recentKeys, turnIndex, muted, Date.now());
   }
   render();
   if (autoplayListen && currentCard && currentCard.mode === 'listen' && !muted) {
    playSentenceAudio(currentCard.course.id, currentCard.expr.group);
   }
  }

  function advanceAfterResolved() {
   if (!missed && batchCleared >= MILESTONE_STEP) {
    stopAudio();
    showMilestone = true;
    render();
    requestAnimationFrame(() => launchSparkles(container.querySelector('.quiz-sparkles'), false));
    return;
   }
   dealNext(false);
  }

  function handleMiss(card, responseMs, gentleReveal = false) {
   missed = true;
   revealedDirect = gentleReveal;
   resolved = true;
   lastGain = '';
   batchStruggled.set(card.key, card);
   if (!retryQueue.some(r => r.card.key === card.key)) {
    retryQueue.push({ dueAt: turnIndex + 3, card });
   }
   recordAnswer(card.key, true, responseMs, usedHint);
   // Only auto-play audio when staying on the CHOICE card; RECALL/LISTEN advance immediately to the next card.
   if (!muted && card.mode === 'choice') playSentenceAudio(card.course.id, card.expr.group);
  }

  function handleSuccess(card, allowSilentAutoAdvance, responseMs) {
   missed = false;
   revealedDirect = false;
   resolved = true;
   recentKeys = recentKeys.concat(card.key).slice(-12);
   const prevLifetime = getLifetimeStats().cards;
   recordAnswer(card.key, false, responseMs, usedHint);
   batchCleared++;
   lastGain = '+1 · 已记入今日学习';
   if (!muted && card.mode === 'choice') playSentenceAudio(card.course.id, card.expr.group);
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
      `<button type="button" class="quiz-weak-row" data-quiz-replay="${esc(sc.course.id)}" data-quiz-group="${sc.expr.group}"><span class="quiz-weak-main"><span class="quiz-weak-phrase">${esc(optionText(sc.expr))}</span><span class="quiz-weak-zh">${esc(shortGloss(sc.expr.zh))}</span></span><span class="quiz-weak-play">听原声 ›</span></button>`
     ).join('');
     struggledHtml = `<div class="quiz-weak-box"><div class="quiz-weak-head">刚才卡壳的词 · 点按再听一遍</div>${rows}</div>`;
    }
    const stopBtn = onClose ? '<button type="button" class="quiz-stop-btn" data-quiz-milestone-stop>先到这</button>' : '';
    centerHtml = `<div class="quiz-celebrate"><canvas class="quiz-sparkles" aria-hidden="true"></canvas><div class="quiz-celebrate-body"><div class="quiz-check-badge" aria-hidden="true"><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><path d="M5 13l5 5L20 7"/></svg></div><h2 class="quiz-milestone">${esc(milestoneText || `又拿下 ${MILESTONE_STEP} 个表达`)}</h2><p class="quiz-complete-sub">今日已刷 ${todayCount} 词 · 全部记入学习记录</p>${struggledHtml}<div class="quiz-milestone-actions">${stopBtn}<button type="button" class="quiz-primary-btn" data-quiz-continue>继续刷</button></div></div></div>`;
   } else if (currentCard) {
    const card = currentCard;
    const prefix = card.isRetry ? '再巩固 · ' : (card.rescueHint ? '快忘了 · ' : '');
    const sourceLabel = `${prefix}${shortCourseTitle(card.course.title)} · 第 ${card.expr.group + 1} 句`;
    const targetOpt = optionText(card.expr);
    const cloze = clozeParts(card.expr.sentence, targetOpt);
    const promptZh = sanitizePromptZh(card.expr.sentenceZh) || sanitizePromptZh(card.expr.zh);
    const zhParts = zhHighlightParts(promptZh, card.expr.zhSpan, card.expr.zh);
    const footnote = patternFootnote(card.expr);
    const sentenceRevealed = (card.mode === 'choice' && resolved) || revealedRecall;
    const okTone = card.mode === 'choice' && resolved && !missed;
    const promptZhHtml = renderZhPromptHtml(promptZh, zhParts, okTone);
    const showReplay = resolved || revealedRecall || card.mode === 'listen';
    const memEntry = readMemory()[card.key];
    const showContextLink = showReplay && (missed || card.isRetry || (memEntry && memEntry.m > 0));
    const contextHtml = showContextLink ? `<a class="quiz-context-link" href="lesson.html?id=${encodeURIComponent(card.course.id)}&sentence=${card.expr.group}&autoplay=1">回原课 ›</a>` : '';
    const replayHtml = showReplay ? `<span class="quiz-meta-actions">${contextHtml}<button type="button" class="quiz-replay-link" data-quiz-replay="${esc(card.course.id)}" data-quiz-group="${card.expr.group}">再听 ▸</button></span>` : '';

    let promptBody = '';
    if (card.mode === 'listen') {
     if (!revealedRecall) {
      promptBody = `<div class="quiz-listen-prompt"><button type="button" class="quiz-listen-btn" data-quiz-replay="${esc(card.course.id)}" data-quiz-group="${card.expr.group}"><svg viewBox="0 0 24 24" width="20" height="20" fill="currentColor" aria-hidden="true"><path d="m8 5 12 7-12 7Z"/></svg><span>听原声 · 脑中反应含义</span></button><p class="quiz-listen-hint">直觉级盲听检验 · 想不出随时揭晓</p></div>`;
     } else {
      const mainEn = cloze
       ? renderClozeHtml(cloze, true, 'listen', false)
       : `<div class="quiz-answer-phrase" style="margin-top:0">${esc(targetOpt)}</div>`;
      promptBody = `${mainEn}<div class="quiz-prompt-zh quiz-listen-zh">${promptZhHtml}</div>${footnote ? `<div class="quiz-orig">${esc(footnote)}</div>` : ''}`;
     }
    } else {
     const zhCls = cloze ? 'quiz-prompt-zh has-cloze' : 'quiz-prompt-zh';
     let extra = '';
     if (cloze) {
      extra = renderClozeHtml(cloze, sentenceRevealed, card.mode === 'recall' ? 'recall' : 'choice', okTone);
     } else if (card.mode === 'recall' && revealedRecall) {
      extra = `<div class="quiz-answer-phrase">${esc(targetOpt)}</div>`;
     }
     const footHtml = sentenceRevealed && footnote ? `<div class="quiz-orig">${esc(footnote)}</div>` : '';
     promptBody = `<div class="${zhCls}">${promptZhHtml}</div>${extra}${footHtml}`;
    }

    let bottomZone = '';
    if (card.mode === 'choice') {
     const opts = card.options.map((opt, idx) => {
      const isCorrect = opt.toLowerCase() === targetOpt.toLowerCase();
      const isPicked = selectedOption === opt;
      let cls = 'quiz-row-opt';
      if (resolved) {
       if (isCorrect) cls += revealedDirect ? ' gentle' : ' correct';
       else if (isPicked) cls += ' wrong';
       else cls += ' dim';
      }
      const mark = resolved ? (isCorrect ? '<span class="quiz-opt-mark">✓</span>' : (isPicked ? '<span class="quiz-opt-mark">×</span>' : '')) : '';
      return `<button type="button" class="${cls}" data-quiz-opt="${idx}"${resolved ? ' disabled' : ''}><span>${esc(opt)}</span>${mark}</button>`;
     }).join('');
     bottomZone = `<div class="quiz-card-sep"></div><div class="quiz-row-list">${opts}</div>`;
    }

    const fam = getFamiliarity(card.key);
    const famHtml = fam.label ? `<span class="expr-fam ${fam.tier}">${esc(fam.label)}</span>` : '';
    const dotsHtml = Array.from({ length: MILESTONE_STEP }, (_, i) => `<span class="quiz-rhythm-dot${i < batchCleared ? ' filled' : ''}"></span>`).join('');
    const rhythmBar = `<div class="quiz-rhythm-bar"><div class="quiz-rhythm-dots" aria-hidden="true">${dotsHtml}</div>${famHtml}</div>`;

    let thumbDock = '';
    if (card.mode === 'choice') {
     if (resolved) {
      const gainLine = !missed && lastGain
       ? `<div class="quiz-gain">${esc(lastGain)}</div>`
       : (missed ? '<div class="quiz-reassure">没关系 · 3 词后再来捞一遍</div>' : '');
      thumbDock = `${gainLine}<button type="button" class="quiz-thumb-primary${missed ? ' soft' : ''}" data-quiz-next>${missed ? '记住了 · 下一个 ›' : '下一个 ›'}</button>`;
     } else {
      const hintBtn = muted ? '' : `<button type="button" class="quiz-thumb-hint-btn" data-quiz-audio-hint>${usedHint ? '再听原声 ▸' : '听原声提示 ▸'}</button>`;
      thumbDock = `<div class="quiz-thumb-split">${hintBtn}<button type="button" class="quiz-thumb-miss" data-quiz-reveal-direct>真忘了 · 看答案</button></div>`;
     }
    } else if (!revealedRecall) {
     const hintBtn = muted ? '' : `<button type="button" class="quiz-thumb-miss" data-quiz-audio-hint style="color:var(--accent);font-weight:550">${card.mode === 'listen' ? '再听一遍 ▸' : '听原声提示 ▸'}</button>`;
     const cta = muted ? (card.mode === 'listen' ? '听出表达了 · 点此揭晓' : '先试着说出来 · 点此揭晓') : '点此揭晓';
     thumbDock = muted
      ? `<button type="button" class="quiz-thumb-primary" data-quiz-reveal>${cta}</button>`
      : `<div class="quiz-thumb-split">${hintBtn}<button type="button" class="quiz-thumb-primary" style="flex:1.12" data-quiz-reveal>${cta}</button></div>`;
    } else {
     const okLabel = card.mode === 'listen' ? '听懂了 ✓' : '脱口而出 ✓';
     thumbDock = `<div class="quiz-thumb-split"><button type="button" class="quiz-thumb-miss" data-quiz-recall-miss>再巩固</button><button type="button" class="quiz-thumb-ok" data-quiz-recall-hit>${okLabel}</button></div>`;
    }

    const tagCls = card.isRetry ? ' retry' : (card.rescueHint ? ' rescue' : '');
    centerHtml = `<div class="quiz-hero-card${(missed && !revealedDirect) ? ' shake' : ''}"><canvas class="quiz-micro-sparkles" aria-hidden="true"></canvas><div class="quiz-prompt-zone"${resolved ? ' data-quiz-card-next' : ''}><div class="quiz-card-meta"><span class="quiz-source-tag${tagCls}">${esc(sourceLabel)}</span>${replayHtml}</div>${promptBody}</div>${bottomZone}</div>`;
    container.innerHTML = `<div class="quiz-stage">${topBar}${rhythmBar}<div class="quiz-center">${centerHtml}</div><div class="quiz-thumb-dock">${thumbDock}</div></div>`;
    return;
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
    stopAudio();
    if (onClose) onClose();
    return;
   }
   if (e.target.closest('[data-quiz-milestone-stop]')) {
    stopAudio();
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
    if (muted) stopAudio();
    render();
    return;
   }
   const card = currentCard;
   if (!card) return;
   if (e.target.closest('[data-quiz-audio-hint]')) {
    if (card.mode !== 'listen') usedHint = true;
    playSentenceAudio(card.course.id, card.expr.group);
    render();
    return;
   }
   if (e.target.closest('[data-quiz-reveal-direct]') && !resolved) {
    const responseMs = Math.max(1, Math.round(performance.now() - cardShownAt));
    handleMiss(card, responseMs, true);
    render();
    return;
   }
   if (e.target.closest('[data-quiz-reveal]')) {
    revealedRecall = true;
    revealLatencyMs = Math.max(1, Math.round(performance.now() - cardShownAt));
    if (!muted && card.mode === 'recall' && !usedHint) playSentenceAudio(card.course.id, card.expr.group);
    render();
    return;
   }
   const optBtn = e.target.closest('[data-quiz-opt]');
   if (optBtn && !resolved) {
    const idx = Number(optBtn.dataset.quizOpt);
    const picked = card.options[idx];
    const responseMs = Math.max(1, Math.round(performance.now() - cardShownAt));
    selectedOption = picked;
    const ok = picked && picked.toLowerCase() === optionText(card.expr).toLowerCase();
    if (ok) handleSuccess(card, true, responseMs); else handleMiss(card, responseMs);
    render();
    if (ok) requestAnimationFrame(() => launchSparkles(container.querySelector('.quiz-micro-sparkles'), true));
    return;
   }
   if (e.target.closest('[data-quiz-recall-miss]')) {
    handleMiss(card, revealLatencyMs || Math.max(1, Math.round(performance.now() - cardShownAt)));
    dealNext(false);
    return;
   }
   if (e.target.closest('[data-quiz-recall-hit]')) {
    handleSuccess(card, false, revealLatencyMs || Math.max(1, Math.round(performance.now() - cardShownAt)));
    advanceAfterResolved();
    return;
   }
   if (e.target.closest('[data-quiz-next]') || e.target.closest('[data-quiz-card-next]')) {
    advanceAfterResolved();
   }
  });

  dealNext(true, false);

  return {
   setCourses: newCourses => {
    currentCourses = newCourses || [];
    const { pool } = activePoolData();
    if (!currentCard || !pool.some(p => p.key === currentCard.key)) {
     dealNext(true, false);
    } else {
     render();
    }
   },
   refresh: () => {
    const { pool } = activePoolData();
    if (!currentCard || !pool.some(p => p.key === currentCard.key)) dealNext(true, true);
    else {
     render();
     if (currentCard && currentCard.mode === 'listen' && !revealedRecall && !muted) {
      playSentenceAudio(currentCard.course.id, currentCard.expr.group);
     }
    }
   },
   pauseAudio: () => stopAudio()
  };
 }

 window.ExpressionQuiz = {
  MILESTONE_STEP,
  flattenExpressions,
  collectLearnedExpressions,
  shortCourseTitle,
  getTodayQuizCards,
  getLifetimeStats,
  getFamiliarity,
  passiveBoostSentence,
  mountQuiz
 };
})();
