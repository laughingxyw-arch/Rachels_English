'use strict';
(() => {
 const CATEGORIES = [
  { id: 'all', label: '全部' },
  { id: 'quiz', label: '抽查' },
  { id: 'street', label: '街采' },
  { id: 'interview', label: '访谈' },
  { id: 'screen', label: '影视' }
 ];
 const SIDEBAR_CATEGORIES = [
  { id: 'all', label: '全部' },
  { id: 'street', label: '街采' },
  { id: 'interview', label: '访谈' },
  { id: 'screen', label: '影视' }
 ];
 const SERIES_MIN_COUNT = 3;
 const SEEN_KEY = 'practice.seenCourses';
 const TAB_KEY = 'practice.libraryTab';
 const EXPANDED_KEY = 'practice.expandedSeries';

 function courseCategory(c) {
  if (!c) return 'screen';
  const raw = String(c.category || '').toLowerCase();
  if (raw === 'street' || raw === 'interview' || raw === 'screen') return raw;
  const label = String(c.label || '');
  if (/街采|街头|吐槽/.test(label)) return 'street';
  if (/访谈|演讲|脱口秀|评测/.test(label)) return 'interview';
  return 'screen';
 }

 function courseSeries(c) {
  if (!c) return null;
  if (c.series) return { id: String(c.series), title: String(c.seriesTitle || c.series) };
  if (/^HIMYM01/i.test(String(c.id || ''))) return { id: 'HIMYM_S01', title: '寻妈记 S01' };
  return null;
 }

 function readSeenSet() {
  const set = new Set();
  try {
   const saved = JSON.parse(localStorage.getItem(SEEN_KEY) || '[]');
   if (Array.isArray(saved)) saved.forEach(id => { if (id) set.add(String(id)); });
   const last = localStorage.getItem('practice.lastCourse');
   if (last) set.add(last);
  } catch {}
  return set;
 }

 function isSeen(courseId, seenSet) {
  if (!courseId) return true;
  const set = seenSet || readSeenSet();
  if (set.has(courseId)) return true;
  try {
   if (Number(localStorage.getItem('position.' + courseId)) > 0) return true;
  } catch {}
  return false;
 }

 function markSeen(courseId) {
  if (!courseId || courseId === '__phrasebook__') return;
  try {
   const set = readSeenSet();
   if (!set.has(courseId)) {
    set.add(courseId);
    localStorage.setItem(SEEN_KEY, JSON.stringify([...set]));
    window.dispatchEvent(new CustomEvent('practice:seen-changed', { detail: { id: courseId } }));
   }
  } catch {}
 }

 function readExpandedSeries() {
  try {
   const raw = JSON.parse(sessionStorage.getItem(EXPANDED_KEY) || '[]');
   return new Set(Array.isArray(raw) ? raw : []);
  } catch { return new Set(); }
 }

 function saveExpandedSeries(set) {
  try { sessionStorage.setItem(EXPANDED_KEY, JSON.stringify([...set])); } catch {}
 }

 function readSavedTabIndex(maxCount = CATEGORIES.length, key = TAB_KEY) {
  try {
   const n = Number(sessionStorage.getItem(key));
   if (Number.isInteger(n) && n >= 0 && n < maxCount) return n;
  } catch {}
  return 0;
 }

 function saveTabIndex(idx, key = TAB_KEY) {
  try { sessionStorage.setItem(key, String(idx)); } catch {}
 }

 function buildEntries(courses, categoryId, expandedSet, seenSet) {
  const list = Array.isArray(courses) ? courses : [];
  const filtered = categoryId === 'all' ? list : list.filter(c => courseCategory(c) === categoryId);
  if (categoryId !== 'all') {
   return filtered.map(c => ({ type: 'course', course: c, inSeries: false, unseen: !isSeen(c.id, seenSet) }));
  }
  const seriesBuckets = new Map();
  for (const c of filtered) {
   const s = courseSeries(c);
   if (!s) continue;
   if (!seriesBuckets.has(s.id)) seriesBuckets.set(s.id, { id: s.id, title: s.title, courses: [] });
   seriesBuckets.get(s.id).courses.push(c);
  }
  const emitted = new Set();
  const entries = [];
  let lastCourse = '';
  try { lastCourse = localStorage.getItem('practice.lastCourse') || ''; } catch {}
  for (const c of filtered) {
   const s = courseSeries(c);
   const bucket = s ? seriesBuckets.get(s.id) : null;
   if (bucket && bucket.courses.length >= SERIES_MIN_COUNT) {
    if (emitted.has(bucket.id)) continue;
    emitted.add(bucket.id);
    const expanded = expandedSet ? expandedSet.has(bucket.id) : false;
    const activeEp = bucket.courses.find(ep => ep.id === lastCourse)
     || bucket.courses.find(ep => isSeen(ep.id, seenSet))
     || bucket.courses[0];
    const unseenCount = bucket.courses.filter(ep => !isSeen(ep.id, seenSet)).length;
    entries.push({
     type: 'series',
     id: bucket.id,
     title: bucket.title,
     courses: bucket.courses,
     leadCourse: activeEp,
     expanded,
     unseenCount
    });
    if (expanded) {
     for (const ep of bucket.courses) {
      entries.push({ type: 'course', course: ep, inSeries: true, unseen: !isSeen(ep.id, seenSet) });
     }
    }
   } else {
    entries.push({ type: 'course', course: c, inSeries: false, unseen: !isSeen(c.id, seenSet) });
   }
  }
  return entries;
 }

 /**
  * Bind a 4-tab bar to a CSS scroll-snap horizontal pager track with an elastic
  * "one-take" (一镜到底) underline indicator driven at display refresh rate.
  */
 function mountPager({ tabBarEl, trackEl, initialIndex = 0, autoHeight = false, storageKey = TAB_KEY, onIndexChange }) {
  const buttons = [...tabBarEl.querySelectorAll('.cat-tab')];
  const indicator = tabBarEl.querySelector('.cat-indicator');
  const panes = [...trackEl.querySelectorAll('.cat-pane')];
  const reduced = () => matchMedia('(prefers-reduced-motion:reduce)').matches || document.documentElement.hasAttribute('data-reduced-motion');
  let activeIndex = Math.max(0, Math.min(buttons.length - 1, initialIndex));
  let rafId = 0;

  function syncHeight(clamped) {
   if (!autoHeight) return;
   const base = Math.floor(clamped);
   const next = Math.min(panes.length - 1, base + 1);
   const f = clamped - base;
   const hA = panes[base] ? panes[base].scrollHeight : 0;
   const hB = panes[next] ? panes[next].scrollHeight : hA;
   const h = Math.ceil(hA + (hB - hA) * f);
   if (h > 0) trackEl.style.height = `${h}px`;
  }

  function updateVisuals(progress) {
   const clamped = Math.max(0, Math.min(buttons.length - 1, progress));
   const base = Math.floor(clamped);
   const next = Math.min(buttons.length - 1, base + 1);
   const f = clamped - base;
   syncHeight(clamped);
   // Elastic worm stretch: leading edge races ahead, trailing edge catches up.
   const leadFrac = 1 - Math.pow(1 - f, 2.1);
   const trailFrac = Math.pow(f, 2.1);
   const a = buttons[base];
   const b = buttons[next];
   if (indicator && a && b) {
    const barRect = tabBarEl.getBoundingClientRect();
    const aRect = a.getBoundingClientRect();
    const bRect = b.getBoundingClientRect();
    const aCenter = (aRect.left - barRect.left) + aRect.width / 2;
    const bCenter = (bRect.left - barRect.left) + bRect.width / 2;
    const pillHalf = 11;
    const startEdge = (aCenter - pillHalf) + ((bCenter - pillHalf) - (aCenter - pillHalf)) * trailFrac;
    const endEdge = (aCenter + pillHalf) + ((bCenter + pillHalf) - (aCenter + pillHalf)) * leadFrac;
    const width = Math.max(22, endEdge - startEdge);
    indicator.style.transform = `translate3d(${startEdge.toFixed(2)}px,0,0)`;
    indicator.style.width = `${width.toFixed(2)}px`;
   }
   const nearest = Math.round(clamped);
   buttons.forEach((btn, i) => {
    const focus = Math.max(0, 1 - Math.abs(clamped - i));
    btn.style.setProperty('--tab-focus', focus.toFixed(3));
    btn.setAttribute('aria-selected', String(i === nearest));
   });
   if (nearest !== activeIndex) {
    activeIndex = nearest;
    saveTabIndex(activeIndex, storageKey);
    if (onIndexChange) onIndexChange(activeIndex);
   }
  }

  function syncFromScroll() {
   rafId = 0;
   const w = trackEl.clientWidth;
   if (w <= 0) return;
   updateVisuals(trackEl.scrollLeft / w);
  }

  function scheduleSync() {
   if (!rafId) rafId = requestAnimationFrame(syncFromScroll);
  }

  trackEl.addEventListener('scroll', scheduleSync, { passive: true });
  buttons.forEach((btn, i) => {
   btn.addEventListener('click', () => {
    const w = trackEl.clientWidth;
    if (w <= 0) return;
    trackEl.scrollTo({ left: i * w, behavior: reduced() ? 'auto' : 'smooth' });
   });
  });

  const ro = new ResizeObserver(() => {
   const w = trackEl.clientWidth;
   if (w > 0) {
    trackEl.scrollTo({ left: activeIndex * w, behavior: 'auto' });
    updateVisuals(activeIndex);
   }
  });
  ro.observe(trackEl);

  requestAnimationFrame(() => {
   const w = trackEl.clientWidth;
   if (w > 0 && activeIndex > 0) trackEl.scrollTo({ left: activeIndex * w, behavior: 'auto' });
   updateVisuals(activeIndex);
  });

  return {
   getIndex: () => activeIndex,
   panes,
   scrollToIndex: (idx, instant = false) => {
    const clamped = Math.max(0, Math.min(buttons.length - 1, idx));
    const w = trackEl.clientWidth;
    if (w > 0) trackEl.scrollTo({ left: clamped * w, behavior: (instant || reduced()) ? 'auto' : 'smooth' });
    updateVisuals(clamped);
   },
   refreshVisuals: () => updateVisuals(trackEl.clientWidth > 0 ? trackEl.scrollLeft / trackEl.clientWidth : activeIndex),
   destroy: () => {
    if (rafId) cancelAnimationFrame(rafId);
    ro.disconnect();
    trackEl.removeEventListener('scroll', scheduleSync);
   }
  };
 }

 window.LibraryBrowse = {
  CATEGORIES,
  SIDEBAR_CATEGORIES,
  courseCategory,
  courseSeries,
  readSeenSet,
  isSeen,
  markSeen,
  readExpandedSeries,
  saveExpandedSeries,
  readSavedTabIndex,
  saveTabIndex,
  buildEntries,
  mountPager
 };
})();
