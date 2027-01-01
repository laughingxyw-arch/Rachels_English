import crypto from 'node:crypto';
import {studyIdentity,tokenFrom,ApiError} from '../../lib/study-auth.js';

const headers = {'Content-Type':'application/json', 'Cache-Control':'no-store'};
const reply = (value, status = 200) => new Response(JSON.stringify(value), {status, headers});

function timingSafeMatch(actual, expected) {
 if (typeof actual !== 'string' || typeof expected !== 'string' || !actual || !expected) return false;
 const a = Buffer.from(actual, 'utf8'), b = Buffer.from(expected, 'utf8');
 return a.length === b.length && crypto.timingSafeEqual(a, b);
}

export function validateTelemetry(body) {
 if (!body || typeof body !== 'object') throw Error('Invalid data');
 const platform = typeof body.platform === 'string' && /^[a-z0-9_-]{2,16}$/i.test(body.platform) ? body.platform.toLowerCase() : 'android';
 const version = typeof body.version === 'string' ? body.version.trim().slice(0, 24) : '';
 const usage = Array.isArray(body.usage) ? body.usage : [];
 const errors = Array.isArray(body.errors) ? body.errors : [];
 if (usage.length > 100 || errors.length > 30) throw Error('Batch too large');
 const cleanUsage = usage.map(row => {
  if (!row || typeof row.day !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(row.day)) throw Error('Invalid day');
  if (typeof row.event !== 'string' || !/^[a-z0-9_.-]{2,48}$/i.test(row.event)) throw Error('Invalid event');
  if (!Number.isSafeInteger(row.count) || row.count <= 0 || row.count > 10000) throw Error('Invalid count');
  return {day: row.day, event: row.event, count: row.count};
 });
 const cleanErrors = errors.map(row => {
  if (!row || !Number.isSafeInteger(row.ts) || row.ts < 0) throw Error('Invalid ts');
  if (typeof row.kind !== 'string' || !/^[a-z0-9_.-]{2,48}$/i.test(row.kind)) throw Error('Invalid kind');
  const detail = typeof row.detail === 'string' ? row.detail.trim().slice(0, 160) : '';
  return {ts: row.ts, kind: row.kind, detail};
 });
 return {platform, version, usage: cleanUsage, errors: cleanErrors};
}

async function ensureTables(db) {
 await db.batch([
  db.prepare(`CREATE TABLE IF NOT EXISTS telemetry_usage (account TEXT NOT NULL REFERENCES accounts(id), day TEXT NOT NULL, event TEXT NOT NULL, platform TEXT NOT NULL DEFAULT 'android', version TEXT NOT NULL DEFAULT '', count INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL, PRIMARY KEY(account, day, event, platform))`),
  db.prepare(`CREATE TABLE IF NOT EXISTS telemetry_errors (id INTEGER PRIMARY KEY AUTOINCREMENT, account TEXT NOT NULL REFERENCES accounts(id), ts INTEGER NOT NULL, kind TEXT NOT NULL, detail TEXT NOT NULL DEFAULT '', version TEXT NOT NULL DEFAULT '', platform TEXT NOT NULL DEFAULT 'android')`)
 ]);
}

export async function onRequest({request, env}) {
 const token = tokenFrom(request);
 const rawBearer = request.headers.get('Authorization')?.match(/^Bearer (.+)$/)?.[1] ?? null;
 const single = env.SINGLE_USER_STUDY === 'true';
 if (single && env.STUDY_API_TOKEN && !timingSafeMatch(rawBearer, env.STUDY_API_TOKEN)) return reply({error: 'Unauthorized'}, 401);
 if (!single && !token) return reply({error: 'Unauthorized'}, 401);
 try {
  const account = single
   ? (await env.STUDY_DB.prepare('SELECT account FROM single_study_profile WHERE id=1').first())?.account
   : await studyIdentity(env.STUDY_DB, token);
  if (!account) return reply({error: 'Study profile unavailable'}, 503);
  await ensureTables(env.STUDY_DB);

  if (request.method === 'PUT') {
   if (Number(request.headers.get('Content-Length') || 0) > 65536) return reply({error: 'Too large'}, 413);
   const raw = await request.text();
   if (raw.length > 65536) return reply({error: 'Too large'}, 413);
   let body;
   try { body = validateTelemetry(JSON.parse(raw)); } catch { return reply({error: 'Invalid data'}, 400); }
   const now = Date.now();
   const stmts = [env.STUDY_DB.prepare('INSERT OR IGNORE INTO accounts(id,created) VALUES(?,?)').bind(account, now)];
   for (const u of body.usage) {
    stmts.push(
     env.STUDY_DB.prepare(
      'INSERT INTO telemetry_usage(account,day,event,platform,version,count,updated_at) VALUES(?,?,?,?,?,?,?) ON CONFLICT(account,day,event,platform) DO UPDATE SET count=count+excluded.count,version=excluded.version,updated_at=excluded.updated_at'
     ).bind(account, u.day, u.event, body.platform, body.version, u.count, now)
    );
   }
   for (const e of body.errors) {
    stmts.push(
     env.STUDY_DB.prepare(
      'INSERT INTO telemetry_errors(account,ts,kind,detail,version,platform) VALUES(?,?,?,?,?,?)'
     ).bind(account, e.ts, e.kind, e.detail, body.version, body.platform)
    );
   }
   if (body.errors.length > 0) {
    stmts.push(
     env.STUDY_DB.prepare(
      'DELETE FROM telemetry_errors WHERE account=? AND id NOT IN (SELECT id FROM telemetry_errors WHERE account=? ORDER BY ts DESC, id DESC LIMIT 200)'
     ).bind(account, account)
    );
   }
   await env.STUDY_DB.batch(stmts);
   return reply({ok: true});
  }

  if (request.method !== 'GET') return reply({error: 'Method not allowed'}, 405);
  const url = new URL(request.url);
  const days = Math.min(90, Math.max(1, Number(url.searchParams.get('days')) || 30));
  const since = new Date(Date.now() - days * 86400000).toISOString().slice(0, 10);
  const usageRows = await env.STUDY_DB.prepare(
   'SELECT event, SUM(count) AS total, MAX(day) AS lastDay FROM telemetry_usage WHERE account=? AND day>=? GROUP BY event ORDER BY total DESC LIMIT 100'
  ).bind(account, since).all();
  const errorRows = await env.STUDY_DB.prepare(
   'SELECT ts, kind, detail, version, platform FROM telemetry_errors WHERE account=? ORDER BY ts DESC, id DESC LIMIT 50'
  ).bind(account).all();
  return reply({days, since, usage: usageRows.results, errors: errorRows.results});
 } catch (error) {
  return reply({error: error instanceof ApiError ? error.message : 'Telemetry unavailable'}, error instanceof ApiError ? error.status : 503);
 }
}
