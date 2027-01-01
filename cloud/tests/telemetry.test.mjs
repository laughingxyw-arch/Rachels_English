import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {DatabaseSync} from 'node:sqlite';
import {onRequest, validateTelemetry} from '../functions/api/telemetry.js';

function createDb() {
 const db = new DatabaseSync(':memory:');
 for (const f of ['0001_study.sql', '0004_single_study.sql', '0007_telemetry.sql']) {
  db.exec(fs.readFileSync(path.resolve('migrations', f), 'utf8'));
 }
 db.exec("INSERT INTO accounts(id,created) VALUES('acc1',1); INSERT INTO single_study_profile(id,account) VALUES(1,'acc1');");
 const wrap = sql => ({
  _args: [],
  bind(...args) { this._args = args; return this; },
  async first() { return db.prepare(sql).get(...this._args) ?? null; },
  async all() { return {results: db.prepare(sql).all(...this._args)}; },
  run() { return db.prepare(sql).run(...this._args); }
 });
 return {
  prepare: wrap,
  async batch(stmts) {
   db.exec('BEGIN');
   try { const res = stmts.map(s => s.run()); db.exec('COMMIT'); return res; }
   catch (e) { db.exec('ROLLBACK'); throw e; }
  }
 };
}

test('telemetry validation rejects malformed days, events, and oversized batches', () => {
 assert.throws(() => validateTelemetry({usage: [{day: 'bad', event: 'ok', count: 1}]}));
 assert.throws(() => validateTelemetry({usage: [{day: '2027-01-01', event: 'bad event!', count: 1}]}));
 assert.throws(() => validateTelemetry({usage: [{day: '2027-01-01', event: 'ok', count: 0}]}));
 const valid = validateTelemetry({
  platform: 'android',
  version: '2.5.1',
  usage: [{day: '2027-01-01', event: 'quiz_open_swipe', count: 3}],
  errors: [{ts: 1700000000, kind: 'audio_playback_error', detail: 'IO_ERROR'}]
 });
 assert.equal(valid.usage.length, 1);
 assert.equal(valid.errors.length, 1);
});

test('telemetry PUT accumulates usage counts and GET returns summary + recent errors', async () => {
 const STUDY_DB = createDb();
 const env = {STUDY_DB, SINGLE_USER_STUDY: 'true', STUDY_API_TOKEN: 'secret-token'};
 const today = new Date().toISOString().slice(0, 10);

 // Unauthorized rejected
 const unauth = await onRequest({
  request: new Request('https://example.com/api/telemetry', {method: 'GET'}),
  env
 });
 assert.equal(unauth.status, 401);

 // Two PUT flushes accumulate cleanly
 for (const n of [2, 5]) {
  const putRes = await onRequest({
   request: new Request('https://example.com/api/telemetry', {
    method: 'PUT',
    headers: {Authorization: 'Bearer secret-token', 'Content-Type': 'application/json'},
    body: JSON.stringify({
     platform: 'android',
     version: '2.5.1',
     usage: [{day: today, event: 'quiz_open_swipe', count: n}, {day: today, event: 'course_open', count: 1}],
     errors: [{ts: Date.now() + n, kind: 'study_sync_error', detail: `timeout ${n}`}]
    })
   }),
   env
  });
  assert.equal(putRes.status, 200);
 }

 const getRes = await onRequest({
  request: new Request('https://example.com/api/telemetry?days=30', {
   method: 'GET',
   headers: {Authorization: 'Bearer secret-token'}
  }),
  env
 });
 assert.equal(getRes.status, 200);
 const summary = await getRes.json();
 assert.equal(summary.usage[0].event, 'quiz_open_swipe');
 assert.equal(summary.usage[0].total, 7);
 assert.equal(summary.errors.length, 2);
});
